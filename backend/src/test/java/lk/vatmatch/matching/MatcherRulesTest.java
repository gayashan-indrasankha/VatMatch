package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** One test for each row of the tables in "Matching rules (R6 to R9)" in docs/design.md. */
class MatcherRulesTest {

  private static final String NET = "1000.00";
  private static final String VAT = "180.00";

  private static InvoiceLine inv(long id, String number) {
    return invoice(id, A, number, NET, VAT);
  }

  private static PurchaseLine rec(long id, String number) {
    return record("PV-" + id, A, number, NET, VAT);
  }

  private static MatchOutcome one(PurchaseLine record, InvoiceLine... invoices) {
    return of(match(List.of(record), List.of(invoices)), record.id());
  }

  @Nested
  @Tag("R6")
  class RoundTable {

    @Test
    void noneInARoundMakesTheRecordWaitForTheNextRound() {
      // Round 1 finds nothing for "125", round 2 finds the short form.
      MatchOutcome o = one(rec(1, "125"), inv(10, "26OCT_COL_00125"));

      assertThat(o.reason()).isEqualTo(Reason.SHORT_NUMBER);
    }

    @Test
    void severalInvoicesInARoundMakeTheRecordUnclear() {
      MatchOutcome o = one(rec(1, "A-1"), inv(10, "A-1"), inv(11, "A-01"));

      assertThat(o.reason()).isEqualTo(Reason.SEVERAL_INVOICES_FIT);
      assertThat(o.couldBeIds()).containsExactly(11L, 10L); // "A-01" before "A-1"
      assertThat(o.couldBe()).isEqualTo(2);
    }

    @Test
    void severalShortFormsInRoundTwoMakeTheRecordUnclear() {
      MatchOutcome o = one(rec(1, "126"), inv(10, "X-126"), inv(11, "Y-126"));

      assertThat(o.reason()).isEqualTo(Reason.SEVERAL_INVOICES_FIT);
      assertThat(o.couldBe()).isEqualTo(2);
    }

