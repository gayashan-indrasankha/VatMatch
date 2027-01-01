package lk.vatmatch.review;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

/**
 * An import can finish between the count and the page of a list. The total and the rows must come
 * from the same moment, so a page never has more rows than the total says.
 */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Import(StatementLog.class)
class ListSnapshotIT extends ReviewTestBase {

  @Autowired StatementLog log;

  private void agree(JsonNode page, int expected) {
    assertThat(page.get("total").asInt()).isEqualTo(expected);
    assertThat(page.get("items")).hasSize(expected);
  }

  @Test
  @Tag("R1")
  void showsOneMomentWhenAnUploadIsSavedWhileTheImportsAreRead() throws Exception {
    data.october();
    log.clear();
    log.beforeNext(
        sql -> sql.contains("ORDER BY f.id DESC LIMIT"),
        () ->
            otherConnection(
                "INSERT INTO file_import (id, kind, file_name, run_number, added, changed,"
                    + " removed, repeated, rejected, imported_by) VALUES (99, 'SUPPLIER_DOCUMENTS',"
                    + " 'late.zip', 3, 0, 0, 0, 0, 0,"
                    + " (SELECT id FROM app_user WHERE username = 'preparer'))"));

    agree(read(asPreparer("/api/imports")), 2);
  }

  @Test
  @Tag("R1")
  void showsOneMomentWhenAProblemIsSavedWhileTheProblemsAreRead() throws Exception {
    data.october();
    data.problem(1, 1, "line 1", "first");
    data.problem(2, 1, "line 2", "second");
    log.clear();
    log.beforeNext(
        sql -> sql.startsWith("SELECT place, problem"),
        () ->
            otherConnection(
                "INSERT INTO import_problem (id, import_id, place, problem)"
                    + " VALUES (99, 1, 'line 3', 'late')"));

    agree(read(asPreparer("/api/imports/1/problems")), 2);
  }

  @Test
  @Tag("R7")
  void showsOneMomentWhenAnInvoiceBecomesUnrecordedWhileTheListIsRead() throws Exception {
    data.october();
    log.clear();
    log.beforeNext(
        sql -> sql.startsWith("SELECT i.id"),
        () -> otherConnection("INSERT INTO unrecorded_invoice (invoice_id) VALUES (3)"));

    agree(read(asPreparer("/api/unrecorded-invoices")), 2);
  }

  @Test
  @Tag("R5")
  void showsOneMomentWhenACreditNoteArrivesWhileTheWaitingListIsRead() throws Exception {
    data.october();
    log.clear();
    log.beforeNext(
        sql -> sql.startsWith("SELECT c.supplier_tin"),
        () ->
            otherConnection(
                "INSERT INTO credit_note (id, supplier_tin, number, invoice_number, issue_date,"
                    + " net, vat, import_id) VALUES (99, '999100001', 'CN-99', 'NONE',"
                    + " DATE '2026-10-22', 10, 1.80, 1)"));

    agree(read(asPreparer("/api/waiting-credit-notes")), 1);
  }

  @Test
  @Tag("R22")
  void showsOneMomentWhenANoteIsWrittenWhileTheHistoryIsRead() throws Exception {
    data.october();
    data.note("PV-3", "ASKED_SUPPLIER", null, 2);
    log.clear();
    log.beforeNext(
        sql -> sql.contains("written_at"),
        () ->
            otherConnection(
                "INSERT INTO review_note (record_ref, decision, on_run, written_by)"
                    + " VALUES ('PV-3', 'NO_ACTION', 3,"
                    + " (SELECT id FROM app_user WHERE username = 'preparer'));"
                    + " "
                    + ReviewApiIT.RESULT_CHANGED_IN_RUN_4
                    + " UPDATE match_result SET changed_in_run = 4 WHERE purchase_id = 3"));

    JsonNode history = read(asPreparer("/api/record-history", "recordRef", "PV-3"));

    assertThat(history.get("notes")).hasSize(1);
    assertThat(history.get("notes").get(0).get("resultChangedSince").asBoolean()).isFalse();
  }
}
