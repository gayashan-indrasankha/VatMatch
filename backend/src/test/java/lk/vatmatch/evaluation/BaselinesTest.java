package lk.vatmatch.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.PurchaseLine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The three simple methods follow the table "Four methods on the same data" in docs/quality.md. */
@Tag("Q1")
class BaselinesTest {

  private static final String A = "999200001";
  private static final String B = "999200002";

  private static PurchaseLine record(
      long id, String tin, String number, String date, String net, String vat) {
    return new PurchaseLine(
        id,
        "PV-" + id,
        tin,
        number,
        LocalDate.parse(date),
        new BigDecimal(net),
        new BigDecimal(vat));
  }

  private static InvoiceLine invoice(long id, String tin, String number, String net, String vat) {
    return new InvoiceLine(
        id,
        tin,
        number,
        new BigDecimal(net),
        new BigDecimal(vat),
        new BigDecimal(net),
        new BigDecimal(vat),
        false);
  }

  private static long matchedInvoice(Map<Long, Verdict> verdicts, long recordId) {
    Verdict verdict = verdicts.get(recordId);
    return verdict.result() == lk.vatmatch.matching.Result.MATCHED ? verdict.invoiceId() : -1;
  }

  // --- Exact -----------------------------------------------------------------------------------

  @Test
  void exactNeedsTheSameTextAndTheSameAmounts() {
    var invoices = List.of(invoice(1, A, "26OCT_COL_00125", "1000.00", "180.00"));
    MatchingMethod exact = Baselines.exact();

    assertThat(
            matchedInvoice(
                exact.run(
                    List.of(record(1, A, "26OCT_COL_00125", "2026-10-05", "1000.00", "180.00")),
                    invoices),
                1))
        .isEqualTo(1);
    assertThat(
            matchedInvoice(
                exact.run(
                    List.of(record(1, A, "26oct_col_00125", "2026-10-05", "1000.00", "180.00")),
                    invoices),
                1))
        .isEqualTo(-1);
    assertThat(
            matchedInvoice(
                exact.run(
                    List.of(record(1, A, "26OCT_COL_00125", "2026-10-05", "1000.01", "180.00")),
                    invoices),
                1))
        .isEqualTo(-1);
    assertThat(
            matchedInvoice(
                exact.run(
                    List.of(record(1, B, "26OCT_COL_00125", "2026-10-05", "1000.00", "180.00")),
                    invoices),
                1))
        .isEqualTo(-1);
  }

  @Test
  void exactComparesAmountsAsNumbersAndNotAsText() {
    var invoices = List.of(invoice(1, A, "X1", "1000.00", "180.00"));
    var records = List.of(record(1, A, "X1", "2026-10-05", "1000.0", "180"));

    assertThat(matchedInvoice(Baselines.exact().run(records, invoices), 1)).isEqualTo(1);
  }

  // --- Normalized ------------------------------------------------------------------------------

  @Test
  void normalizedTidiesTheNumberAndAllowsOneRupeeOnBothAmounts() {
    var invoices = List.of(invoice(1, A, "26OCT_COL_00125", "1000.00", "180.00"));
    MatchingMethod normalized = Baselines.normalized();

    assertThat(
            matchedInvoice(
                normalized.run(
                    List.of(record(1, A, "26oct-col-125", "2026-10-05", "1000.60", "179.40")),
                    invoices),
                1))
        .isEqualTo(1);
    assertThat(
            matchedInvoice(
                normalized.run(
                    List.of(record(1, A, "26oct-col-125", "2026-10-05", "1001.00", "181.00")),
                    invoices),
                1))
        .as("exactly one rupee still agrees")
        .isEqualTo(1);
    assertThat(
            matchedInvoice(
                normalized.run(
                    List.of(record(1, A, "26oct-col-125", "2026-10-05", "1001.01", "180.00")),
                    invoices),
                1))
        .isEqualTo(-1);
    assertThat(
            matchedInvoice(
                normalized.run(
                    List.of(record(1, A, "26oct-col-125", "2026-10-05", "1000.00", "178.99")),
                    invoices),
                1))
        .isEqualTo(-1);
  }

