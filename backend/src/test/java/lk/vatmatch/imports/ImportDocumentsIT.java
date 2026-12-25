package lk.vatmatch.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * The upload of supplier invoices and credit notes, from the file to the saved results (R3 to R5).
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
class ImportDocumentsIT extends ImportTestBase {

  @Autowired DataSource dataSource;

  private static final String RESULTS =
      "SELECT p.record_ref || ':' || m.result || ':' || m.reason || ':' || coalesce(m.differs, '-')"
          + " FROM purchase p JOIN match_result m ON m.purchase_id = p.id ORDER BY p.record_ref";

  /** The twelve results of "Worked examples" in docs/design.md. */
  private static final List<String> TWELVE =
      List.of(
          "PV-1001:MATCHED:SAME_NUMBER:-",
          "PV-1002:MATCHED:SAME_NUMBER:-",
          "PV-1003:MATCHED:SHORT_NUMBER:-",
          "PV-1004:MATCHED:MISTYPED_NUMBER:-",
          "PV-1005:POSSIBLE_DUPLICATE:INVOICE_ALREADY_USED:-",
          "PV-1006:AMOUNT_DIFFERS:CREDIT_NOTE_NOT_DEDUCTED:BOTH",
          "PV-1007:AMOUNT_DIFFERS:AMOUNTS_DIFFER:BOTH",
          "PV-1008:UNCLEAR:NUMBER_AND_AMOUNT_DISAGREE:-",
          "PV-1009:UNCLEAR:SEVERAL_INVOICES_FIT:-",
          "PV-1010:UNCLEAR:ONLY_AMOUNT_FITS:-",
          "PV-1011:UNCLEAR:OTHER_SUPPLIER_FITS:-",
          "PV-1012:NOT_REPORTED:NOTHING_FOUND:-");

  private Answer purchases(Session preparer) throws Exception {
    return upload(preparer, "2026-10", "purchases.csv", sampleBytes("purchases.csv"), null);
  }

  private Answer documents(Session preparer) throws Exception {
    return uploadDocuments(
        preparer, "supplier-documents.zip", sampleBytes("supplier-documents.zip"));
  }

  @Test
  @Tag("R3")
  @Tag("R5")
  void givesTheTwelveResultsOfTheDesignWhenThePurchasesCameFirst() throws Exception {
    Session preparer = signInAsPreparer();
    purchases(preparer);

    Answer answer = documents(preparer);

    assertThat(answer.status()).isEqualTo(201);
    assertThat(answer.body().path("kind").asString()).isEqualTo("SUPPLIER_DOCUMENTS");
    assertThat(answer.body().path("month").isNull()).isTrue();
    assertThat(answer.body().path("added").asInt()).isEqualTo(14);
    assertThat(answer.body().path("rejected").asInt()).isZero();
    assertThat(answer.body().path("run").asInt()).isEqualTo(2);
    assertThat(jdbc.queryForList(RESULTS, String.class)).isEqualTo(TWELVE);
    assertThat(
            jdbc.queryForList(
                "SELECT i.number FROM unrecorded_invoice u JOIN supplier_invoice i ON i.id = u.invoice_id",
                String.class))
        .containsExactly("26OCT_COL_00190");
  }

  @Test
  @Tag("R3")
  @Tag("R5")
  void givesTheSameTwelveResultsWhenTheDocumentsCameFirst() throws Exception {
    Session preparer = signInAsPreparer();
    documents(preparer);

    Answer answer = purchases(preparer);

    assertThat(answer.status()).isEqualTo(201);
    assertThat(jdbc.queryForList(RESULTS, String.class)).isEqualTo(TWELVE);
    assertThat(
            jdbc.queryForList(
                "SELECT i.number FROM unrecorded_invoice u JOIN supplier_invoice i ON i.id = u.invoice_id",
                String.class))
        .containsExactly("26OCT_COL_00190");
  }

