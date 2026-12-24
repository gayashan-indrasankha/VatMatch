package lk.vatmatch.matching;

import static lk.vatmatch.matching.Lines.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The twelve worked examples and the two extra ones of "Worked examples" in docs/design.md. */
@Tag("R6")
@Tag("R7")
@Tag("R8")
@Tag("R9")
class MatcherExamplesTest {

  // Invoice ids: 1 to 13 in the order of the table in the design.
  private static final InvoiceLine COL_125 =
      invoice(1, A, "26OCT_COL_00125", "10000.00", "1800.00");
  private static final InvoiceLine COL_126 =
      invoice(2, A, "26OCT_COL_00126", "25000.00", "4500.00");
  private static final InvoiceLine KAN_126 = invoice(3, A, "26OCT_KAN_00126", "8000.00", "1440.00");
  private static final InvoiceLine COL_131 =
      invoice(4, A, "26OCT_COL_00131", "60000.00", "10800.00");
  private static final InvoiceLine COL_140 =
      afterCreditNote(invoice(5, A, "26OCT_COL_00140", "40000.00", "7200.00"), "5000.00", "900.00");
  private static final InvoiceLine COL_150 =
      invoice(6, A, "26OCT_COL_00150", "15000.00", "2700.00");
  private static final InvoiceLine COL_160 = invoice(7, A, "26OCT_COL_00160", "9000.00", "1620.00");
  private static final InvoiceLine COL_170 =
      invoice(8, A, "26OCT_COL_00170", "12000.00", "2160.00");
  private static final InvoiceLine COL_171 =
      invoice(9, A, "26OCT_COL_00171", "14000.00", "2520.00");
  private static final InvoiceLine COL_180 =
      invoice(10, A, "26OCT_COL_00180", "22000.00", "3960.00");
  private static final InvoiceLine COL_190 = invoice(11, A, "26OCT_COL_00190", "5000.00", "900.00");
  private static final InvoiceLine GAL_11 =
      invoice(12, B, "26OCT_GAL_00011", "30000.00", "5400.00");
  private static final InvoiceLine GAL_12 =
      invoice(13, B, "26OCT_GAL_00012", "30000.00", "5400.00");

  private static Matching matching;

  @BeforeAll
  static void matchTheSampleMonth() {
    List<PurchaseLine> records =
        List.of(
            record("PV-1001", A, "26OCT_COL_00125", "2026-10-05", "10000.00", "1800.00"),
            record("PV-1002", A, "26oct-col-126", "2026-10-05", "25000.40", "4500.07"),
            record("PV-1003", A, "126", "2026-10-06", "8000.00", "1440.00"),
            record("PV-1004", A, "26OCT_COL_00113", "2026-10-07", "60000.00", "10800.00"),
            record("PV-1005", A, "26OCT_COL_00125", "2026-10-08", "10000.00", "1800.00"),
            record("PV-1006", A, "26OCT_COL_00140", "2026-10-12", "40000.00", "7200.00"),
            record("PV-1007", A, "26OCT_COL_00150", "2026-10-14", "16500.00", "2970.00"),
            record("PV-1008", A, "26OCT_COL_00170", "2026-10-19", "14000.00", "2520.00"),
            record("PV-1009", B, "26OCT_GAL_00021", "2026-10-20", "30000.00", "5400.00"),
            record("PV-1010", A, "INV 9913", "2026-10-21", "9000.00", "1620.00"),
            record("PV-1011", B, "26OCT_COL_00180", "2026-10-22", "22000.00", "3960.00"),
            record("PV-1012", A, "26OCT_COL_00200", "2026-10-26", "12500.00", "2250.00"));
    List<InvoiceLine> invoices =
        List.of(
            COL_125, COL_126, KAN_126, COL_131, COL_140, COL_150, COL_160, COL_170, COL_171,
            COL_180, COL_190, GAL_11, GAL_12);
    matching = Matcher.match(records, invoices);
  }

  private static void assertMatched(long purchase, Reason reason, InvoiceLine invoice) {
    MatchOutcome o = of(matching, purchase);
    assertThat(o.reason()).isEqualTo(reason);
    assertThat(o.result()).isEqualTo(Result.MATCHED);
    assertThat(o.invoiceId()).isEqualTo(invoice.id());
    assertThat(o.difference()).isNull();
    assertThat(o.couldBe()).isZero();
  }

  @Test
  void pv1001HasTheSameNumber() {
    assertMatched(1001, Reason.SAME_NUMBER, COL_125);
  }

  @Test
  void pv1002HasTheSameNumberAndAmountsWithinOneRupee() {
    assertMatched(1002, Reason.SAME_NUMBER, COL_126);
  }

  @Test
  void pv1003HasAShortNumberThatOnlyOneInvoiceFits() {
    assertMatched(1003, Reason.SHORT_NUMBER, KAN_126);
  }

  @Test
  void pv1004HasAMistypedNumber() {
    assertMatched(1004, Reason.MISTYPED_NUMBER, COL_131);
  }

