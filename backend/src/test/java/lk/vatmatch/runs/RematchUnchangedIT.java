package lk.vatmatch.runs;

import static org.assertj.core.api.Assertions.assertThat;

import lk.vatmatch.imports.ImportTestBase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** An import that does not change a record keeps its result and its run number (R14, R15). */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@Tag("R14")
@Tag("R15")
class RematchUnchangedIT extends ImportTestBase {

  private static final String PV_1006 =
      line(
          "PV-1006",
          "999100001",
          "Sample Paper Supplies (Pvt) Ltd",
          "26OCT_COL_00140",
          "2026-10-12",
          "40000.00",
          "7200.00");

  private static final String UNRELATED =
      line(
          "PV-1099",
          "999100002",
          "Other Sample Supplier",
          "NO-SUCH-INVOICE",
          "2026-10-13",
          "1000.00",
          "180.00");

  @Test
  void keepsTheRunOfAMatchedRecordWhenAnImportDoesNotChangeIt() throws Exception {
    Session preparer = signInAsPreparer();
    assertThat(uploadDocuments(preparer, "invoice.xml", sampleBytes("invoice.xml")).status())
        .isEqualTo(201);
    assertThat(upload(preparer, "2026-10", HEADER + PV_1006, null).status()).isEqualTo(201);
    String changedBefore = changedInRun();
    int runBefore = run();

    assertThat(upload(preparer, "2026-10", HEADER + PV_1006 + UNRELATED, null).status())
        .isEqualTo(201);

    assertThat(run()).isEqualTo(runBefore + 1);
    assertThat(
            jdbc.queryForObject(
                "SELECT result FROM match_result m JOIN purchase p ON p.id = m.purchase_id"
                    + " WHERE p.record_ref = 'PV-1006'",
                String.class))
        .isEqualTo("MATCHED");
    assertThat(changedInRun()).isEqualTo(changedBefore);
    assertThat(count("record_change")).isZero();
  }

  private String changedInRun() {
    return jdbc.queryForObject(
        "SELECT m.changed_in_run::text FROM match_result m JOIN purchase p ON p.id = m.purchase_id"
            + " WHERE p.record_ref = 'PV-1006'",
        String.class);
  }
}
