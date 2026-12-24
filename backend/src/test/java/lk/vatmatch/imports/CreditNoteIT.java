package lk.vatmatch.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;

/** Credit notes take amounts off the invoice they name, and may arrive before it (R3, R5). */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@Tag("R5")
class CreditNoteIT extends ImportTestBase {

  /** Matches 26OCT_COL_00140 of the sample invoice, which the sample credit note reduces. */
  private static final String PV_1006 =
      HEADER
          + line(
              "PV-1006",
              "999100001",
              "Sample Paper Supplies (Pvt) Ltd",
              "26OCT_COL_00140",
              "2026-10-12",
              "40000.00",
              "7200.00");

  private static final String RESULT =
      "SELECT m.result || ':' || m.reason || ':' || coalesce(m.net_left::text, '-') || ':' || coalesce(m.vat_left::text, '-')"
          + " FROM match_result m";

  private void documentFile(Session preparer, String file) throws Exception {
    Answer answer = uploadDocuments(preparer, file, sampleBytes(file));
    assertThat(answer.status()).isEqualTo(201);
    assertThat(answer.body().path("added").asInt()).isEqualTo(1);
  }

  /** A map that keeps this order, unlike Map.of, whose order changes between JVM starts. */
  private static Map<String, String> fixedOrder() {
    var files = new java.util.LinkedHashMap<String, String>();
    files.put("a-credit-note.xml", sample("credit-note.xml"));
    files.put("z-invoice.xml", sample("invoice.xml"));
    return files;
  }

  private String finalResult() {
    return jdbc.queryForObject(RESULT, String.class);
  }

  @Test
  void countsACreditNoteThatArrivedBeforeItsInvoiceOnceTheInvoiceIsThere() throws Exception {
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", PV_1006, null);
    documentFile(preparer, "credit-note.xml");
    // Nothing to take the amounts off yet, and the record has no invoice.
    assertThat(count("supplier_invoice")).isZero();
    assertThat(finalResult()).startsWith("NOT_REPORTED:NOTHING_FOUND");

    documentFile(preparer, "invoice.xml");

    assertThat(finalResult()).isEqualTo("AMOUNT_DIFFERS:CREDIT_NOTE_NOT_DEDUCTED:35000.00:6300.00");
    assertThat(
            jdbc.queryForObject(
                "SELECT net_left || ':' || vat_left FROM invoice_balance", String.class))
        .isEqualTo("35000.00:6300.00");
  }

  @Test
  void givesTheSameResultWhenTheInvoiceCameFirstOrBothCameInOneZip() throws Exception {
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", PV_1006, null);
    documentFile(preparer, "invoice.xml");
    documentFile(preparer, "credit-note.xml");
    String invoiceFirst = finalResult();

    emptyTheTables();
    upload(preparer, "2026-10", PV_1006, null);
    Answer both = uploadDocuments(preparer, "both.zip", zip(fixedOrder()));
    assertThat(both.body().path("added").asInt()).isEqualTo(2);

    assertThat(finalResult()).isEqualTo(invoiceFirst);
    assertThat(invoiceFirst).isEqualTo("AMOUNT_DIFFERS:CREDIT_NOTE_NOT_DEDUCTED:35000.00:6300.00");
  }

  @Test
  void changesAMatchedRecordWhenACreditNoteArrivesAndKeepsTheOldVersionInTheHistory()
      throws Exception {
    Session preparer = signInAsPreparer();
    documentFile(preparer, "invoice.xml");
    upload(preparer, "2026-10", PV_1006, null);
    assertThat(finalResult()).isEqualTo("MATCHED:SAME_NUMBER:40000.00:7200.00");
    int runBefore = run();

    documentFile(preparer, "credit-note.xml");

    assertThat(run()).isEqualTo(runBefore + 1);
    assertThat(finalResult()).isEqualTo("AMOUNT_DIFFERS:CREDIT_NOTE_NOT_DEDUCTED:35000.00:6300.00");
    assertThat(jdbc.queryForObject("SELECT changed_in_run FROM match_result", Integer.class))
        .isEqualTo(runBefore + 1);
    Map<String, Object> change =
        jdbc.queryForMap(
            "SELECT kind, before::text AS before, after::text AS after FROM record_change");
    JsonNode before = json.readTree((String) change.get("before"));
    JsonNode after = json.readTree((String) change.get("after"));
    assertThat(change.get("kind")).isEqualTo("RESULT_CHANGED");
    assertThat(before.path("result").asString()).isEqualTo("MATCHED");
    assertThat(after.path("result").asString()).isEqualTo("AMOUNT_DIFFERS");
    assertThat(after.path("reason").asString()).isEqualTo("CREDIT_NOTE_NOT_DEDUCTED");
    assertThat(before.path("netLeft").asString()).isEqualTo("40000.00");
    assertThat(before.path("vatLeft").asString()).isEqualTo("7200.00");
    assertThat(after.path("netLeft").asString()).isEqualTo("35000.00");
    assertThat(after.path("vatLeft").asString()).isEqualTo("6300.00");
  }

  @Test
  void keepsACreditNoteWhoseInvoiceNeverComesAndChangesNoResult() throws Exception {
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", PV_1006, null);
    String before = finalResult();

    documentFile(preparer, "credit-note.xml");

    assertThat(finalResult()).isEqualTo(before);
    assertThat(count("credit_note")).isEqualTo(1);
    assertThat(count("record_change")).isZero();
  }
}
