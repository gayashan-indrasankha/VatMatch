package lk.vatmatch.matching;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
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

  private static final int LONG_LIST = 100;

  private static final Comparator<PurchaseLine> EARLIEST_FIRST =
      Comparator.comparing(PurchaseLine::invoiceDate, Comparator.<LocalDate>naturalOrder())
          .thenComparing(PurchaseLine::recordRef);

  private final InvoiceIndex index;
  private final List<Entry> entries = new ArrayList<>();
  private final MatchOutcome[] results;
  private final BitSet used = new BitSet();
  private final BitSet named = new BitSet();
  // Long lists that are already named, compared by identity. Lists are never changed afterwards.
  private final Set<List<Known>> namedLists = Collections.newSetFromMap(new IdentityHashMap<>());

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
        used.set(known.rank());
      }
    }
  }

  InvoiceIndex index() {
    return index;
  }

  /** The records, the earliest first (invoice date, then reference). */
  List<Entry> entries() {
    return entries;
  }

  boolean isOpen(Entry entry) {
    return results[entry.position()] == null;
  }

  boolean isUsed(Known invoice) {
    return used.get(invoice.rank());
  }

  void markUsed(Known invoice) {
    used.set(invoice.rank());
  }

  boolean isNamed(Known invoice) {
    return named.get(invoice.rank());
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

  /**
   * Unclear. The invoices must be in order. All of them count and are named, the first 20 are kept.
   */
  void unclear(Entry entry, Reason reason, List<Known> couldBe) {
    List<Long> kept = new ArrayList<>();
    // Many records can have the very same long list (same amounts). Naming it once is enough.
    boolean alreadyNamed = namedLists.contains(couldBe);
    // Only a list that the index keeps is remembered. A one-off list would only fill the memory.
    for (Known known : couldBe) {
      if (!alreadyNamed) {
        named.set(known.rank());
      }
      if (kept.size() < KEPT_COULD_BE) {
        kept.add(known.line().id());
      } else if (alreadyNamed) {
        break;
      }
    }
    if (couldBe.size() > LONG_LIST && couldBe instanceof InvoiceList) {
      namedLists.add(couldBe);
    }
    set(entry, new MatchOutcome(entry.line().id(), reason, null, null, kept, couldBe.size()));
  }

  private void withInvoice(Entry entry, Known invoice, Reason reason, Difference difference) {
    named.set(invoice.rank());
    set(
        entry,
        new MatchOutcome(entry.line().id(), reason, difference, invoice.line().id(), List.of(), 0));
  }

  private void set(Entry entry, MatchOutcome outcome) {
    results[entry.position()] = outcome;
  }
}
