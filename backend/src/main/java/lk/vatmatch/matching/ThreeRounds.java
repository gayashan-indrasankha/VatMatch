package lk.vatmatch.matching;

import java.util.ArrayList;
import java.util.Comparator;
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
    for (List<Entry> sameNumber : state.openByNumber()) {
      Selection ofKind = ofKind(sameNumber.get(0), kind);
      for (Entry entry : sameNumber) {
        Selection found = ofKind.agreeing(entry.line().net(), entry.line().vat());
        int count = found.count();
        if (count > 1) {
          state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, found);
        } else if (count == 1) {
          decide(entry, found.first(1).get(0), claims);
        }
      }
    }
    for (Map.Entry<Integer, List<Entry>> claim : claims.entrySet()) {
      Known invoice = index.all().get(claim.getKey());
      List<Entry> claimers = claim.getValue();
      // Records were taken number by number. The earliest record has the smallest position.
      claimers.sort(Comparator.comparingInt(Entry::position));
      state.matched(claimers.get(0), invoice, reason);
      for (Entry later : claimers.subList(1, claimers.size())) {
        state.possibleDuplicate(later, invoice);
      }
      state.markUsed(invoice);
    }
  }

  /** The invoices of this supplier with a number of this kind against the record's number. */
  private Selection ofKind(Entry entry, Kind kind) {
    String supplierTin = entry.line().supplierTin();
    Selection same = index.sameNumber(supplierTin, entry.number());
    if (kind == Kind.SAME) {
      return same;
    }
    // Every number that is the same or a short form, without the ones that are the same.
    return index.numberFits(supplierTin, entry.number()).without(same);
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
    for (List<Entry> sameNumber : state.openByNumber()) {
      mistypedNumber(sameNumber, claims);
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

  /** Round 3 for the records of one supplier with one tidied number. */
  private void mistypedNumber(List<Entry> sameNumber, Map<Integer, List<Entry>> claims) {
    String supplierTin = sameNumber.get(0).line().supplierTin();
    InvoiceNumber number = sameNumber.get(0).number();
    // Each is worked out for the first record that needs it.
    Selection mistyped = null;
    Selection fits = null;
    for (Entry entry : sameNumber) {
      Selection agreeing = index.agreeing(supplierTin, entry.line().net(), entry.line().vat());
      if (agreeing.isEmpty()) {
        continue; // waits for the check of what is left
      }
      if (mistyped == null) {
        mistyped = index.mistyped(supplierTin, number);
      }
      Selection found = agreeing.also(mistyped);
      if (found.isEmpty()) {
        continue;
      }
      // Check 1: the amounts point to several invoices of this supplier.
      if (agreeing.count() > 1) {
        state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, agreeing);
        continue;
      }
      Known invoice = found.first(1).get(0);
      // Check 2: the number is exactly, or in short form, another invoice of this supplier.
      if (fits == null) {
        fits = index.numberFits(supplierTin, number);
      }
      if (!fits.isEmpty()) {
        // The mistyped invoice is not one of them: its number is neither the same nor a short form.
        state.unclear(entry, Reason.NUMBER_AND_AMOUNT_DISAGREE, fits, invoice);
      } else {
        decide(entry, invoice, claims);
      }
    }
  }
}