  @Test
  void normalizedDoesNotAcceptAShortenedOrASlippedNumber() {
    var invoices = List.of(invoice(1, A, "26OCT_COL_00125", "1000.00", "180.00"));

    assertThat(
            matchedInvoice(
                Baselines.normalized()
                    .run(List.of(record(1, A, "125", "2026-10-05", "1000.00", "180.00")), invoices),
                1))
        .isEqualTo(-1);
    assertThat(
            matchedInvoice(
                Baselines.normalized()
                    .run(
                        List.of(record(1, A, "26OCT_COL_00152", "2026-10-05", "1000.00", "180.00")),
                        invoices),
                1))
        .isEqualTo(-1);
  }

  // --- Broad heuristic -------------------------------------------------------------------------

  @Test
  void broadAcceptsAOneSlipNumberWithTheSameNet() {
    var invoices = List.of(invoice(1, A, "26OCT_COL_00125", "1000.00", "180.00"));
    var records = List.of(record(1, A, "26OCT_COL_00152", "2026-10-05", "1000.00", "180.00"));

    assertThat(matchedInvoice(Baselines.broad().run(records, invoices), 1)).isEqualTo(1);
  }

  @Test
  void broadWantsAScoreOfAtLeastPointSix() {
    // The same number gives 0.6, so a net that is 100% away (score 0.6 + 0) is still enough ...
    var invoices = List.of(invoice(1, A, "ABC123", "1000.00", "180.00"));
    var far = List.of(record(1, A, "ABC123", "2026-10-05", "2000.00", "360.00"));
    // net similarity 0.5, so the score is 0.6 + 0.2 = 0.8 here
    assertThat(Baselines.broadScore(far.get(0), invoices.get(0))).isBetween(0.79, 0.81);
    assertThat(matchedInvoice(Baselines.broad().run(far, invoices), 1)).isEqualTo(1);

    // An unrelated number with the same amount: 0.4 + 0.6 * similarity. Similar 0 gives 0.4, below
    // the limit.
    var unrelated = List.of(record(2, A, "ZZZZZZ", "2026-10-05", "1000.00", "180.00"));
    assertThat(Baselines.broadScore(unrelated.get(0), invoices.get(0))).isBetween(0.39, 0.41);
    assertThat(matchedInvoice(Baselines.broad().run(unrelated, invoices), 2)).isEqualTo(-1);
  }

  @Test
  void broadIgnoresOtherSuppliers() {
    var invoices = List.of(invoice(1, B, "ABC123", "1000.00", "180.00"));
    var records = List.of(record(1, A, "ABC123", "2026-10-05", "1000.00", "180.00"));

    assertThat(matchedInvoice(Baselines.broad().run(records, invoices), 1)).isEqualTo(-1);
  }

  @Test
  void broadTakesTheBestScoreFirstEvenFromALaterRecord() {
    var invoices = List.of(invoice(1, A, "ABC123", "1000.00", "180.00"));
    var records =
        List.of(
            record(1, A, "ABC124", "2026-10-01", "1000.00", "180.00"), // earlier, one slip
            record(2, A, "ABC123", "2026-10-09", "1000.00", "180.00")); // later, the same number

    Map<Long, Verdict> verdicts = Baselines.broad().run(records, invoices);

    assertThat(matchedInvoice(verdicts, 2)).isEqualTo(1);
    assertThat(matchedInvoice(verdicts, 1)).isEqualTo(-1);
  }

  // --- Credit notes

