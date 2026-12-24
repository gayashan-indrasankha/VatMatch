package lk.vatmatch.imports.purchases;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("R2")
class ImportPlanTest {

  private static final YearMonth OCT = YearMonth.of(2026, 10);
  private static final String HEADER =
      "record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount\n";

  private static String line(String ref, String tin, String name, String date, String net) {
    return ref + "," + tin + "," + name + ",INV-" + ref + "," + date + "," + net + ",1.00";
  }

  private static PurchaseFile file(String... lines) {
    return new PurchaseFileReader().read(HEADER + String.join("\n", lines));
  }

  private static ExistingPurchase saved(String ref, YearMonth month, boolean approved, String net) {
    return new ExistingPurchase(
        ref,
        month,
        approved,
        "999100001",
        "INV-" + ref,
        LocalDate.of(2026, 10, 5),
        new BigDecimal(net),
        new BigDecimal("1.00"));
  }

  private static String row(String ref, String net) {
    return line(ref, "999100001", "Sample", "2026-10-05", net);
  }

  @Test
  void addsRowsThatAreNew() {
    var plan = ImportPlan.of(OCT, file(row("A", "10.00")), List.of());

    assertThat(plan.added()).extracting(PurchaseRow::recordRef).containsExactly("A");
    assertThat(plan.changed()).isEmpty();
    assertThat(plan.removals()).isEmpty();
  }

  @Test
  void uploadingTheSameFileTwiceGivesAnEmptyPlan() {
    var existing = List.of(saved("A", OCT, false, "10.00"), saved("B", OCT, true, "20.00"));

    var plan = ImportPlan.of(OCT, file(row("A", "10.0"), row("B", "20")), existing);

    assertThat(plan.changesNothing()).isTrue();
    assertThat(plan.repeated()).isEqualTo(2);
    assertThat(plan.rejected()).isEmpty();
  }

  @Test
  void updatesAnUnapprovedRecordThatChanged() {
    var plan =
        ImportPlan.of(OCT, file(row("A", "11.00")), List.of(saved("A", OCT, false, "10.00")));

    assertThat(plan.changed()).extracting(PurchaseRow::recordRef).containsExactly("A");
    assertThat(plan.added()).isEmpty();
  }

  @Test
  void rejectsAChangeToAnApprovedRecordAndKeepsIt() {
    var plan =
        ImportPlan.of(
            OCT,
            file(row("A", "11.00"), row("B", "5.00")),
            List.of(saved("A", OCT, true, "10.00")));

    assertThat(plan.changed()).isEmpty();
    assertThat(plan.rejected()).hasSize(1);
    assertThat(plan.rejected().get(0).problem()).contains("already approved");
    assertThat(plan.removals()).isEmpty();
  }

  @Test
  void aDifferentSpellingOfTheNameIsNoChange() {
    var plan =
        ImportPlan.of(
            OCT,
            file(line("A", "999100001", "Other Spelling", "2026-10-05", "10.00")),
            List.of(saved("A", OCT, false, "10.00")));

    assertThat(plan.changesNothing()).isTrue();
    assertThat(plan.supplierNames()).containsEntry("999100001", "Other Spelling");
  }

  @Test
  void theLastNameInTheFileWins() {
    var plan =
        ImportPlan.of(
            OCT,
            file(
                line("A", "999100001", "First", "2026-10-05", "1.00"),
                line("B", "999100001", "Second", "2026-10-05", "1.00")),
            List.of());

    assertThat(plan.supplierNames()).containsEntry("999100001", "Second");
  }

  @Test
  void removesOnlyUnapprovedRecordsThatAreMissing() {
    var existing =
        List.of(
            saved("A", OCT, false, "10.00"),
            saved("B", OCT, false, "10.00"),
            saved("C", OCT, true, "10.00"),
            saved("Z", YearMonth.of(2026, 9), false, "10.00"));

    var plan = ImportPlan.of(OCT, file(row("A", "10.00")), existing);

    assertThat(plan.removals()).containsExactly("B");
  }

  @Test
  void aRejectedRowNeverCountsAsMissing() {
    var existing = List.of(saved("A", OCT, false, "10.00"), saved("B", OCT, false, "10.00"));

    // A has a typing mistake in its TIN, so it is rejected and must stay.
    var plan =
        ImportPlan.of(
            OCT, file(line("A", "12", "S", "2026-10-05", "10.00"), row("C", "1.00")), existing);

    assertThat(plan.rejected()).hasSize(1);
    assertThat(plan.removals()).containsExactly("B");
  }

  @Test
  void aRepeatedRecordRefDoesNotRemoveTheSavedRecord() {
    var plan =
        ImportPlan.of(
            OCT,
            file(row("A", "1.00"), row("A", "2.00"), row("C", "1.00")),
            List.of(saved("A", OCT, false, "10.00")));

    assertThat(plan.removals()).isEmpty();
    assertThat(plan.rejected()).hasSize(2);
  }

  @Test
  void rejectsARecordRefThatBelongsToAnotherMonth() {
    var plan =
        ImportPlan.of(
            OCT,
            file(row("A", "10.00")),
            List.of(saved("A", YearMonth.of(2026, 9), false, "10.00")));

    assertThat(plan.added()).isEmpty();
    assertThat(plan.rejected().get(0).problem()).contains("already belongs to 2026-09");
    assertThat(plan.removals()).isEmpty();
  }