  @Test
  @Tag("R18")
  void writesOneEventWithAllFiveCountsAndTheNumberOfCreditNotes() throws Exception {
    Session preparer = signInAsPreparer();
    purchases(preparer);

    documents(preparer);

    Map<String, Object> event =
        jdbc.queryForMap(
            "SELECT actor, details::text AS details FROM audit_event"
                + " WHERE action = 'DOCUMENTS_IMPORTED'");
    var details = json.readTree((String) event.get("details"));
    assertThat(event.get("actor")).isEqualTo("preparer");
    assertThat(details.path("added").asInt()).isEqualTo(14);
    assertThat(details.path("creditNotes").asInt()).isEqualTo(1);
    assertThat(details.path("results").toString())
        .contains("{\"result\":\"MATCHED\",\"records\":4}")
        .contains("{\"result\":\"AMOUNT_DIFFERS\",\"records\":2}")
        .contains("{\"result\":\"POSSIBLE_DUPLICATE\",\"records\":1}")
        .contains("{\"result\":\"NOT_REPORTED\",\"records\":1}")
        .contains("{\"result\":\"UNCLEAR\",\"records\":4}");
    assertThat(count("audit_event")).isEqualTo(2);
  }

  @Test
  @Tag("R4")
  void countsARepeatedDocumentAndIgnoresItWithoutStartingARun() throws Exception {
    Session preparer = signInAsPreparer();
    documents(preparer);
    long invoices = count("supplier_invoice");
    int runBefore = run();

    Answer again = documents(preparer);

    assertThat(again.status()).isEqualTo(201);
    assertThat(again.body().path("repeated").asInt()).isEqualTo(14);
    assertThat(again.body().path("added").asInt()).isZero();
    assertThat(again.body().path("rejected").asInt()).isZero();
    assertThat(again.body().path("run").asInt()).isEqualTo(runBefore);
    assertThat(run()).isEqualTo(runBefore);
    assertThat(count("supplier_invoice")).isEqualTo(invoices);
    assertThat(count("credit_note")).isEqualTo(1);
  }

  @Test
  @Tag("R4")
  void countsTwoIdenticalFilesOfOneUploadAsOneAddedAndOneRepeated() throws Exception {
    Session preparer = signInAsPreparer();
    Map<String, String> files = new LinkedHashMap<>();
    files.put("a/invoice.xml", sample("invoice.xml"));
    files.put("b/same-invoice.xml", sample("invoice.xml"));

    Answer answer = uploadDocuments(preparer, "two.zip", zip(files));

    assertThat(answer.body().path("added").asInt()).isEqualTo(1);
    assertThat(answer.body().path("repeated").asInt()).isEqualTo(1);
    assertThat(answer.body().path("rejected").asInt()).isZero();
    assertThat(count("supplier_invoice")).isEqualTo(1);
  }

  @Test
  @Tag("R4")
  void rejectsBothFilesWhenTwoFilesOfOneUploadContradictInEitherOrder() throws Exception {
    Session preparer = signInAsPreparer();
    String other = sample("invoice.xml").replace("2026-10-12", "2026-10-13");
    Map<String, String> one = new LinkedHashMap<>();
    one.put("first.xml", sample("invoice.xml"));
    one.put("second.xml", other);
    Map<String, String> reversed = new LinkedHashMap<>();
    reversed.put("second.xml", other);
    reversed.put("first.xml", sample("invoice.xml"));

    Answer a = uploadDocuments(preparer, "one.zip", zip(one));
    Answer b = uploadDocuments(preparer, "two.zip", zip(reversed));

    for (Answer answer : List.of(a, b)) {
      assertThat(answer.status()).isEqualTo(201);
      assertThat(answer.body().path("added").asInt()).isZero();
      assertThat(answer.body().path("rejected").asInt()).isEqualTo(2);
    }
    assertThat(count("supplier_invoice")).isZero();
    assertThat(jdbc.queryForList("SELECT place FROM import_problem ORDER BY place", String.class))
        .containsExactly("first.xml", "first.xml", "second.xml", "second.xml");
  }

  @Test
  @Tag("R4")
  void rejectsADocumentThatContradictsASavedOneAndKeepsTheSavedOne() throws Exception {
    Session preparer = signInAsPreparer();
    uploadDocuments(preparer, "invoice.xml", sampleBytes("invoice.xml"));
    int runBefore = run();

    Answer answer =
        uploadDocuments(
            preparer,
            "invoice-again.xml",
            sample("invoice.xml").replace("2026-10-12", "2026-10-13").getBytes());

    assertThat(answer.status()).isEqualTo(201);
    assertThat(answer.body().path("rejected").asInt()).isEqualTo(1);
    assertThat(answer.body().path("added").asInt()).isZero();
    assertThat(run()).isEqualTo(runBefore);
    assertThat(jdbc.queryForObject("SELECT issue_date::text FROM supplier_invoice", String.class))
        .isEqualTo("2026-10-12");
    assertThat(jdbc.queryForObject("SELECT problem FROM import_problem", String.class))
        .contains("received before");
  }