  @Test
  void everyMethodComparesWithTheAmountsLeftAfterCreditNotes() {
    var invoice =
        new InvoiceLine(
            1,
            A,
            "ABC123",
            new BigDecimal("1000.00"),
            new BigDecimal("180.00"),
            new BigDecimal("600.00"),
            new BigDecimal("108.00"),
            false);
    var forgotTheCreditNote = List.of(record(1, A, "ABC123", "2026-10-05", "1000.00", "180.00"));
    var deductedIt = List.of(record(2, A, "ABC123", "2026-10-05", "600.00", "108.00"));

    for (MatchingMethod method : List.of(Baselines.exact(), Baselines.normalized())) {
      assertThat(matchedInvoice(method.run(forgotTheCreditNote, List.of(invoice)), 1))
          .as(method.name())
          .isEqualTo(-1);
      assertThat(matchedInvoice(method.run(deductedIt, List.of(invoice)), 2))
          .as(method.name())
          .isEqualTo(1);
    }
    // The broad method scores the net amount. With the net left it is a perfect score.
    assertThat(Baselines.broadScore(deductedIt.get(0), invoice)).isEqualTo(1.0);
    assertThat(Baselines.broadScore(forgotTheCreditNote.get(0), invoice)).isLessThan(1.0);
  }

  // --- All of them -----------------------------------------------------------------------------

  @Test
  void everyMethodGivesAContestedInvoiceToTheEarliestRecordAndUsesItOnce() {
    var invoices = List.of(invoice(1, A, "ABC123", "1000.00", "180.00"));
    var records =
        List.of(
            record(3, A, "ABC123", "2026-10-09", "1000.00", "180.00"),
            record(2, A, "ABC123", "2026-10-05", "1000.00", "180.00"),
            record(1, A, "ABC123", "2026-10-05", "1000.00", "180.00"));

    for (MatchingMethod method :
        List.of(Baselines.exact(), Baselines.normalized(), Baselines.broad())) {
      Map<Long, Verdict> verdicts = method.run(records, invoices);
      // PV-1 and PV-2 have the same date, so the reference decides
      assertThat(matchedInvoice(verdicts, 1)).as(method.name()).isEqualTo(1);
      assertThat(matchedInvoice(verdicts, 2)).as(method.name()).isEqualTo(-1);
      assertThat(matchedInvoice(verdicts, 3)).as(method.name()).isEqualTo(-1);
    }
  }

  @Test
  void everyMethodGivesOneVerdictForEveryRecordWhateverTheOrder() {
    var invoices =
        List.of(
            invoice(1, A, "ABC123", "1000.00", "180.00"),
            invoice(2, A, "ABC124", "1000.00", "180.00"));
    var records =
        List.of(
            record(1, A, "ABC123", "2026-10-05", "1000.00", "180.00"),
            record(2, A, "ABC124", "2026-10-05", "1000.00", "180.00"));

    for (MatchingMethod method :
        List.of(Baselines.exact(), Baselines.normalized(), Baselines.broad())) {
      assertThat(method.run(records, invoices))
          .as(method.name())
          .isEqualTo(
              method.run(
                  List.of(records.get(1), records.get(0)),
                  List.of(invoices.get(1), invoices.get(0))));
      assertThat(method.run(records, invoices)).hasSize(2);
    }
  }

  // --- tidy and distance -----------------------------------------------------------------------

  @Test
  void tidiesLikeTheDesign() {
    assertThat(Tidy.groups("26OCT_COL_00125")).containsExactly("26", "OCT", "COL", "125");
    assertThat(Tidy.groups("26oct-col-125")).containsExactly("26", "OCT", "COL", "125");
    assertThat(Tidy.groups("A-000")).containsExactly("A", "0");
    assertThat(Tidy.groups("---")).isEmpty();
  }

  @Test
  void countsEditsBetweenTwoTexts() {
    assertThat(Tidy.editDistance("26OCTCOL125", "26OCTCOL152")).isEqualTo(2);
    assertThat(Tidy.editDistance("", "ABC")).isEqualTo(3);
    assertThat(Tidy.editDistance("KITTEN", "SITTING")).isEqualTo(3);
    assertThat(Tidy.editDistance("SAME", "SAME")).isZero();
  }
}
