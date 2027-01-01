package lk.vatmatch.matching;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.matching.InvoiceIndex.Known;

/**
 * What is decided so far: one result for each record, which invoices are used, and which invoices
 * some result names. The rules read it and write to it, but only the end of a round marks an
 * invoice as used, so the answer does not depend on the order of the records.
 */
final class MatchState {

  /** A record with its tidied number and its place in the order of "earliest record first". */
  record Entry(int position, PurchaseLine line, InvoiceNumber number) {}

  /** The number of invoices that an unclear record keeps for the screen. */
  static final int KEPT_COULD_BE = 20;

  private static final Comparator<PurchaseLine> EARLIEST_FIRST =
      Comparator.comparing(PurchaseLine::invoiceDate, Comparator.<LocalDate>naturalOrder())
          .thenComparing(PurchaseLine::recordRef);

  private final InvoiceIndex index;
  private final List<Entry> entries = new ArrayList<>();
  private final MatchOutcome[] results;
  private final BitSet used = new BitSet();

  MatchState(List<PurchaseLine> records, InvoiceIndex index) {
    this.index = index;
    List<PurchaseLine> sorted = new ArrayList<>(records);
    sorted.sort(EARLIEST_FIRST);
    for (PurchaseLine line : sorted) {
      entries.add(new Entry(entries.size(), line, InvoiceNumber.tidy(line.invoiceNumber())));
    }
    results = new MatchOutcome[entries.size()];
    for (Known known : index.all()) {
      if (known.line().usedByApprovedRecord()) {
        markUsed(known);
      }
    }
  }

  InvoiceIndex index() {
    return index;
  }

  /**
   * The records without a result, those of one supplier with one tidied number together. What
   * depends only on these two is then worked out once, and dropped before the next number. Inside a
   * group the records keep their order, the earliest first.
   */
  Collection<List<Entry>> openByNumber() {
    record SupplierAndNumber(String supplierTin, InvoiceNumber number) {}
    Map<SupplierAndNumber, List<Entry>> groups = new LinkedHashMap<>();
    for (Entry entry : entries) {
      if (isOpen(entry)) {
        SupplierAndNumber key = new SupplierAndNumber(entry.line().supplierTin(), entry.number());
        groups.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
      }
    }
    return groups.values();
  }

  boolean isOpen(Entry entry) {
    return results[entry.position()] == null;
  }

  boolean isUsed(Known invoice) {
    return used.get(invoice.rank());
  }

  void markUsed(Known invoice) {
    used.set(invoice.rank());
    index.markUsed(invoice);
  }

  List<MatchOutcome> outcomes() {
    return List.of(results);
  }

  void matched(Entry entry, Known invoice, Reason reason) {
    withInvoice(entry, invoice, reason, null);
  }

  void possibleDuplicate(Entry entry, Known invoice) {
    withInvoice(entry, invoice, Reason.INVOICE_ALREADY_USED, null);
  }

  void amountDiffers(Entry entry, Known invoice, Reason reason, Difference difference) {
    withInvoice(entry, invoice, reason, difference);
  }

  void notFound(Entry entry) {
    set(entry, new MatchOutcome(entry.line().id(), Reason.NOTHING_FOUND, null, null, List.of(), 0));
  }

  /** Unclear. All the invoices count and are named, the first 20 are kept. */
  void unclear(Entry entry, Reason reason, Selection couldBe) {
    couldBe.name();
    unclear(entry, reason, couldBe.first(KEPT_COULD_BE), couldBe.count());
  }

  /** Unclear between these invoices and one more that is not among them. */
  void unclear(Entry entry, Reason reason, Selection couldBe, Known another) {
    couldBe.name();
    index.name(another);
    List<Known> first = new ArrayList<>(couldBe.first(KEPT_COULD_BE));
    first.add(another);
    first.sort(Comparator.comparingInt(Known::rank));
    unclear(entry, reason, first, couldBe.count() + 1);
  }

  /** Unclear although only one invoice could be it. */
  void unclear(Entry entry, Reason reason, Known couldBe) {
    index.name(couldBe);
    unclear(entry, reason, List.of(couldBe), 1);
  }

  private void unclear(Entry entry, Reason reason, List<Known> first, int count) {
    List<Long> kept = first.stream().limit(KEPT_COULD_BE).map(known -> known.line().id()).toList();
    set(entry, new MatchOutcome(entry.line().id(), reason, null, null, kept, count));
  }

  private void withInvoice(Entry entry, Known invoice, Reason reason, Difference difference) {
    index.name(invoice);
    set(
        entry,
        new MatchOutcome(entry.line().id(), reason, difference, invoice.line().id(), List.of(), 0));
  }

  private void set(Entry entry, MatchOutcome outcome) {
    results[entry.position()] = outcome;
  }
}