  @Test
  @Tag("R4")
  void savesTheGoodFilesAndTheReasonForTheBadOne() throws Exception {
    Session preparer = signInAsPreparer();
    Map<String, String> files = new LinkedHashMap<>();
    files.put("good.xml", sample("invoice.xml"));
    files.put("wrong-buyer.xml", sample("invoice.xml").replace("999000001", "999000009"));
    files.put("notes.txt", "this is not xml");

    Answer answer = uploadDocuments(preparer, "mixed.zip", zip(files));

    assertThat(answer.status()).isEqualTo(201);
    assertThat(answer.body().path("added").asInt()).isEqualTo(1);
    assertThat(answer.body().path("rejected").asInt()).isEqualTo(2);
    assertThat(jdbc.queryForList("SELECT place FROM import_problem ORDER BY place", String.class))
        .containsExactly("notes.txt", "wrong-buyer.xml");
  }

  @Test
  @Tag("R4")
  @Tag("R18")
  void refusesAnUploadThatIsNotUnderstoodAndSavesOnlyTheRefusal() throws Exception {
    Session preparer = signInAsPreparer();
    byte[] broken = zip(Map.of("a.xml", sample("invoice.xml")));
    byte[] cut = java.util.Arrays.copyOf(broken, broken.length - 5);

    Answer answer = uploadDocuments(preparer, "cut.zip", cut);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("FILE_REFUSED");
    assertThat(count("file_import")).isZero();
    assertThat(count("supplier_invoice")).isZero();
    assertThat(
            jdbc.queryForList(
                "SELECT action || ':' || (details->>'code') FROM audit_event", String.class))
        .containsExactly("IMPORT_REFUSED:FILE_REFUSED");
  }

  @Test
  @Tag("R18")
  void savesNothingButTheRefusalWhenALaterStepFails() throws Exception {
    Session preparer = signInAsPreparer();
    upload(preparer, "2026-10", "purchases.csv", sampleBytes("purchases.csv"), null);
    long imports = count("file_import");
    // The failure comes from the database, at the first result that the new invoices change.
    jdbc.execute(
        "CREATE FUNCTION fail_on_result() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN"
            + " RAISE EXCEPTION 'simulated failure'; END $$");
    jdbc.execute(
        "CREATE TRIGGER fail_on_result BEFORE INSERT ON match_result"
            + " FOR EACH ROW EXECUTE FUNCTION fail_on_result()");
    try {
      Answer answer = documents(preparer);

      assertThat(answer.status()).isEqualTo(500);
    } finally {
      jdbc.execute("DROP TRIGGER fail_on_result ON match_result");
      jdbc.execute("DROP FUNCTION fail_on_result()");
    }

    assertThat(count("file_import")).isEqualTo(imports);
    assertThat(count("supplier_invoice")).isZero();
    assertThat(count("credit_note")).isZero();
    assertThat(run()).isEqualTo(1);
    assertThat(
            jdbc.queryForList(
                "SELECT action || ':' || coalesce(details->>'code', '') FROM audit_event"
                    + " ORDER BY id",
                String.class))
        .containsExactly("PURCHASES_IMPORTED:", "IMPORT_REFUSED:UNEXPECTED_ERROR");
  }

