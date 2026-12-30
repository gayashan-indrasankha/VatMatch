package lk.vatmatch.matching;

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
    for (Entry entry : state.entries()) {
      if (state.isOpen(entry)) {
        decide(entry);
      }
    }
  }

  private void decide(Entry entry) {
    PurchaseLine line = entry.line();
    String tin = line.supplierTin();

    // Line 1. The invoices are in plain character order, so the first one is the one to name.
    Selection usedSame = index.sameNumber(tin, entry.number()).used();
    if (!usedSame.isEmpty()) {
      state.possibleDuplicate(entry, usedSame.first(1).get(0));
      return;
    }

    // Line 2
    Selection otherSupplier =
        index.otherSuppliers(tin, entry.number()).agreeing(line.net(), line.vat()).unused();
    if (!otherSupplier.isEmpty()) {
      state.unclear(entry, Reason.OTHER_SUPPLIER_FITS, otherSupplier);
      return;
    }

    // Lines 3 and 4
    Selection unusedFits = index.numberFits(tin, entry.number()).unused();
    int fits = unusedFits.count();
    if (fits == 1) {
      amountDiffers(entry, unusedFits.first(1).get(0));
      return;
    }
    if (fits > 1) {
      state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, unusedFits);
      return;
    }

    // Line 5
    Selection unusedAmountFits = index.agreeing(tin, line.net(), line.vat()).unused();
    if (!unusedAmountFits.isEmpty()) {
      state.unclear(entry, Reason.ONLY_AMOUNT_FITS, unusedAmountFits);
      return;
    }

    // Line 6
    state.notFound(entry);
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
