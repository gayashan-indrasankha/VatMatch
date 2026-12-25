package lk.vatmatch.matching;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.matching.InvoiceIndex.Known;
import lk.vatmatch.matching.InvoiceNumber.Kind;
import lk.vatmatch.matching.MatchState.Entry;

/** "4. Check what is left" in docs/design.md. The first line that applies decides. */
final class LeftoverCheck {

  private final MatchState state;
  private final InvoiceIndex index;
  // Keyed by the list itself, by identity: the index hands out the same list for the same amounts.
  private final Map<List<Known>, List<Known>> unusedAgreeing = new IdentityHashMap<>();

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
    List<Known> numberFits = index.numberFits(line.supplierTin(), entry.number());

    // Line 1. The list is in plain character order, so the first one is the one to name.
    for (Known known : numberFits) {
      if (state.isUsed(known) && entry.number().kindAgainst(known.number()) == Kind.SAME) {
        state.possibleDuplicate(entry, known);
        return;
      }
    }

    // Line 2
    List<Known> otherSupplier = new ArrayList<>();
    for (Known known : index.withWholeNumber(entry.number())) {
      InvoiceLine other = known.line();
      if (!other.supplierTin().equals(line.supplierTin())
          && !state.isUsed(known)
          && Amounts.agree(line.net(), line.vat(), other.netLeft(), other.vatLeft())) {
        otherSupplier.add(known);
      }
    }
    if (!otherSupplier.isEmpty()) {
      state.unclear(entry, Reason.OTHER_SUPPLIER_FITS, otherSupplier);
      return;
    }

    // Lines 3 and 4
    List<Known> unusedFits = unused(numberFits);
    if (unusedFits.size() == 1) {
      amountDiffers(entry, unusedFits.get(0));
      return;
    }
    if (unusedFits.size() > 1) {
      state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, unusedFits);
      return;
    }

    // Line 5
    List<Known> unusedAmountFits = unusedAgreeing(line);
    if (!unusedAmountFits.isEmpty()) {
      state.unclear(entry, Reason.ONLY_AMOUNT_FITS, unusedAmountFits);
      return;
    }

    // Line 6
    state.notFound(entry);
  }

  /**
   * The unused invoices whose amounts agree. Nothing is marked used in this check, so records with
   * the same amounts share one list.
   */
  private List<Known> unusedAgreeing(PurchaseLine line) {
    List<Known> agreeing = index.agreeing(line.supplierTin(), line.net(), line.vat());
    return unusedAgreeing.computeIfAbsent(agreeing, this::unused);
  }

  private List<Known> unused(List<Known> invoices) {
    List<Known> unused = new ArrayList<>();
    for (Known known : invoices) {
      if (!state.isUsed(known)) {
        unused.add(known);
      }
    }
    return unused;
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