  @Test
  void aFileWithOnlyTheHeaderEmptiesTheMonthExceptApprovedRecords() {
    var existing = List.of(saved("A", OCT, false, "10.00"), saved("B", OCT, true, "10.00"));

    var plan = ImportPlan.of(OCT, file(), existing);

    assertThat(plan.removals()).containsExactly("A");
  }

  @Test
  void rowsWithNoGoodOnesChangeNothingInTheMonth() {
    var existing = List.of(saved("B", OCT, false, "10.00"));

    // The bad row has a reference that is not saved, so only the "no good row" rule keeps B.
    var plan =
        ImportPlan.of(OCT, file(line("X", "999100001", "S", "05/10/2026", "10.00")), existing);

    assertThat(plan.rejected()).hasSize(1);
    assertThat(plan.removals()).isEmpty();
    assertThat(plan.changesNothing()).isTrue();
  }

  @Test
  void theFileOfAnotherMonthChangesNothingInThisMonth() {
    var existing =
        List.of(
            saved("A", YearMonth.of(2026, 10), false, "10.00"),
            saved("N1", YearMonth.of(2026, 11), false, "10.00"));

    var plan = ImportPlan.of(YearMonth.of(2026, 11), file(row("A", "10.00")), existing);

    assertThat(plan.rejected()).hasSize(1);
    assertThat(plan.removals()).isEmpty();
  }

  @Test
  void aFileWhoseOnlyRowChangesAnApprovedRecordRemovesNothing() {
    var existing = List.of(saved("A", OCT, true, "10.00"), saved("B", OCT, false, "10.00"));

    var plan = ImportPlan.of(OCT, file(row("A", "99.00")), existing);

    assertThat(plan.rejected()).hasSize(1);
    assertThat(plan.removals()).isEmpty();
  }

  @Test
  void aRowRejectedForBadQuotesOrLengthKeepsItsSavedRecord() {
    var existing = List.of(saved("A", OCT, false, "10.00"), saved("B", OCT, false, "10.00"));
    var file =
        file(
            "A,999100001,\"Sample\"x,INV-A,2026-10-05,10.00,1.00",
            "B,999100001," + "x".repeat(3_000),
            row("C", "1.00"));

    var plan = ImportPlan.of(OCT, file, existing);

    assertThat(plan.rejected()).hasSize(2);
    assertThat(plan.removals()).isEmpty();
  }

  @Test
  void countsGoodRowsDatedInAnotherMonth() {
    var plan =
        ImportPlan.of(
            OCT,
            file(
                line("A", "999100001", "S", "2026-09-30", "1.00"),
                line("B", "999100001", "S", "2026-11-01", "1.00"),
                line("C", "999100001", "S", "2026-10-31", "1.00"),
                line("D", "999100001", "S", "bad", "1.00")),
            List.of());

    assertThat(plan.outsideMonth()).isEqualTo(2);
    assertThat(plan.added()).hasSize(3);
  }

  @Test
  void aRowRejectedForAQuoteKeepsASavedRecordWhoseRefStartsWithAnEmSpace() {
    var existing = List.of(saved("\u2003PV-1", OCT, false, "10.00"));

    var plan =
        ImportPlan.of(
            OCT,
            file("\"\u2003PV-1\",999100001,Sam\"s,INV-1,2026-10-05,10.00,1.00", row("C", "1.00")),
            existing);

    assertThat(plan.rejected()).hasSize(1);
    assertThat(plan.removals()).isEmpty();
  }

  @Test
  void aRowRejectedWithAControlCharacterAfterTheRefKeepsTheSavedRecord() {
    var existing = List.of(saved("PV-1", OCT, false, "10.00"));

    var plan =
        ImportPlan.of(
            OCT,
            file("PV-1\u0001,999100001,S,INV-1,2026-10-05,10.00,1.00", row("C", "1.00")),
            existing);

    assertThat(plan.rejected()).hasSize(1);
    assertThat(plan.removals()).isEmpty();
  }

  @Test
  void aRowRejectedAfterAnEmSpaceAndAQuotedRefKeepsTheSavedRecord() {
    var existing = List.of(saved("PV-1", OCT, false, "10.00"));

    var plan =
        ImportPlan.of(
            OCT,
            file("\u2003\"PV-1\",999100001,Sam\"s,INV-1,2026-10-05,10.00,1.00", row("C", "1.00")),
            existing);

    assertThat(plan.rejected()).hasSize(1);
    assertThat(plan.removals()).isEmpty();
  }

  @Test
  void listsRejectedRowsInLineOrder() {
    var existing = new ArrayList<ExistingPurchase>();
    existing.add(saved("A", OCT, true, "10.00"));

    var plan =
        ImportPlan.of(
            OCT,
            file(row("A", "99.00"), line("B", "1", "S", "2026-10-05", "1.00"), row("C", "1.00")),
            existing);

    assertThat(plan.rejected()).extracting(RowProblem::line).containsExactly(2, 3);
  }
}
