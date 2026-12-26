package lk.vatmatch.matching;

import java.util.ArrayList;
import java.util.HashMap;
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
  // Records with the same number (and amounts) get the same answers, and nothing is marked used in
  // this check, so each is worked out once. Keyed by identity for the same reason as above.
  private final Map<List<Known>, List<Known>> unusedFits = new IdentityHashMap<>();
  private final Map<List<Known>, List<Known>> usedSame = new IdentityHashMap<>();
  private final Map<String, List<Known>> otherSuppliers = new HashMap<>();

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
    List<Known> used = usedSame.computeIfAbsent(numberFits, k -> firstUsedSame(entry, k));
    if (!used.isEmpty()) {
      state.possibleDuplicate(entry, used.get(0));
      return;
    }

    // Line 2
    List<Known> otherSupplier = otherSupplierFits(entry);
    if (!otherSupplier.isEmpty()) {
      state.unclear(entry, Reason.OTHER_SUPPLIER_FITS, otherSupplier);
      return;
    }

    // Lines 3 and 4
    List<Known> unusedFitsList = unusedFits.computeIfAbsent(numberFits, this::unusedAndKept);
    if (unusedFitsList.size() == 1) {
      amountDiffers(entry, unusedFitsList.get(0));
      return;
    }
    if (unusedFitsList.size() > 1) {
      state.unclear(entry, Reason.SEVERAL_INVOICES_FIT, unusedFitsList);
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

  /** At most one invoice: the first used one that has the very same number as the record. */
  private List<Known> firstUsedSame(Entry entry, List<Known> numberFits) {
    for (Known known : numberFits) {
      if (state.isUsed(known) && entry.number().kindAgainst(known.number()) == Kind.SAME) {
        return List.of(known);
      }
    }
    return List.of();
  }

  /** The unused invoices of other suppliers with this number whose amounts agree. */
  private List<Known> otherSupplierFits(Entry entry) {
    PurchaseLine line = entry.line();
    String key =
        line.supplierTin()
            + "/"
            + InvoiceIndex.wholeNumber(entry.number())
            + "/"
            + line.net().toPlainString()
            + "/"
            + line.vat().toPlainString();
    return otherSuppliers.computeIfAbsent(
        key,
        k -> {
          List<Known> found = new ArrayList<>();
          for (Known known : index.withWholeNumber(entry.number())) {
            InvoiceLine other = known.line();
            if (!other.supplierTin().equals(line.supplierTin())
                && !state.isUsed(known)
                && Amounts.agree(line.net(), line.vat(), other.netLeft(), other.vatLeft())) {
              found.add(known);
            }
          }
          return found;
        });
  }

  /**
   * The unused invoices whose amounts agree. Nothing is marked used in this check, so records with
   * the same amounts share one list.
   */
  private List<Known> unusedAgreeing(PurchaseLine line) {
    List<Known> agreeing = index.agreeing(line.supplierTin(), line.net(), line.vat());
    if (agreeing instanceof InvoiceList) {
      return unusedAgreeing.computeIfAbsent(agreeing, this::unusedAndKept);
    }
    return unused(agreeing); // a one-off list is not remembered
  }

  /** Like {@link #unused}, for a list that the index keeps: the answer is kept in the same way. */
  private List<Known> unusedAndKept(List<Known> invoices) {
    InvoiceList unused = index.newList();
    unused.addAll(unused(invoices));
    return unused;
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