    @Test
    void oneInvoiceThatAnApprovedRecordUsesIsAPossibleDuplicate() {
      MatchOutcome o = one(rec(1, "A-1"), approved(inv(10, "A-1")));

      assertThat(o.reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
      assertThat(o.invoiceId()).isEqualTo(10L);
    }

    @Test
    void oneInvoiceThatAnEarlierRoundMatchedIsAPossibleDuplicate() {
      // PV-1 claims the invoice in round 1. PV-2 has a short form and finds it used in round 2.
      Matching m =
          match(
              List.of(rec(1, "26OCT_COL_00125"), rec(2, "125")),
              List.of(inv(10, "26OCT_COL_00125")));

      assertThat(of(m, 1).reason()).isEqualTo(Reason.SAME_NUMBER);
      assertThat(of(m, 2).reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
      assertThat(of(m, 2).invoiceId()).isEqualTo(10L);
    }

    @Test
    void oneInvoiceThatIsNotUsedIsClaimedAndMatched() {
      MatchOutcome o = one(rec(1, "a 1"), inv(10, "A-1"));

      assertThat(o.reason()).isEqualTo(Reason.SAME_NUMBER);
      assertThat(o.invoiceId()).isEqualTo(10L);
    }

    @Test
    void ofSeveralClaimsTheEarliestInvoiceDateIsMatched() {
      Matching m =
          match(
              List.of(
                  record("PV-1", A, "A-1", "2026-10-09", NET, VAT),
                  record("PV-2", A, "A-1", "2026-10-02", NET, VAT),
                  record("PV-3", A, "A-1", "2026-10-05", NET, VAT)),
              List.of(inv(10, "A-1")));

      assertThat(of(m, 2).reason()).isEqualTo(Reason.SAME_NUMBER);
      assertThat(of(m, 1).reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
      assertThat(of(m, 3).reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
      assertThat(of(m, 3).invoiceId()).isEqualTo(10L);
    }

    @Test
    void theEarliestIsMatchedAlsoWhenAnEarlierRecordOfAnotherSpellingCameFirst() {
      // PV-1 puts the number "125" first without claiming anything. Of the two claims, the one with
      // "COL-125" is earlier than the second record with "125".
      Matching m =
          match(
              List.of(
                  record("PV-1", A, "125", "2026-10-01", "5000.00", "900.00"),
                  record("PV-2", A, "COL-125", "2026-10-02", NET, VAT),
                  record("PV-3", A, "125", "2026-10-03", NET, VAT)),
              List.of(inv(10, "26OCT_COL_00125")));

      assertThat(of(m, 2).reason()).isEqualTo(Reason.SHORT_NUMBER);
      assertThat(of(m, 3).reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
    }

    @Test
    void onTheSameDateTheSmallerReferenceIsMatchedWhateverTheIds() {
      // The id of the earlier reference is the larger one on purpose.
      PurchaseLine first =
          new PurchaseLine(
              9, "PV-A", A, "A-1", java.time.LocalDate.of(2026, 10, 5), d(NET), d(VAT));
      PurchaseLine second =
          new PurchaseLine(
              1, "PV-B", A, "A-1", java.time.LocalDate.of(2026, 10, 5), d(NET), d(VAT));

      Matching m = match(List.of(second, first), List.of(inv(10, "A-1")));

      assertThat(of(m, 9).reason()).isEqualTo(Reason.SAME_NUMBER);
      assertThat(of(m, 1).reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
    }

    @Test
    void roundOneDoesNotMatchAnInvoiceWhoseAmountsDisagree() {
      MatchOutcome o = one(record("PV-1", A, "A-1", "1002.00", VAT), inv(10, "A-1"));

      assertThat(o.result()).isNotEqualTo(Result.MATCHED);
    }
  }

  @Nested
  @Tag("R6")
  @Tag("R8")
  class RoundThree {

    @Test
    void aMistypedNumberWithTheOnlyAgreeingAmountIsMatched() {
      MatchOutcome o = one(rec(1, "A-152"), inv(10, "A-125"));

      assertThat(o.reason()).isEqualTo(Reason.MISTYPED_NUMBER);
      assertThat(o.invoiceId()).isEqualTo(10L);
    }

    @Test
    void checkOneSeveralAgreeingInvoicesWhateverTheirNumbersMakeItUnclear() {
      // The second invoice has an unrelated number. It still counts, so one slip is not enough.
      MatchOutcome o = one(rec(1, "A-152"), inv(10, "A-125"), inv(11, "ZZZ-9"));

      assertThat(o.reason()).isEqualTo(Reason.SEVERAL_INVOICES_FIT);
      assertThat(o.couldBeIds()).containsExactly(10L, 11L);
    }

    @Test
    void checkOneCountsAnInvoiceThatIsAlreadyUsed() {
      MatchOutcome o = one(rec(1, "A-152"), inv(10, "A-125"), approved(inv(11, "ZZZ-9")));

      assertThat(o.reason()).isEqualTo(Reason.SEVERAL_INVOICES_FIT);
    }

    @Test
    void checkTwoANumberThatIsExactlyAnotherInvoiceMakesItUnclear() {
      // A-152 is the same number as invoice 11, whose amounts are far off. A-125 has the amounts.
      MatchOutcome o =
          one(rec(1, "A-152"), inv(10, "A-125"), invoice(11, A, "A-152", "5000.00", "900.00"));

      assertThat(o.reason()).isEqualTo(Reason.NUMBER_AND_AMOUNT_DISAGREE);
      assertThat(o.couldBeIds()).containsExactly(10L, 11L);
      assertThat(o.couldBe()).isEqualTo(2);
    }

    @Test
    void checkTwoANumberThatIsAShortFormOfAnotherInvoiceMakesItUnclear() {
      // "A-152" is a short form of "X-A-152", and one slip from "A-125", which has the amounts.
      MatchOutcome o =
          one(rec(1, "A-152"), inv(10, "A-125"), invoice(11, A, "X-A-152", "5000.00", "900.00"));

      assertThat(o.reason()).isEqualTo(Reason.NUMBER_AND_AMOUNT_DISAGREE);
      assertThat(o.couldBe()).isEqualTo(2);
    }

    @Test
    void checkTwoAlsoLooksAtInvoicesThatAreUsed() {
      MatchOutcome o =
          one(
              rec(1, "A-152"),
              inv(10, "A-125"),
              approved(invoice(11, A, "A-152", "5000.00", "900.00")));

      assertThat(o.reason()).isEqualTo(Reason.NUMBER_AND_AMOUNT_DISAGREE);
    }

    @Test
    void checkOneComesBeforeCheckTwo() {
      MatchOutcome o =
          one(
              rec(1, "A-152"),
              inv(10, "A-125"),
              inv(11, "ZZZ-9"),
              invoice(12, A, "A-152", "5000.00", "900.00"));

      assertThat(o.reason()).isEqualTo(Reason.SEVERAL_INVOICES_FIT);
    }

    @Test
    void aMistypedInvoiceThatIsAlreadyUsedIsAPossibleDuplicate() {
      MatchOutcome o = one(rec(1, "A-152"), approved(inv(10, "A-125")));

      assertThat(o.reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
      assertThat(o.invoiceId()).isEqualTo(10L);
    }

    @Test
    void recordsThatClaimTheSameInvoiceInRoundThreeAreAllUnclear() {
      Matching m =
          match(
              List.of(rec(1, "A-152"), rec(2, "A-215")),
              List.of(inv(10, "A-125"), invoice(11, A, "Q-1", "7.00", "1.00")));

      for (long id : new long[] {1, 2}) {
        assertThat(of(m, id).reason()).isEqualTo(Reason.SEVERAL_RECORDS_FIT);
        assertThat(of(m, id).invoiceId()).isNull();
        assertThat(of(m, id).couldBeIds()).containsExactly(10L);
        assertThat(of(m, id).couldBe()).isEqualTo(1);
      }
    }

    @Test
    void anInvoiceThatSeveralRecordsClaimedInRoundThreeIsNotUsed() {
      // PV-3 has a short form of the invoice, so it must still find it unused in the leftover
      // check.
      Matching m =
          match(
              List.of(rec(1, "A-152"), rec(2, "A-215"), rec(3, "125")), List.of(inv(10, "A-125")));

      assertThat(of(m, 3).reason()).isEqualTo(Reason.SHORT_NUMBER);
    }

    @Test
    void aMistypedNumberIsNotTriedBeforeTheEarlierRoundsHaveRun() {
      // PV-2 has the same number as the invoice, PV-1 is one slip away. PV-2 wins round 1.
      Matching m = match(List.of(rec(1, "A-152"), rec(2, "A-125")), List.of(inv(10, "A-125")));

      assertThat(of(m, 2).reason()).isEqualTo(Reason.SAME_NUMBER);
      assertThat(of(m, 1).reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
    }
  }

  @Nested
  @Tag("R6")
  @Tag("R8")
  class LeftoverTable {

    @Test
    void line1AUsedInvoiceWithTheSameNumberIsAPossibleDuplicate() {
      MatchOutcome o = one(record("PV-1", A, "A-1", "9.00", "1.00"), approved(inv(10, "A-1")));

      assertThat(o.reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
      assertThat(o.invoiceId()).isEqualTo(10L);
    }

    @Test
    void line1NamesTheFirstInvoiceInCharacterOrderWhateverTheOrderOfArrival() {
      PurchaseLine record = record("PV-1", A, "A-1", "9.00", "1.00");
      List<InvoiceLine> invoices =
          List.of(approved(inv(20, "A-1")), approved(inv(10, "A-01")), approved(inv(30, "A.1")));

      assertThat(of(match(List.of(record), invoices), 1).invoiceId()).isEqualTo(10L);
      assertThat(of(match(List.of(record), invoices.reversed()), 1).invoiceId()).isEqualTo(10L);
    }

    @Test
    void line1IgnoresAUsedInvoiceThatOnlyHasAShortFormOfTheNumber() {
      MatchOutcome o =
          one(record("PV-1", A, "125", "9.00", "1.00"), approved(inv(10, "26OCT_COL_00125")));

      assertThat(o.reason()).isEqualTo(Reason.NOTHING_FOUND);
    }

    @Test
    void line2AnotherSupplierHasAnUnusedInvoiceWithTheSameNumberAndAgreeingAmounts() {
      MatchOutcome o = one(rec(1, "N-1"), invoice(10, B, "N-1", NET, VAT));

      assertThat(o.reason()).isEqualTo(Reason.OTHER_SUPPLIER_FITS);
      assertThat(o.couldBeIds()).containsExactly(10L);
    }

    @Test
    void line2NamesTheInvoicesOfSeveralSuppliersByNumberThenTin() {
      MatchOutcome o =
          one(
              rec(1, "N-1"),
              invoice(10, "999100009", "N-1", NET, VAT),
              invoice(11, B, "N-1", NET, VAT),
              invoice(12, "999100003", "N-01", NET, VAT));

      assertThat(o.reason()).isEqualTo(Reason.OTHER_SUPPLIER_FITS);
      assertThat(o.couldBeIds()).containsExactly(12L, 11L, 10L);
    }

    @Test
    void line2NeedsTheSameNumberNotOnlyTheSameAmountsAtAnotherSupplier() {
      Matching m =
          match(
              List.of(record("PV-1", A, "Q-7", NET, VAT)),
              List.of(invoice(10, B, "N-1", NET, VAT)));

      assertThat(of(m, 1).reason()).isEqualTo(Reason.NOTHING_FOUND);
      assertThat(m.unrecordedInvoiceIds()).containsExactly(10L);
    }

    @Test
    void line2IgnoresAnInvoiceOfAnotherSupplierThatIsUsed() {
      MatchOutcome o = one(rec(1, "N-1"), approved(invoice(10, B, "N-1", NET, VAT)));

      assertThat(o.reason()).isEqualTo(Reason.NOTHING_FOUND);
    }

    @Test
    void line2IgnoresAnInvoiceOfAnotherSupplierWithOtherAmounts() {
      MatchOutcome o = one(rec(1, "N-1"), invoice(10, B, "N-1", "5000.00", "900.00"));

      assertThat(o.reason()).isEqualTo(Reason.NOTHING_FOUND);
    }

    @Test
    void line1ComesBeforeLine2() {
      MatchOutcome o =
          one(
              rec(1, "N-1"),
              approved(invoice(10, A, "N-1", "5000.00", "900.00")),
              invoice(11, B, "N-1", NET, VAT));

      assertThat(o.reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
    }

    @Test
    void line3OneUnusedInvoiceFitsTheNumberButNotTheAmounts() {
      MatchOutcome o = one(record("PV-1", A, "A-1", "1500.00", "180.00"), inv(10, "A-1"));

      assertThat(o.reason()).isEqualTo(Reason.AMOUNTS_DIFFER);
      assertThat(o.difference()).isEqualTo(Difference.NET);
      assertThat(o.invoiceId()).isEqualTo(10L);
    }

    @Test
    void line3ASHortFormAlsoFitsTheNumber() {
      MatchOutcome o =
          one(record("PV-1", A, "125", "1000.00", "250.00"), inv(10, "26OCT_COL_00125"));

      assertThat(o.reason()).isEqualTo(Reason.AMOUNTS_DIFFER);
      assertThat(o.difference()).isEqualTo(Difference.VAT);
    }

    @Test
    void line3IgnoresAFittingInvoiceThatIsUsed() {
      MatchOutcome o =
          one(record("PV-1", A, "125", "1500.00", "250.00"), approved(inv(10, "26OCT_COL_00125")));

      assertThat(o.reason()).isEqualTo(Reason.NOTHING_FOUND);
    }

    @Test
    void line2ComesBeforeLine3() {
      MatchOutcome o =
          one(
              record("PV-1", A, "N-1", NET, VAT),
              invoice(10, A, "N-1", "5000.00", "900.00"),
              invoice(11, B, "N-1", NET, VAT));

      assertThat(o.reason()).isEqualTo(Reason.OTHER_SUPPLIER_FITS);
    }

    @Test
    void line4SeveralUnusedInvoicesFitTheNumber() {
      MatchOutcome o =
          one(
              record("PV-1", A, "126", "5000.00", "900.00"),
              inv(10, "X-126"),
              inv(11, "Y-126"),
              approved(inv(12, "Z-126")));

      assertThat(o.reason()).isEqualTo(Reason.SEVERAL_INVOICES_FIT);
      assertThat(o.couldBeIds()).containsExactly(10L, 11L);
      assertThat(o.couldBe()).isEqualTo(2);
    }

    @Test
    void line3ComesBeforeLine5() {
      // The invoice with the amounts has an unrelated number, the one with the number is alone.
      MatchOutcome o =
          one(
              record("PV-1", A, "A-1", "5000.00", "900.00"),
              inv(10, "A-1"),
              invoice(11, A, "Q-7", "5000.00", "900.00"));

      assertThat(o.reason()).isEqualTo(Reason.AMOUNTS_DIFFER);
      assertThat(o.invoiceId()).isEqualTo(10L);
    }

    @Test
    void line5AnUnusedInvoiceHasTheAmountsAndAnUnrelatedNumber() {
      MatchOutcome o = one(rec(1, "INV 9913"), inv(10, "26OCT_COL_00160"));

      assertThat(o.reason()).isEqualTo(Reason.ONLY_AMOUNT_FITS);
      assertThat(o.couldBeIds()).containsExactly(10L);
    }

    @Test
    void line5IgnoresAnInvoiceThatIsUsed() {
      MatchOutcome o = one(rec(1, "INV 9913"), approved(inv(10, "26OCT_COL_00160")));

      assertThat(o.reason()).isEqualTo(Reason.NOTHING_FOUND);
    }

    @Test
    void line5AMatchedInvoiceIsNoLongerAFitForOtherRecords() {
      // PV-1 matches the only invoice. PV-2 has the amounts but another number: nothing is left.
      Matching m = match(List.of(rec(1, "A-1"), rec(2, "ZZ-9")), List.of(inv(10, "A-1")));

      assertThat(of(m, 2).reason()).isEqualTo(Reason.NOTHING_FOUND);
    }

    @Test
    void line6NothingFits() {
      MatchOutcome o = one(rec(1, "A-1"), invoice(10, A, "Q-7", "5000.00", "900.00"));

      assertThat(o.reason()).isEqualTo(Reason.NOTHING_FOUND);
      assertThat(o.invoiceId()).isNull();
      assertThat(o.difference()).isNull();
      assertThat(o.couldBeIds()).isEmpty();
    }

    @Test
    void aRecordWithNoUsableNumberNeverHasTheSameNumber() {
      MatchOutcome o = one(rec(1, "---"), inv(10, "---"));

      assertThat(o.reason()).isEqualTo(Reason.ONLY_AMOUNT_FITS);
    }
  }

  @Nested
  @Tag("R6")
  class SayWhy {

    @Test
    void theNumberSaysWhichAmountsDiffer() {
      assertThat(one(record("PV-1", A, "A-1", "1500.00", "180.00"), inv(10, "A-1")).difference())
          .isEqualTo(Difference.NET);
      assertThat(one(record("PV-1", A, "A-1", "1000.00", "250.00"), inv(10, "A-1")).difference())
          .isEqualTo(Difference.VAT);
      assertThat(one(record("PV-1", A, "A-1", "1500.00", "250.00"), inv(10, "A-1")).difference())
          .isEqualTo(Difference.BOTH);
    }

    @Test
    void aCreditNoteThatTheRecordDidNotDeductIsSaidSo() {
      InvoiceLine credited = afterCreditNote(inv(10, "A-1"), "400.00", "72.00");

      MatchOutcome o = one(rec(1, "A-1"), credited);

      assertThat(o.reason()).isEqualTo(Reason.CREDIT_NOTE_NOT_DEDUCTED);
      assertThat(o.difference()).isEqualTo(Difference.BOTH);
    }

    @Test
    void aCreditNoteThatOnlyTookOffTheNetAmountNamesTheNetAmount() {
      InvoiceLine credited = afterCreditNote(inv(10, "A-1"), "400.00", "0.50");

      MatchOutcome o = one(rec(1, "A-1"), credited);

      assertThat(o.reason()).isEqualTo(Reason.CREDIT_NOTE_NOT_DEDUCTED);
      assertThat(o.difference()).isEqualTo(Difference.NET);
    }

    @Test
    void aCreditNoteDoesNotExplainARecordThatAgreesWithNeitherAmount() {
      InvoiceLine credited = afterCreditNote(inv(10, "A-1"), "400.00", "72.00");

      MatchOutcome o = one(record("PV-1", A, "A-1", "777.00", "99.00"), credited);

      assertThat(o.reason()).isEqualTo(Reason.AMOUNTS_DIFFER);
    }

    @Test
    void theRecordAgreeingWithTheFullAmountsWithinOneRupeeStillBlamesTheCreditNote() {
      InvoiceLine credited = afterCreditNote(inv(10, "A-1"), "400.00", "72.00");

      MatchOutcome o = one(record("PV-1", A, "A-1", "1000.90", "179.10"), credited);

      assertThat(o.reason()).isEqualTo(Reason.CREDIT_NOTE_NOT_DEDUCTED);
    }

    @Test
    void anInvoiceWithNothingLeftAndNoCreditNoteIsStillOnlyAmountsDiffer() {
      InvoiceLine zero =
          new InvoiceLine(10, A, "A-1", d("0.00"), d("0.00"), d("0.00"), d("0.00"), false);

      MatchOutcome o = one(record("PV-1", A, "A-1", "0.00", "0.00"), zero);

      assertThat(o.reason()).isEqualTo(Reason.AMOUNTS_DIFFER);
      assertThat(o.difference()).isEqualTo(Difference.BOTH);
    }

    @Test
    void everyReasonBelongsToTheResultOfTheSchema() {
      assertThat(Reason.SAME_NUMBER.result()).isEqualTo(Result.MATCHED);
      assertThat(Reason.SHORT_NUMBER.result()).isEqualTo(Result.MATCHED);
      assertThat(Reason.MISTYPED_NUMBER.result()).isEqualTo(Result.MATCHED);
      assertThat(Reason.AMOUNTS_DIFFER.result()).isEqualTo(Result.AMOUNT_DIFFERS);
      assertThat(Reason.CREDIT_NOTE_NOT_DEDUCTED.result()).isEqualTo(Result.AMOUNT_DIFFERS);
      assertThat(Reason.INVOICE_ALREADY_USED.result()).isEqualTo(Result.POSSIBLE_DUPLICATE);
      assertThat(Reason.SEVERAL_INVOICES_FIT.result()).isEqualTo(Result.UNCLEAR);
      assertThat(Reason.SEVERAL_RECORDS_FIT.result()).isEqualTo(Result.UNCLEAR);
      assertThat(Reason.NUMBER_AND_AMOUNT_DISAGREE.result()).isEqualTo(Result.UNCLEAR);
      assertThat(Reason.OTHER_SUPPLIER_FITS.result()).isEqualTo(Result.UNCLEAR);
      assertThat(Reason.ONLY_AMOUNT_FITS.result()).isEqualTo(Result.UNCLEAR);
      assertThat(Reason.NOTHING_FOUND.result()).isEqualTo(Result.NOT_REPORTED);
    }
  }

  @Nested
  @Tag("R7")
  @Tag("R8")
  class UnclearAndUnrecorded {

    private List<InvoiceLine> manyWithTheSameAmount(int count) {
      List<InvoiceLine> invoices = new ArrayList<>();
      for (int i = 1; i <= count; i++) {
        invoices.add(inv(i, "Z-" + i));
      }
      return invoices;
    }

    @Tag("T21")
    @Test
    void anUnclearRecordKeepsTheFirst20ByNumberAndCountsAll() {
      Matching m = match(List.of(rec(1, "QQQ")), manyWithTheSameAmount(25));

      MatchOutcome o = of(m, 1);
      assertThat(o.reason()).isEqualTo(Reason.ONLY_AMOUNT_FITS);
      assertThat(o.couldBe()).isEqualTo(25);
      assertThat(o.couldBeIds()).hasSize(20);
      // Plain character order: Z-1, Z-10 ... Z-19, Z-2, Z-20 ...
      assertThat(o.couldBeIds())
          .startsWith(1L, 10L, 11L, 12L, 13L, 14L, 15L, 16L, 17L, 18L, 19L, 2L, 20L);
    }

    @Test
    void theInvoicesAreKeptByNumberThenTinAcrossVatRupees() {
      // Their VAT left is in the rupees 179, 180 and 181 of the record. B-1 is found in rupee 179
      // and A-1 in rupee 181, so a list in the order of the lookup would put B-1 first.
      Matching m =
          match(
              List.of(record("PV-1", A, "QQQ", "1000.00", "180.00")),
              List.of(
                  invoice(10, A, "B-1", "1000.00", "179.60"),
                  invoice(11, A, "A-1", "1000.00", "180.40"),
                  invoice(12, A, "A-0", "1000.00", "180.00")));

      assertThat(of(m, 1).couldBeIds()).containsExactly(12L, 11L, 10L);
    }

    @Test
    void theFirst20ByNumberAreKeptWhenTheInvoicesLieInSeveralVatRupees() {
      String[] vats = {"179.60", "180.00", "180.40"};
      List<InvoiceLine> invoices = new ArrayList<>();
      for (int i = 25; i >= 1; i--) {
        invoices.add(invoice(i, A, String.format("Z-%02d", i), "1000.00", vats[i % 3]));
      }

      MatchOutcome o =
          of(match(List.of(record("PV-1", A, "QQQ", "1000.00", "180.00")), invoices), 1);

      assertThat(o.couldBe()).isEqualTo(25);
      assertThat(o.couldBeIds())
          .containsExactly(
              1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L, 13L, 14L, 15L, 16L, 17L, 18L, 19L,
              20L);
    }

    @Test
    void anInvoiceBeyondTheFirst20IsStillNamedSoItIsNotUnrecorded() {
      Matching m = match(List.of(rec(1, "QQQ")), manyWithTheSameAmount(25));

      assertThat(m.unrecordedInvoiceIds()).isEmpty();
    }

    @Test
    void everyInvoiceOfTwoLongListsWithDifferentAmountsIsNamed() {
      List<InvoiceLine> invoices = new ArrayList<>();
      for (int i = 1; i <= 150; i++) {
        invoices.add(invoice(i, A, "X-" + i, "1000.00", "180.00"));
        invoices.add(invoice(1000 + i, A, "Y-" + i, "3000.00", "540.00"));
      }
      List<PurchaseLine> records =
          List.of(
              record("PV-1", A, "QQQ", "1000.00", "180.00"),
              record("PV-2", A, "RRR", "3000.00", "540.00"));

      Matching m = match(records, invoices);

      assertThat(of(m, 1).couldBe()).isEqualTo(150);
      assertThat(of(m, 2).couldBe()).isEqualTo(150);
      assertThat(m.unrecordedInvoiceIds()).isEmpty();
    }

    @Test
    void anInvoiceWithVatLeftThatNoRecordNamesIsNotInYourRecords() {
      Matching m =
          match(
              List.of(rec(1, "A-1")),
              List.of(inv(10, "A-1"), invoice(11, A, "Q-1", "5000.00", "900.00")));

      assertThat(m.unrecordedInvoiceIds()).containsExactly(11L);
    }

    @Test
    void anInvoiceThatAnApprovedRecordHasIsNotUnrecorded() {
      Matching m = match(List.of(), List.of(approved(inv(10, "A-1"))));

      assertThat(m.unrecordedInvoiceIds()).isEmpty();
    }

    @Test
    void anInvoiceWithNoVatLeftIsNotUnrecorded() {
      InvoiceLine usedUp = afterCreditNote(inv(10, "A-1"), "1000.00", "180.00");

      assertThat(match(List.of(), List.of(usedUp)).unrecordedInvoiceIds()).isEmpty();
    }

    @Test
    void anInvoiceThatOnlyHasNetLeftIsNotUnrecordedWhenItHasNoVat() {
      InvoiceLine noVat = afterCreditNote(inv(10, "A-1"), "0.00", "180.00");

      assertThat(match(List.of(), List.of(noVat)).unrecordedInvoiceIds()).isEmpty();
    }

    @Test
    void anInvoiceNamedByAPossibleDuplicateIsNotUnrecorded() {
      Matching m = match(List.of(rec(1, "A-1")), List.of(approved(inv(10, "A-1"))));

      assertThat(m.unrecordedInvoiceIds()).isEmpty();
    }

    @Test
    void anInvoiceNamedByAnAmountDifferenceIsNotUnrecorded() {
      Matching m =
          match(List.of(record("PV-1", A, "A-1", "1500.00", "180.00")), List.of(inv(10, "A-1")));

      assertThat(m.unrecordedInvoiceIds()).isEmpty();
    }

    @Test
    void unrecordedInvoicesComeByNumberThenTin() {
      Matching m =
          match(
              List.of(),
              List.of(
                  invoice(1, B, "N-2", NET, VAT),
                  invoice(2, B, "N-1", NET, VAT),
                  invoice(3, A, "N-1", NET, VAT)));

      assertThat(m.unrecordedInvoiceIds()).containsExactly(3L, 2L, 1L);
    }
  }

  @Nested
  @Tag("R6")
  class AmountsInTheMatcher {

    @Test
    void anInvoiceThatCreditNotesUsedUpIsNeverMatched() {
      InvoiceLine usedUp = afterCreditNote(invoice(10, A, "A-1", "0.90", "0.90"), "0.90", "0.90");

      MatchOutcome o = one(record("PV-1", A, "A-1", "0.90", "0.90"), usedUp);

      assertThat(o.result()).isNotEqualTo(Result.MATCHED);
    }

    @Test
    void matchesOnTheAmountsLeftAfterCreditNotes() {
      InvoiceLine credited = afterCreditNote(inv(10, "A-1"), "400.00", "72.00");

      MatchOutcome o = one(record("PV-1", A, "A-1", "600.00", "108.00"), credited);

      assertThat(o.reason()).isEqualTo(Reason.SAME_NUMBER);
    }

    @Test
    void aSupplierIsOnlyMatchedWithItsOwnInvoices() {
      MatchOutcome o = one(rec(1, "A-1"), invoice(10, B, "A-1", NET, VAT));

      assertThat(o.reason()).isEqualTo(Reason.OTHER_SUPPLIER_FITS);
    }

    @Test
    void aVatWholeRupeeNextDoorStillFindsTheInvoice() {
      // 179.60 is in rupee 179 and 180.40 in rupee 180, and they are 0.80 apart.
      MatchOutcome o =
          one(
              record("PV-1", A, "A-125", "1000.00", "179.60"),
              invoice(10, A, "A-152", "1000.00", "180.40"));

      assertThat(o.reason()).isEqualTo(Reason.MISTYPED_NUMBER);
    }

    @Test
    void aVatJustOverOneRupeeAwayIsNotFound() {
      MatchOutcome o =
          one(
              record("PV-1", A, "A-125", "1000.00", "178.99"),
              invoice(10, A, "A-152", "1000.00", "180.00"));

      assertThat(o.reason()).isEqualTo(Reason.NOTHING_FOUND);
    }
  }
}
