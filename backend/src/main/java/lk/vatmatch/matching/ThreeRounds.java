package lk.vatmatch.matching;

import java.util.ArrayList;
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
      Selection found = findByNumberAndAmount(entry, kind);
      int count = found.count();
      if (count > 1) {
        state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, found);
      } else if (count == 1) {
        decide(entry, found.first(1).get(0), claims);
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

  /** The invoices of this supplier with a number of this kind and amounts that agree. */
  private Selection findByNumberAndAmount(Entry entry, Kind kind) {
    PurchaseLine line = entry.line();
    Selection ofKind = index.sameNumber(line.supplierTin(), entry.number());
    if (kind == Kind.SHORT_FORM) {
      // Every number that is the same or a short form, without the ones that are the same.
      ofKind = index.numberFits(line.supplierTin(), entry.number()).without(ofKind);
    }
    return ofKind.agreeing(line.net(), line.vat());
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
          state.unclear(claimer, Reason.SEVERAL_RECORDS_FIT, invoice);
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
    Selection agreeing = index.agreeing(line.supplierTin(), line.net(), line.vat());
    // Check 1: the amounts point to several invoices of this supplier.
    if (agreeing.count() > 1) {
      state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, agreeing);
      return;
    }
    // Check 2: the number is exactly, or in short form, another invoice of this supplier.
    Selection others = index.numberFits(line.supplierTin(), entry.number());
    if (!others.isEmpty()) {
      // The mistyped invoice is not one of them: its number is neither the same nor a short form.
      state.unclear(entry, Reason.NUMBER_AND_AMOUNT_DISAGREE, others, mistyped);
      return;
    }
    decide(entry, mistyped, claims);
  }
}
