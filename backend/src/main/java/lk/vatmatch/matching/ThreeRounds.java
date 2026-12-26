package lk.vatmatch.matching;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lk.vatmatch.matching.InvoiceIndex.Known;
import lk.vatmatch.matching.InvoiceNumber.Kind;
import lk.vatmatch.matching.MatchState.Entry;

/** "3. Match in three rounds" in docs/design.md. */
final class ThreeRounds {

  private final MatchState state;
  private final InvoiceIndex index;
  // Records with the same supplier, number and amounts find the same invoices, so they share one
  // list. Without this, 20,000 records that fit 20,000 invoices would hold 400 million places. The
  // lists are never changed afterwards, and a round only reads what was used before it started.
  private final Map<String, List<Known>> found = new HashMap<>();

  ThreeRounds(MatchState state) {
    this.state = state;
    this.index = state.index();
  }

  void run() {
    sameOrShort(Kind.SAME, Reason.SAME_NUMBER);
    sameOrShort(Kind.SHORT_FORM, Reason.SHORT_NUMBER);
    mistyped();
  }

  /** Round 1 and round 2 differ only in the kind of number and in the reason they give. */
  private void sameOrShort(Kind kind, Reason reason) {
    Map<Integer, List<Entry>> claims = new TreeMap<>();
    for (Entry entry : state.entries()) {
      if (!state.isOpen(entry)) {
        continue;
      }
      List<Known> found = findByNumberAndAmount(entry, kind);
      if (found.size() > 1) {
        state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, found);
      } else if (found.size() == 1) {
        decide(entry, found.get(0), claims);
      }
    }
    // The entries are in order of "earliest record first", so the first claimer is the earliest.
    for (Map.Entry<Integer, List<Entry>> claim : claims.entrySet()) {
      Known invoice = index.all().get(claim.getKey());
      List<Entry> claimers = claim.getValue();
      state.matched(claimers.get(0), invoice, reason);
      for (Entry later : claimers.subList(1, claimers.size())) {
        state.possibleDuplicate(later, invoice);
      }
      state.markUsed(invoice);
    }
  }

  private List<Known> findByNumberAndAmount(Entry entry, Kind kind) {
    PurchaseLine line = entry.line();
    String key =
        kind
            + "/"
            + line.supplierTin()
            + "/"
            + InvoiceIndex.wholeNumber(entry.number())
            + "/"
            + line.net().toPlainString()
            + "/"
            + line.vat().toPlainString();
    return found.computeIfAbsent(key, k -> walk(entry, kind));
  }

  private List<Known> walk(Entry entry, Kind kind) {
    PurchaseLine line = entry.line();
    String last = entry.number().lastGroup();
    List<Known> result = new ArrayList<>();
    if (last == null) {
      return result;
    }
    // The invoices whose number is this one or a short form of it. Both rounds look at these only,
    // so invoices that share just the last group are never compared with the record.
    // Walk the shorter of the two lists. Both are in order, so both give the same answer. Without
    // this, thousands of invoices with one tidied number are all looked at for every record.
    List<Known> numberFits = index.numberFits(line.supplierTin(), entry.number());
    // The size is known from the buckets, so the list of amounts is built only when it is walked.
    boolean walkAmounts = index.agreeingAtMost(line.supplierTin(), line.vat()) < numberFits.size();
    List<Known> walked =
        walkAmounts ? index.agreeing(line.supplierTin(), line.net(), line.vat()) : numberFits;
    for (Known known : walked) {
      if (entry.number().kindAgainst(known.number()) == kind && agrees(line, known)) {
        result.add(known);
      }
    }
    return result;
  }

  private static boolean agrees(PurchaseLine line, Known invoice) {
    InvoiceLine i = invoice.line();
    return Amounts.agree(line.net(), line.vat(), i.netLeft(), i.vatLeft());
  }

  /** The table of "3. Match in three rounds" for exactly one invoice found. */
  private void decide(Entry entry, Known invoice, Map<Integer, List<Entry>> claims) {
    if (state.isUsed(invoice)) {
      state.possibleDuplicate(entry, invoice);
    } else {
      claims.computeIfAbsent(invoice.rank(), r -> new ArrayList<>()).add(entry);
    }
  }

  /** Round 3 is stricter: two checks come before the table, and shared claims are all unclear. */
  private void mistyped() {
    Map<Integer, List<Entry>> claims = new TreeMap<>();
    for (Entry entry : state.entries()) {
      if (state.isOpen(entry)) {
        mistypedOne(entry, claims);
      }
    }
    for (Map.Entry<Integer, List<Entry>> claim : claims.entrySet()) {
      Known invoice = index.all().get(claim.getKey());
      List<Entry> claimers = claim.getValue();
      if (claimers.size() == 1) {
        state.matched(claimers.get(0), invoice, Reason.MISTYPED_NUMBER);
        state.markUsed(invoice);
      } else {
        for (Entry claimer : claimers) {
          state.unclear(claimer, Reason.SEVERAL_RECORDS_FIT, List.of(invoice));
        }
      }
    }
  }

  private void mistypedOne(Entry entry, Map<Integer, List<Entry>> claims) {
    PurchaseLine line = entry.line();
    Known mistyped =
        index.firstMistyped(line.supplierTin(), entry.number(), line.net(), line.vat());
    if (mistyped == null) {
      return; // waits for the check of what is left
    }
    List<Known> agreeing = index.agreeing(line.supplierTin(), line.net(), line.vat());
    // Check 1: the amounts point to several invoices of this supplier.
    if (agreeing.size() > 1) {
      state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, agreeing);
      return;
    }
    // Check 2: the number is exactly, or in short form, another invoice of this supplier.
    List<Known> others = index.numberFits(line.supplierTin(), entry.number());
    if (!others.isEmpty()) {
      List<Known> both = new ArrayList<>(others);
      both.add(mistyped);
      both.sort(Comparator.comparingInt(Known::rank));
      state.unclear(entry, Reason.NUMBER_AND_AMOUNT_DISAGREE, both);
      return;
    }
    decide(entry, mistyped, claims);
  }
}