  @Test
  void pv1005IsAPossibleDuplicateOfPv1001() {
    MatchOutcome o = of(matching, 1005);
    assertThat(o.reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
    assertThat(o.result()).isEqualTo(Result.POSSIBLE_DUPLICATE);
    assertThat(o.invoiceId()).isEqualTo(COL_125.id());
  }

  @Test
  void pv1006DidNotDeductTheCreditNote() {
    MatchOutcome o = of(matching, 1006);
    assertThat(o.reason()).isEqualTo(Reason.CREDIT_NOTE_NOT_DEDUCTED);
    assertThat(o.result()).isEqualTo(Result.AMOUNT_DIFFERS);
    assertThat(o.difference()).isEqualTo(Difference.BOTH);
    assertThat(o.invoiceId()).isEqualTo(COL_140.id());
  }

  @Test
  void pv1007HasOtherAmounts() {
    MatchOutcome o = of(matching, 1007);
    assertThat(o.reason()).isEqualTo(Reason.AMOUNTS_DIFFER);
    assertThat(o.difference()).isEqualTo(Difference.BOTH);
    assertThat(o.invoiceId()).isEqualTo(COL_150.id());
  }

  @Test
  void pv1008HasANumberAndAnAmountThatPointToDifferentInvoices() {
    MatchOutcome o = of(matching, 1008);
    assertThat(o.reason()).isEqualTo(Reason.NUMBER_AND_AMOUNT_DISAGREE);
    assertThat(o.result()).isEqualTo(Result.UNCLEAR);
    assertThat(o.invoiceId()).isNull();
    assertThat(o.couldBeIds()).containsExactly(COL_170.id(), COL_171.id());
    assertThat(o.couldBe()).isEqualTo(2);
  }

  @Test
  void pv1009FitsTwoInvoices() {
    MatchOutcome o = of(matching, 1009);
    assertThat(o.reason()).isEqualTo(Reason.SEVERAL_INVOICES_FIT);
    assertThat(o.couldBeIds()).containsExactly(GAL_11.id(), GAL_12.id());
  }

  @Test
  void pv1010OnlyTheAmountFits() {
    MatchOutcome o = of(matching, 1010);
    assertThat(o.reason()).isEqualTo(Reason.ONLY_AMOUNT_FITS);
    assertThat(o.couldBeIds()).containsExactly(COL_160.id());
    assertThat(o.couldBe()).isEqualTo(1);
  }

  @Test
  void pv1011FitsAnInvoiceOfAnotherSupplier() {
    MatchOutcome o = of(matching, 1011);
    assertThat(o.reason()).isEqualTo(Reason.OTHER_SUPPLIER_FITS);
    assertThat(o.couldBeIds()).containsExactly(COL_180.id());
  }

  @Test
  void pv1012IsNotReportedBySupplier() {
    MatchOutcome o = of(matching, 1012);
    assertThat(o.reason()).isEqualTo(Reason.NOTHING_FOUND);
    assertThat(o.result()).isEqualTo(Result.NOT_REPORTED);
    assertThat(o.invoiceId()).isNull();
    assertThat(o.couldBe()).isZero();
  }

  @Test
  void onlyInvoice190IsNotInYourRecords() {
    assertThat(matching.unrecordedInvoiceIds()).containsExactly(COL_190.id());
  }

  @Test
  void givesOneOutcomeForEachRecord() {
    assertThat(matching.outcomes()).hasSize(12);
  }

  @Test
  void aCreditNoteThatTookEverythingStillBlocksTheMatch() {
    // Extra example 1 of draft 2: Rs 0.90 net and Rs 0.90 VAT, all taken off by a credit note.
    InvoiceLine usedUp = afterCreditNote(invoice(1, A, "X-1", "0.90", "0.90"), "0.90", "0.90");
    Matching m = match(List.of(record("PV-1", A, "X-1", "0.90", "0.90")), List.of(usedUp));

    MatchOutcome o = of(m, 1);
    assertThat(o.reason()).isEqualTo(Reason.CREDIT_NOTE_NOT_DEDUCTED);
    assertThat(o.difference()).isEqualTo(Difference.BOTH);
    assertThat(o.invoiceId()).isEqualTo(1L);
  }

  @Test
  void twoUsedInvoicesWithTheSameTidyNumberNameTheFirstInCharacterOrder() {
    // Extra example 2 of draft 2. A-01 comes before A-1 in plain character order.
    List<InvoiceLine> invoices =
        List.of(
            approved(invoice(7, A, "A-1", "100.00", "18.00")),
            approved(invoice(8, A, "A-01", "100.00", "18.00")));
    PurchaseLine record = record("PV-1", A, "a 1", "999.00", "99.00");

    for (List<InvoiceLine> order : List.of(invoices, invoices.reversed())) {
      MatchOutcome o = of(match(List.of(record), order), 1);
      assertThat(o.reason()).isEqualTo(Reason.INVOICE_ALREADY_USED);
      assertThat(o.invoiceId()).isEqualTo(8L);
    }
  }
}