  @Test
  @Tag("R6")
  void writesNetLeftAndVatLeftAsTheViewWorksThemOut() throws Exception {
    Session preparer = signInAsPreparer();
    purchases(preparer);

    documents(preparer);

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT m.net_left, m.vat_left, b.net_left AS view_net, b.vat_left AS view_vat"
                + " FROM match_result m JOIN purchase p ON p.id = m.purchase_id"
                + " JOIN invoice_balance b ON b.invoice_id = m.invoice_id"
                + " WHERE p.record_ref = 'PV-1006'");
    assertThat((java.math.BigDecimal) row.get("net_left")).isEqualByComparingTo("35000.00");
    assertThat(row.get("net_left")).isEqualTo(row.get("view_net"));
    assertThat(row.get("vat_left")).isEqualTo(row.get("view_vat"));
  }

  @Test
  @Tag("R22")
  void writesOneChangeRowForARecordWhoseResultChangedBecauseOfTheDocuments() throws Exception {
    Session preparer = signInAsPreparer();
    purchases(preparer);

    documents(preparer);

    // Eleven of twelve records had an invoice that arrived. Only PV-1012 stays NOT_REPORTED, and
    // a first result needs no row. So every changed record has its row, and PV-1012 has none.
    assertThat(
            jdbc.queryForList(
                "SELECT record_ref || ':' || kind FROM record_change ORDER BY 1", String.class))
        .contains("PV-1001:RESULT_CHANGED", "PV-1006:RESULT_CHANGED")
        .doesNotContain("PV-1012:RESULT_CHANGED");
  }

  @Test
  @Tag("R3")
  @Tag("R18")
  void takesTheCompanyLockBeforeReadingWhatIsSaved() throws Exception {
    Session preparer = signInAsPreparer();
    // Another upload holds the lock and has saved the same invoice, but has not committed yet. If
    // this upload read the saved invoices before taking the lock, it would call the invoice new and
    // meet the rule that a number is saved once.
    try (Connection holder = dataSource.getConnection()) {
      holder.setAutoCommit(false);
      var statement = holder.createStatement();
      statement.execute("SELECT 1 FROM company WHERE id = 1 FOR UPDATE");
      statement.execute(
          "INSERT INTO supplier (tin, name) VALUES ('999100001', 'Sample Paper Supplies (Pvt) Ltd')");
      statement.execute(
          "INSERT INTO file_import (id, kind, file_name, run_number, added, changed, removed,"
              + " repeated, rejected, imported_by) VALUES (nextval('file_import_seq'),"
              + " 'SUPPLIER_DOCUMENTS', 'other.xml', 0, 1, 0, 0, 0, 0,"
              + " (SELECT id FROM app_user WHERE username = 'preparer'))");
      statement.execute(
          "INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)"
              + " VALUES (nextval('supplier_invoice_seq'), '999100001', '26OCT_COL_00140',"
              + " '2026-10-12', 40000.00, 7200.00, (SELECT max(id) FROM file_import))");
      CompletableFuture<Answer> later =
          CompletableFuture.supplyAsync(() -> {
            try {
              return uploadDocuments(preparer, "invoice.xml", sampleBytes("invoice.xml"));
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          });
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
      int waiting = 0;
      while (waiting < 1 && System.nanoTime() < deadline) {
        waiting =
            jdbc.queryForObject(
                "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                    + " AND query LIKE '%FROM company%FOR UPDATE'",
                Integer.class);
        Thread.onSpinWait();
      }
      if (waiting < 1) {
        throw new AssertionError("The upload never waited for the company lock");
      }
      holder.commit();

      Answer answer = later.get(30, TimeUnit.SECONDS);

      assertThat(answer.status()).isEqualTo(201);
      assertThat(answer.body().path("repeated").asInt()).isEqualTo(1);
      assertThat(answer.body().path("added").asInt()).isZero();
      assertThat(count("supplier_invoice")).isEqualTo(1);
    }
  }

  @Test
  @Tag("R4")
  void rejectsEveryIdenticalFileThatContradictsASavedDocument() throws Exception {
    Session preparer = signInAsPreparer();
    uploadDocuments(preparer, "invoice.xml", sampleBytes("invoice.xml"));
    String other = sample("invoice.xml").replace("2026-10-12", "2026-10-13");
    Map<String, String> files = new LinkedHashMap<>();
    files.put("a.xml", other);
    files.put("b.xml", other);

    Answer answer = uploadDocuments(preparer, "two.zip", zip(files));

    assertThat(answer.body().path("repeated").asInt()).isZero();
    assertThat(answer.body().path("added").asInt()).isZero();
    assertThat(answer.body().path("rejected").asInt()).isEqualTo(2);
    assertThat(
            jdbc.queryForList(
                "SELECT place FROM import_problem p JOIN file_import f ON f.id = p.import_id"
                    + " WHERE f.file_name = 'two.zip' ORDER BY place",
                String.class))
        .containsExactly("a.xml", "b.xml");
  }

  private static String changeNet(String xml) {
    return xml.replace("40000.00", "41000.00").replace("47200.00", "48200.00");
  }

  private static String changeVat(String xml) {
    return xml.replace("7200.00", "7300.00").replace("47200.00", "47300.00");
  }

  private static String changeReferencedInvoice(String xml) {
    return xml.replace(
        "26OCT_COL_00140</cbc:ID></cac:InvoiceDocumentReference>",
        "26OCT_COL_00150</cbc:ID></cac:InvoiceDocumentReference>");
  }

  private void rejectsAChangedFieldAgainstASavedDocumentAndInsideOneUpload(
      String file, java.util.function.UnaryOperator<String> change) throws Exception {
    Session preparer = signInAsPreparer();
    String changed = change.apply(sample(file));
    assertThat(changed).isNotEqualTo(sample(file));
    uploadDocuments(preparer, file, sampleBytes(file));

    Answer saved = uploadDocuments(preparer, "changed.xml", changed.getBytes());

    assertThat(saved.body().path("rejected").asInt()).isEqualTo(1);
    assertThat(saved.body().path("added").asInt()).isZero();
    assertThat(saved.body().path("repeated").asInt()).isZero();

    emptyTheTables();
    Map<String, String> both = new LinkedHashMap<>();
    both.put("original.xml", sample(file));
    both.put("changed.xml", changed);
    Answer inside = uploadDocuments(preparer, "both.zip", zip(both));

    assertThat(inside.body().path("rejected").asInt()).isEqualTo(2);
    assertThat(inside.body().path("added").asInt()).isZero();
    assertThat(count("supplier_invoice") + count("credit_note")).isZero();
  }

  @Test
  @Tag("R4")
  void rejectsAnInvoiceWhoseNetChanged() throws Exception {
    rejectsAChangedFieldAgainstASavedDocumentAndInsideOneUpload(
        "invoice.xml", ImportDocumentsIT::changeNet);
  }

  @Test
  @Tag("R4")
  void rejectsAnInvoiceWhoseVatChanged() throws Exception {
    rejectsAChangedFieldAgainstASavedDocumentAndInsideOneUpload(
        "invoice.xml", ImportDocumentsIT::changeVat);
  }

  @Test
  @Tag("R4")
  void rejectsAnInvoiceWhoseDateChanged() throws Exception {
    rejectsAChangedFieldAgainstASavedDocumentAndInsideOneUpload(
        "invoice.xml", xml -> xml.replace("2026-10-12", "2026-10-13"));
  }

  @Test
  @Tag("R4")
  void rejectsACreditNoteWhoseNetVatDateOrReferencedInvoiceChanged() throws Exception {
    rejectsAChangedFieldAgainstASavedDocumentAndInsideOneUpload(
        "credit-note.xml", xml -> xml.replace("5000.00", "5100.00").replace("5900.00", "6000.00"));
    emptyTheTables();
    rejectsAChangedFieldAgainstASavedDocumentAndInsideOneUpload(
        "credit-note.xml", xml -> xml.replace("900.00", "910.00").replace("5900.00", "5910.00"));
    emptyTheTables();
    rejectsAChangedFieldAgainstASavedDocumentAndInsideOneUpload(
        "credit-note.xml", xml -> xml.replace("2026-10-15", "2026-10-16"));
    emptyTheTables();
    rejectsAChangedFieldAgainstASavedDocumentAndInsideOneUpload(
        "credit-note.xml", ImportDocumentsIT::changeReferencedInvoice);
  }

  @Test
  @Tag("R3")
  void keepsTheLatestSupplierName() throws Exception {
    Session preparer = signInAsPreparer();
    uploadDocuments(preparer, "invoice.xml", sampleBytes("invoice.xml"));

    uploadDocuments(
        preparer,
        "credit-note.xml",
        sample("credit-note.xml")
            .replace("Sample Paper Supplies (Pvt) Ltd", "Sample Paper Supplies Renamed")
            .getBytes());

    assertThat(jdbc.queryForObject("SELECT name FROM supplier", String.class))
        .isEqualTo("Sample Paper Supplies Renamed");
  }
}
