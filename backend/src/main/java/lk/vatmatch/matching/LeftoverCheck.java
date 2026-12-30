package lk.vatmatch.matching;

import java.util.List;
import lk.vatmatch.matching.InvoiceIndex.Known;
import lk.vatmatch.matching.MatchState.Entry;

/** "4. Check what is left" in docs/design.md. The first line that applies decides. */
final class LeftoverCheck {

  private final MatchState state;
  private final InvoiceIndex index;

  LeftoverCheck(MatchState state) {
    this.state = state;
    this.index = state.index();
  }

  void run() {
    for (List<Entry> sameNumber : state.openByNumber()) {
      decide(sameNumber);
    }
  }

  /**
   * The records of one supplier with one tidied number. Nothing is marked used in this check, so
   * what depends only on the number is the same for all of them.
   */
  private void decide(List<Entry> sameNumber) {
    String tin = sameNumber.get(0).line().supplierTin();
    InvoiceNumber number = sameNumber.get(0).number();

    // Line 1. The invoices are in plain character order, so the first one is the one to name.
    Selection usedSame = index.sameNumber(tin, number).used();
    if (!usedSame.isEmpty()) {
      Known first = usedSame.first(1).get(0);
      sameNumber.forEach(entry -> state.possibleDuplicate(entry, first));
      return;
    }

    // None of these is the supplier's own when amounts agree: round 1 has then decided the record.
    Selection unusedSameAnywhere = index.sameNumberOfAnySupplier(number).unused();
    Selection unusedFits = index.numberFits(tin, number).unused();
    int fits = unusedFits.count();

    for (Entry entry : sameNumber) {
      PurchaseLine line = entry.line();

      // Line 2
      Selection otherSupplier = unusedSameAnywhere.agreeing(line.net(), line.vat());
      if (!otherSupplier.isEmpty()) {
        state.unclear(entry, Reason.OTHER_SUPPLIER_FITS, otherSupplier);
        continue;
      }

      // Lines 3 and 4
      if (fits == 1) {
        amountDiffers(entry, unusedFits.first(1).get(0));
        continue;
      }
      if (fits > 1) {
        state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, unusedFits);
        continue;
      }

      // Line 5
      Selection unusedAmountFits = index.agreeing(tin, line.net(), line.vat()).unused();
      if (!unusedAmountFits.isEmpty()) {
        state.unclear(entry, Reason.ONLY_AMOUNT_FITS, unusedAmountFits);
        continue;
      }

      // Line 6
      state.notFound(entry);
    }
  }

  /**
   * A credit note was not deducted when the invoice has one and the record agrees with the amounts
   * from before it. Otherwise the amounts simply differ.
   */
  private void amountDiffers(Entry entry, Known invoice) {
    PurchaseLine line = entry.line();
    InvoiceLine i = invoice.line();
    boolean hasCreditNote =
        i.net().compareTo(i.netLeft()) != 0 || i.vat().compareTo(i.vatLeft()) != 0;
    boolean agreesBeforeCreditNote = Amounts.agree(line.net(), line.vat(), i.net(), i.vat());
    Reason reason =
        hasCreditNote && agreesBeforeCreditNote
            ? Reason.CREDIT_NOTE_NOT_DEDUCTED
            : Reason.AMOUNTS_DIFFER;
    Difference difference =
        Amounts.difference(line.net(), line.vat(), i.netLeft(), i.vatLeft())
            .orElseThrow(() -> new IllegalStateException("amounts agree, so a round had it"));
    state.amountDiffers(entry, invoice, reason, difference);
  }
}
