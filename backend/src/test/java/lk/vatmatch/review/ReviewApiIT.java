package lk.vatmatch.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

/** R5, R7, R11 and R22: one record with its history, past uploads, and the two lists. */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Import(StatementLog.class)
class ReviewApiIT extends ReviewTestBase {

  @Autowired StatementLog log;

  /** An import of run 4 that changed PV-3 from Unclear to Amount differs. */
  static final String RESULT_CHANGED_IN_RUN_4 =
      """
      INSERT INTO file_import (id, kind, file_name, run_number, added, changed, removed, repeated,
        rejected, imported_by) VALUES (10, 'SUPPLIER_DOCUMENTS', 'd.zip', 4, 0, 0, 0, 0, 0,
        (SELECT id FROM app_user WHERE username = 'preparer'));
      INSERT INTO record_change (id, record_ref, import_id, kind, before, after)
        VALUES (10, 'PV-3', 10, 'RESULT_CHANGED', '{"result":"UNCLEAR"}',
        '{"result":"AMOUNT_DIFFERS"}');
      """;

  private static final String VERSION =
      "{\"supplierTin\":\"999100002\",\"invoiceNumber\":\"B-3\",\"invoiceDate\":\"2026-10-04\","
          + "\"net\":\"500.00\",\"vat\":\"%s\",\"result\":\"AMOUNT_DIFFERS\","
          + "\"reason\":\"AMOUNTS_DIFFER\",\"difference\":\"VAT\",\"matchedNumber\":\"B-3\","
          + "\"netLeft\":\"500.00\",\"vatLeft\":\"90.00\"}";

  private List<String> field(JsonNode page, String name) {
    List<String> values = new ArrayList<>();
    page.get("items").forEach(item -> values.add(item.get(name).asString()));
    return values;
  }

  // ---- One record ----

  @Test
  @Tag("R11")
  void showsBothSidesOfAMatchedRecordWithItsVatToClaim() throws Exception {
    data.october();

    JsonNode detail = read(asPreparer("/api/records/1"));

    assertThat(detail.get("run").asInt()).isEqualTo(3);
    JsonNode record = detail.get("record");
    assertThat(record.get("recordRef").asString()).isEqualTo("PV-1");
    // The company typed 180.00, the supplier's VAT after credit notes is 179.50.
    assertThat(record.get("vat").asString()).isEqualTo("180.00");
    assertThat(record.get("vatToClaim").asString()).isEqualTo("179.50");
    assertThat(record.get("message").asString()).isEqualTo("The number and amounts are the same.");
    JsonNode invoice = detail.get("invoice");
    assertThat(invoice.get("number").asString()).isEqualTo("INV-1");
    assertThat(invoice.get("supplierName").asString()).isEqualTo("Alpha Traders");
    assertThat(invoice.get("vat").asString()).isEqualTo("179.50");
    assertThat(invoice.get("creditNotes")).isEmpty();
    assertThat(detail.get("couldBe")).isEmpty();
    assertThat(detail.get("couldBeCount").asInt()).isZero();
    assertThat(detail.get("usedBy").isNull()).isTrue();
    assertThat(detail.get("approval").isNull()).isTrue();
  }

  @Test
  @Tag("R5")
  void showsTheCreditNotesOfTheInvoiceAndWhatIsLeftAfterThem() throws Exception {
    data.october();

    JsonNode invoice = read(asPreparer("/api/records/2")).get("invoice");

    assertThat(invoice.get("net").asString()).isEqualTo("2000.00");
    assertThat(invoice.get("netLeft").asString()).isEqualTo("1800.00");
    assertThat(invoice.get("vatLeft").asString()).isEqualTo("324.00");
    assertThat(invoice.get("creditNotes")).hasSize(1);
    assertThat(invoice.get("creditNotes").get(0).get("number").asString()).isEqualTo("CN-1");
    assertThat(invoice.get("creditNotes").get(0).get("vat").asString()).isEqualTo("36.00");
  }

  @Test
  @Tag("R16")
  void showsWhoApprovedItAndWhetherTheInvoiceChangedAfterwards() throws Exception {
    data.october();

    JsonNode changed = read(asPreparer("/api/records/2")).get("approval");
    JsonNode unchanged = read(asPreparer("/api/records/8")).get("approval");

    assertThat(changed.get("approvedBy").asString()).isEqualTo("approver");
    assertThat(changed.get("net").asString()).isEqualTo("2000.00");
    assertThat(changed.get("vat").asString()).isEqualTo("360.00");
    assertThat(changed.get("changedLater").asBoolean()).isTrue();
    assertThat(unchanged.get("changedLater").asBoolean()).isFalse();
  }

  @Test
  @Tag("R11")
  void writesTheReasonInWordsAndNamesTheRecordThatUsesAnInvoice() throws Exception {
    data.october();

    JsonNode amounts = read(asPreparer("/api/records/3"));
    JsonNode duplicate = read(asPreparer("/api/records/6"));

    assertThat(amounts.get("record").get("message").asString())
        .isEqualTo(
            "The number fits, but the supplier says Rs 90.00 VAT and you say Rs 100.00 VAT.");
    assertThat(amounts.get("record").get("difference").asString()).isEqualTo("VAT");
    assertThat(duplicate.get("usedBy").asString()).isEqualTo("PV-1");
    assertThat(duplicate.get("record").get("message").asString())
        .isEqualTo("PV-1 already uses this invoice.");
    assertThat(duplicate.get("record").get("vatToClaim").isNull()).isTrue();
  }

  @Test
  @Tag("R8")
  @Tag("T21")
  void showsAtMost20InvoicesAnUnclearRecordCouldBeAndHowManyThereAre() throws Exception {
    data.october();
    jdbc.update("DELETE FROM match_result WHERE purchase_id = 5");
    data.unclear(5, 25, 3);
    jdbc.update(
        "INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)"
            + " SELECT 2000 + g, ?, 'U-' || lpad(g::text, 2, '0'), DATE '2026-10-06', 800, 144, 2"
            + " FROM generate_series(1, 25) g",
        ReviewData.SUPPLIER_B);
    // Added in reverse, so the order of the answer is the order of the numbers.
    jdbc.update(
        "INSERT INTO match_candidate (purchase_id, invoice_id)"
            + " SELECT 5, 2000 + g FROM generate_series(25, 1, -1) g");

    JsonNode detail = read(asPreparer("/api/records/5"));

    assertThat(detail.get("couldBeCount").asInt()).isEqualTo(25);
    assertThat(detail.get("couldBe")).hasSize(20);
    assertThat(detail.get("couldBe").get(0).get("number").asString()).isEqualTo("U-01");
    assertThat(detail.get("couldBe").get(19).get("number").asString()).isEqualTo("U-20");
    assertThat(detail.get("invoice").isNull()).isTrue();
    assertThat(detail.get("record").get("reason").asString()).isEqualTo("SEVERAL_INVOICES_FIT");
  }

  @Test
  @Tag("R21")
  void listsNotesNewestFirstAndSaysWhetherTheResultChangedAfterEach() throws Exception {
    data.october();
    // PV-3 got its result in run 2.
    data.note("PV-3", "ASKED_SUPPLIER", null, 1);
    data.note("PV-3", "OTHER", "Supplier will send a new invoice", 2);
    // The import of run 2 changed the result of PV-3 from Unclear to Amount differs.
    data.change(
        5,
        "PV-3",
        2,
        "RESULT_CHANGED",
        VERSION.replace("AMOUNT_DIFFERS", "UNCLEAR").formatted("100.00"),
        VERSION.formatted("100.00"));

    JsonNode notes = read(asPreparer("/api/records/3")).get("notes");

    assertThat(notes).hasSize(2);
    assertThat(notes.get(0).get("decision").asString()).isEqualTo("OTHER");
    assertThat(notes.get(0).get("note").asString()).isEqualTo("Supplier will send a new invoice");
    assertThat(notes.get(0).get("writtenBy").asString()).isEqualTo("preparer");
    assertThat(notes.get(0).get("resultChangedSince").asBoolean()).isFalse();
    assertThat(notes.get(1).get("note").isNull()).isTrue();
    assertThat(notes.get(1).get("resultChangedSince").asBoolean()).isTrue();
    assertThat(read(asPreparer("/api/records/3")).get("record").get("latestDecision").asString())
        .isEqualTo("OTHER");
  }

  @Test
  @Tag("R22")
  void listsTheEarlierVersionsWithTheUploadThatChangedThem() throws Exception {
    data.october();
    data.change(
        1, "PV-3", 1, "VALUES_CHANGED", VERSION.formatted("90.00"), VERSION.formatted("100.00"));

    JsonNode changes = read(asPreparer("/api/records/3")).get("changes");

    assertThat(changes).hasSize(1);
    JsonNode change = changes.get(0);
    assertThat(change.get("kind").asString()).isEqualTo("VALUES_CHANGED");
    assertThat(change.get("run").asInt()).isEqualTo(1);
    assertThat(change.get("fileName").asString()).isEqualTo("purchases.csv");
    assertThat(change.get("by").asString()).isEqualTo("preparer");
    assertThat(change.get("at").asString()).isNotEmpty();
    assertThat(change.get("before").get("vat").asString()).isEqualTo("90.00");
    assertThat(change.get("before").get("difference").isNull()).isFalse();
    assertThat(change.get("after").get("vat").asString()).isEqualTo("100.00");
    assertThat(change.get("after").get("result").asString()).isEqualTo("AMOUNT_DIFFERS");
  }

  @Test
  void answers404ForARecordThatIsNotThereAndTellsLoggedOutVisitorsApart() throws Exception {
    data.october();

    asPreparer("/api/records/999")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    asPreparer("/api/records/abc").andExpect(status().isBadRequest());
    for (String path : List.of("/api/records/0", "/api/records/-1", "/api/imports/0/problems")) {
      asPreparer(path)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }
    for (String path :
        List.of(
            "/api/records/1",
            "/api/record-history?recordRef=PV-1",
            "/api/unrecorded-invoices",
            "/api/waiting-credit-notes",
            "/api/imports",
            "/api/imports/1/problems")) {
      mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }
  }

  // ---- History by reference ----

  @Test
  @Tag("R22")
  void findsTheEarlierVersionsByReferenceAfterTheRecordWasRemoved() throws Exception {
    data.october();
    data.change(
        1, "PV-OLD", 1, "VALUES_CHANGED", VERSION.formatted("90.00"), VERSION.formatted("100.00"));
    data.change(2, "PV-OLD", 2, "REMOVED", VERSION.formatted("100.00"), null);
    data.note("PV-OLD", "NO_ACTION", null, 1);

    JsonNode history = read(asPreparer("/api/record-history", "recordRef", "PV-OLD"));

    assertThat(history.get("recordRef").asString()).isEqualTo("PV-OLD");
    assertThat(history.get("recordId").isNull()).isTrue();
    assertThat(history.get("changes")).hasSize(2);
    assertThat(history.get("changes").get(0).get("kind").asString()).isEqualTo("REMOVED");
    assertThat(history.get("changes").get(0).get("after").isNull()).isTrue();
    assertThat(history.get("changes").get(1).get("kind").asString()).isEqualTo("VALUES_CHANGED");
    assertThat(history.get("notes")).hasSize(1);
    // The record is gone, so a note can only be older than the last change.
    assertThat(history.get("notes").get(0).get("resultChangedSince").asBoolean()).isTrue();
  }

  @Test
  @Tag("R22")
  void givesTheRecordIdWhenTheRecordStillExistsAndTheReferenceIsExact() throws Exception {
    data.october();
    data.change(
        1, "PV-3", 1, "RESULT_CHANGED", VERSION.formatted("100.00"), VERSION.formatted("100.00"));

    JsonNode history = read(asPreparer("/api/record-history", "recordRef", "PV-3"));

    assertThat(history.get("recordId").asLong()).isEqualTo(3);
    assertThat(history.get("changes")).hasSize(1);
    // Only the whole reference, exactly as in the file.
    asPreparer("/api/record-history", "recordRef", "pv-3").andExpect(status().isNotFound());
    asPreparer("/api/record-history", "recordRef", "PV-").andExpect(status().isNotFound());
  }

  @Test
  @Tag("R22")
  void knowsARecordWithoutAnyHistoryAndNotAnUnknownReference() throws Exception {
    data.october();

    JsonNode known = read(asPreparer("/api/record-history", "recordRef", "PV-1"));

    assertThat(known.get("recordId").asLong()).isEqualTo(1);
    assertThat(known.get("changes")).isEmpty();
    assertThat(known.get("notes")).isEmpty();
    asPreparer("/api/record-history", "recordRef", "NEVER").andExpect(status().isNotFound());
  }

  @Test
  @Tag("T10")
  void refusesAReferenceThatIsMissingEmptyTooLongOrHasANulCharacter() throws Exception {
    data.october();

    asPreparer("/api/record-history").andExpect(status().isBadRequest());
    for (String bad : List.of("", "a".repeat(41), "PV-1\u0000")) {
      asPreparer("/api/record-history", "recordRef", bad)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }
    asPreparer("/api/record-history", "recordRef", "x' OR '1'='1").andExpect(status().isNotFound());
  }

  // ---- Not in your records, and waiting credit notes ----

  @Test
  @Tag("R7")
  void listsEveryUnrecordedInvoiceWithItsCreditNotesAndWhatIsLeft() throws Exception {
    data.october();

    JsonNode page = read(asPreparer("/api/unrecorded-invoices"));

    assertThat(page.get("total").asInt()).isEqualTo(2);
    assertThat(field(page, "number")).containsExactlyInAnyOrder("B-4", "B-5");
    for (JsonNode invoice : page.get("items")) {
      if (invoice.get("number").asString().equals("B-5")) {
        // CN-3 takes Rs 3.60 off.
        assertThat(invoice.get("vat").asString()).isEqualTo("18.00");
        assertThat(invoice.get("vatLeft").asString()).isEqualTo("14.40");
        assertThat(invoice.get("netLeft").asString()).isEqualTo("80.00");
        assertThat(invoice.get("creditNotes")).hasSize(1);
        assertThat(invoice.get("supplierName").asString()).isEqualTo("beta Supplies");
      } else {
        assertThat(invoice.get("creditNotes")).isEmpty();
      }
    }
  }

  @Test
  @Tag("R7")
  void pagesTheUnrecordedInvoicesWithoutLosingOrRepeatingOne() throws Exception {
    data.october();
    jdbc.update(
        "INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)"
            + " SELECT 3000 + g, ?, 'X-' || lpad(g::text, 3, '0'), DATE '2026-10-06', 10, 1.8, 2"
            + " FROM generate_series(1, 120) g",
        ReviewData.SUPPLIER_A);
    jdbc.update(
        "INSERT INTO unrecorded_invoice (invoice_id) SELECT 3000 + g FROM generate_series(1, 120) g");

    List<String> all = new ArrayList<>();
    for (int page = 0; page < 3; page++) {
      JsonNode answer = read(asPreparer("/api/unrecorded-invoices?size=50&page=" + page));
      assertThat(answer.get("total").asInt()).isEqualTo(122);
      assertThat(answer.get("page").asInt()).isEqualTo(page);
      all.addAll(field(answer, "number"));
    }

    assertThat(all).hasSize(122).doesNotHaveDuplicates();
    assertThat(read(asPreparer("/api/unrecorded-invoices?size=50&page=3")).get("items")).isEmpty();
  }

  @Test
  @Tag("R7")
  void filtersTheUnrecordedInvoicesBySupplierAndSearchesTheNumberWithoutWildcards()
      throws Exception {
    data.october();

    assertThat(field(read(asPreparer("/api/unrecorded-invoices?supplier=999100002")), "number"))
        .containsExactlyInAnyOrder("B-4", "B-5");
    assertThat(read(asPreparer("/api/unrecorded-invoices?supplier=999100001")).get("total").asInt())
        .isZero();
    assertThat(field(read(asPreparer("/api/unrecorded-invoices", "search", "b-4")), "number"))
        .containsExactly("B-4");
    assertThat(read(asPreparer("/api/unrecorded-invoices", "search", "%")).get("total").asInt())
        .isZero();
    assertThat(
            read(asPreparer("/api/unrecorded-invoices", "search", "' OR 1=1 --"))
                .get("total")
                .asInt())
        .isZero();
  }

  @Test
  @Tag("R7")
  void needsNoMoreStatementsForAPageOf50ThanForAPageOf1() throws Exception {
    data.october();
    jdbc.update(
        "INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)"
            + " SELECT 3000 + g, ?, 'X-' || g, DATE '2026-10-06', 10, 1.8, 2"
            + " FROM generate_series(1, 60) g",
        ReviewData.SUPPLIER_A);
    jdbc.update(
        "INSERT INTO unrecorded_invoice (invoice_id) SELECT 3000 + g FROM generate_series(1, 60) g");

    log.clear();
    read(asPreparer("/api/unrecorded-invoices?size=1"));
    int forOne = log.statements().size();
    log.clear();
    JsonNode fifty = read(asPreparer("/api/unrecorded-invoices?size=50"));
    int forFifty = log.statements().size();

    assertThat(fifty.get("items")).hasSize(50);
    assertThat(forFifty).isEqualTo(forOne);
  }

  @Test
  @Tag("R5")
  void listsOnlyTheCreditNotesWhoseInvoiceHasNotArrived() throws Exception {
    data.october();

    JsonNode page = read(asPreparer("/api/waiting-credit-notes"));

    // CN-1 and CN-3 reduce invoices that exist.
    assertThat(page.get("total").asInt()).isEqualTo(1);
    JsonNode note = page.get("items").get(0);
    assertThat(note.get("number").asString()).isEqualTo("CN-2");
    assertThat(note.get("invoiceNumber").asString()).isEqualTo("B-404");
    assertThat(note.get("supplierName").asString()).isEqualTo("beta Supplies");
    assertThat(note.get("vat").asString()).isEqualTo("1.80");
    assertThat(note.get("issueDate").asString()).isEqualTo("2026-10-20");
  }

  @Test
  @Tag("R5")
  void pagesTheWaitingCreditNotesAndStartsListingOneWhenItsInvoiceIsGone() throws Exception {
    data.october();
    jdbc.update(
        "INSERT INTO credit_note (id, supplier_tin, number, invoice_number, issue_date, net, vat,"
            + " import_id) SELECT 4000 + g, ?, 'W-' || lpad(g::text, 3, '0'), 'NONE-' || g,"
            + " DATE '2026-10-21', 10, 1.8, 2 FROM generate_series(1, 75) g",
        ReviewData.SUPPLIER_A);

    List<String> all = new ArrayList<>();
    for (int page = 0; page < 2; page++) {
      JsonNode answer = read(asPreparer("/api/waiting-credit-notes?size=40&page=" + page));
      assertThat(answer.get("total").asInt()).isEqualTo(76);
      all.addAll(field(answer, "number"));
    }

    assertThat(all).hasSize(76).doesNotHaveDuplicates().contains("CN-2", "W-075");
  }

  // ---- Imports ----

  @Test
  void listsPastUploadsNewestFirstWithTheirCounts() throws Exception {
    data.october();

    JsonNode page = read(asPreparer("/api/imports"));

    assertThat(page.get("total").asInt()).isEqualTo(2);
    assertThat(page.get("size").asInt()).isEqualTo(50);
    JsonNode newest = page.get("items").get(0);
    assertThat(newest.get("id").asInt()).isEqualTo(2);
    assertThat(newest.get("kind").asString()).isEqualTo("SUPPLIER_DOCUMENTS");
    assertThat(newest.get("month").isNull()).isTrue();
    assertThat(newest.get("fileName").asString()).isEqualTo("documents.zip");
    assertThat(newest.get("added").asInt()).isEqualTo(4);
    assertThat(newest.get("importedBy").asString()).isEqualTo("preparer");
    assertThat(newest.get("importedAt").asString()).isNotEmpty();
    JsonNode older = page.get("items").get(1);
    assertThat(older.get("kind").asString()).isEqualTo("PURCHASES");
    assertThat(older.get("month").asString()).isEqualTo("2026-10");
    assertThat(older.get("run").asInt()).isEqualTo(1);
    assertThat(older.get("rejected").asInt()).isEqualTo(1);
    assertThat(read(asPreparer("/api/imports?size=1&page=1")).get("items").get(0).get("id").asInt())
        .isEqualTo(1);
  }

  @Test
  @Tag("R1")
  void listsWhatOneUploadRejectedInTheOrderItWasFoundAndPagesIt() throws Exception {
    data.october();
    data.problem(1, 1, "line 14", "supplier_tin must be 9 digits");
    data.problem(2, 1, "line 20", "net must be above zero");
    data.problem(3, 2, "october/INV-0031.xml", "not a supplier file");

    JsonNode page = read(asPreparer("/api/imports/1/problems"));

    assertThat(page.get("total").asInt()).isEqualTo(2);
    assertThat(field(page, "place")).containsExactly("line 14", "line 20");
    assertThat(page.get("items").get(0).get("problem").asString())
        .isEqualTo("supplier_tin must be 9 digits");
    assertThat(field(read(asPreparer("/api/imports/1/problems?size=1&page=1")), "place"))
        .containsExactly("line 20");
    assertThat(field(read(asPreparer("/api/imports/2/problems")), "place"))
        .containsExactly("october/INV-0031.xml");
  }

  @Test
  @Tag("R1")
  void answers404ForAnUploadThatIsNotThere() throws Exception {
    data.october();

    asPreparer("/api/imports/99/problems")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    asPreparer("/api/imports/x/problems").andExpect(status().isBadRequest());
  }

  // ---- Values that the contract does not allow ----

  @Test
  @Tag("T10")
  void refusesEmptyNonNumericAndNulValuesOnEveryListAndTheEmptyApprovedFilter() throws Exception {
    data.october();
    for (String path :
        List.of(
            "/api/imports",
            "/api/imports/1/problems",
            "/api/unrecorded-invoices",
            "/api/waiting-credit-notes",
            "/api/months/2026-10/records")) {
      for (String query :
          List.of("?page=", "?size=", "?page=x", "?page=-1", "?size=0", "?size=201")) {
        asPreparer(path + query)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
      }
    }
    for (String path : List.of("/api/unrecorded-invoices")) {
      asPreparer(path, "supplier", "").andExpect(status().isBadRequest());
      asPreparer(path, "supplier", "12345678").andExpect(status().isBadRequest());
      asPreparer(path, "search", "a\u0000").andExpect(status().isBadRequest());
      asPreparer(path, "search", "a".repeat(41)).andExpect(status().isBadRequest());
    }
    asPreparer("/api/months/2026-10/records?approved=").andExpect(status().isBadRequest());
    asPreparer("/api/months/2026-10/records?approved=maybe").andExpect(status().isBadRequest());
    assertThat(records("?approved=true").get("total").asInt()).isEqualTo(2);
    assertThat(records("?approved=false").get("total").asInt()).isEqualTo(6);
  }

  // ---- One moment ----

  @Test
  void showsOneMomentWhenAnImportFinishesWhileOneRecordIsRead() throws Exception {
    data.october();
    data.note("PV-3", "ASKED_SUPPLIER", null, 2);
    log.clear();
    // The note is read after the record. Between the two, an import changes the result of PV-3.
    log.beforeNext(
        sql -> sql.contains("written_at"),
        () ->
            otherConnection(
                "UPDATE company SET current_run = 4;"
                    + " "
                    + RESULT_CHANGED_IN_RUN_4
                    + " UPDATE match_result SET changed_in_run = 4 WHERE purchase_id = 3"));

    JsonNode detail = read(asPreparer("/api/records/3"));

    assertThat(detail.get("run").asInt()).isEqualTo(3);
    assertThat(detail.get("record").get("changedInRun").asInt()).isEqualTo(2);
    assertThat(detail.get("notes").get(0).get("resultChangedSince").asBoolean()).isFalse();
  }

  @Test
  @Tag("R8")
  void ordersThePossibleInvoicesByNumberThenSupplierTinAndNotById() throws Exception {
    data.october();
    jdbc.update("DELETE FROM match_result WHERE purchase_id = 5");
    data.unclear(5, 2, 3);
    // The invoice with the higher TIN has the lower id.
    data.invoice(501, ReviewData.SUPPLIER_B, "SAME-1", "800.00", "144.00", 2);
    data.invoice(502, ReviewData.SUPPLIER_A, "SAME-1", "800.00", "144.00", 2);
    data.candidate(5, 501);
    data.candidate(5, 502);

    JsonNode couldBe = read(asPreparer("/api/records/5")).get("couldBe");

    assertThat(field2(couldBe, "supplierTin"))
        .containsExactly(ReviewData.SUPPLIER_A, ReviewData.SUPPLIER_B);
  }

  private List<String> field2(JsonNode array, String name) {
    List<String> values = new ArrayList<>();
    array.forEach(item -> values.add(item.get(name).asString()));
    return values;
  }

  // ---- The supplier list ----

  /** A record whose only fault is that the company forgot a credit note of supplier A. */
  private void forgottenCreditNote() {
    data.purchase(20, "PV-20", "2026-10", ReviewData.SUPPLIER_A, "INV-2", "2000.00", "360.00");
    data.result(
        20, "AMOUNT_DIFFERS", "CREDIT_NOTE_NOT_DEDUCTED", "BOTH", 2, "1800.00", "324.00", 3);
  }

  @Test
  @Tag("R12")
  void listsWhatEachSupplierHasToCheckInTheSuppliersOwnWords() throws Exception {
    data.october();
    forgottenCreditNote();

    JsonNode list = read(asPreparer("/api/months/2026-10/supplier-list"));

    // Only supplier B has something to check. Supplier A's only record is the forgotten credit
    // note.
    assertThat(list).hasSize(1);
    assertThat(list.get(0).get("supplierTin").asString()).isEqualTo("999100002");
    assertThat(list.get(0).get("supplierName").asString()).isEqualTo("beta Supplies");
    JsonNode records = list.get(0).get("records");
    assertThat(records).hasSize(2);
    JsonNode differs = records.get(0);
    assertThat(differs.get("recordRef").asString()).isEqualTo("PV-3");
    assertThat(differs.get("result").asString()).isEqualTo("AMOUNT_DIFFERS");
    assertThat(differs.get("invoiceNumber").asString()).isEqualTo("B-3");
    assertThat(differs.get("net").asString()).isEqualTo("500.00");
    assertThat(differs.get("vat").asString()).isEqualTo("100.00");
    assertThat(differs.get("supplierNet").asString()).isEqualTo("500.00");
    assertThat(differs.get("supplierVat").asString()).isEqualTo("90.00");
    assertThat(differs.get("message").asString())
        .isEqualTo(
            "You reported Rs 500.00 net and Rs 90.00 VAT, with credit notes taken off."
                + " We recorded Rs 500.00 and Rs 100.00. Please check this invoice.");
    JsonNode missing = records.get(1);
    assertThat(missing.get("recordRef").asString()).isEqualTo("PV-4");
    assertThat(missing.get("result").asString()).isEqualTo("NOT_REPORTED");
    assertThat(missing.get("supplierInvoiceNumber").isNull()).isTrue();
    assertThat(missing.get("supplierNet").isNull()).isTrue();
    assertThat(missing.get("supplierVat").isNull()).isTrue();
    assertThat(missing.get("message").asString())
        .isEqualTo(
            "We recorded this invoice, but we found nothing like it in what you reported."
                + " Please check whether you reported it.");
  }

  @Test
  @Tag("R12")
  void showsTheInvoiceNumberAsTheSupplierWroteItAndNotAsTheCompanyTypedIt() throws Exception {
    data.october();
    // The company typed b-3, and the supplier's invoice is B-3.
    jdbc.update("UPDATE purchase SET invoice_number = 'b-3' WHERE id = 3");

    JsonNode first =
        read(asPreparer("/api/months/2026-10/supplier-list")).get(0).get("records").get(0);

    assertThat(first.get("invoiceNumber").asString()).isEqualTo("b-3");
    assertThat(first.get("supplierInvoiceNumber").asString()).isEqualTo("B-3");
  }

  @Test
  @Tag("R12")
  void usesTheSuppliersVatAfterCreditNotesAndNotTheCompanysAmounts() throws Exception {
    data.october();
    // A credit note of Rs 100.00 and Rs 18.00 on B-3 leaves 400.00 and 72.00.
    data.creditNote(10, ReviewData.SUPPLIER_B, "CN-10", "B-3", "100.00", "18.00");
    jdbc.update(
        "UPDATE match_result SET net_left = 400.00, vat_left = 72.00 WHERE purchase_id = 3");

    JsonNode first =
        read(asPreparer("/api/months/2026-10/supplier-list")).get(0).get("records").get(0);

    assertThat(first.get("supplierNet").asString()).isEqualTo("400.00");
    assertThat(first.get("supplierVat").asString()).isEqualTo("72.00");
    assertThat(first.get("message").asString())
        .startsWith("You reported Rs 400.00 net and Rs 72.00 VAT");
  }

  @Test
  @Tag("R12")
  void canBeLimitedToOneSupplierAndToOneMonth() throws Exception {
    data.october();
    forgottenCreditNote();
    // Supplier A has a not reported record of its own.
    data.purchase(21, "PV-21", "2026-10", ReviewData.SUPPLIER_A, "INV-21", "10.00", "1.80");
    data.notReported(21, 3);

    assertThat(read(asPreparer("/api/months/2026-10/supplier-list"))).hasSize(2);
    JsonNode a =
        read(asPreparer("/api/months/2026-10/supplier-list", "supplier", ReviewData.SUPPLIER_A));
    assertThat(a).hasSize(1);
    assertThat(a.get(0).get("supplierTin").asString()).isEqualTo(ReviewData.SUPPLIER_A);
    assertThat(a.get(0).get("records")).hasSize(1);
    assertThat(a.get(0).get("records").get(0).get("recordRef").asString()).isEqualTo("PV-21");
    // PV-7 of supplier A is in November.
    assertThat(read(asPreparer("/api/months/2026-11/supplier-list"))).hasSize(1);
    assertThat(read(asPreparer("/api/months/2026-09/supplier-list"))).isEmpty();
    assertThat(read(asPreparer("/api/months/2026-10/supplier-list", "supplier", "999999999")))
        .isEmpty();
  }

  @Test
  @Tag("R12")
  void leavesOutApprovedRecordsAndEveryResultThatIsNotAMismatchOfTheSupplier() throws Exception {
    data.october();

    // PV-5 is unclear and PV-6 is a possible duplicate, so only PV-3 and PV-4 are listed.
    JsonNode records = read(asPreparer("/api/months/2026-10/supplier-list")).get(0).get("records");

    assertThat(records).hasSize(2);
  }

  @Test
  @Tag("R12")
  void downloadsTheSameListAsCsvForOneSupplierOrForAll() throws Exception {
    data.october();
    forgottenCreditNote();
    data.purchase(21, "PV-21", "2026-10", ReviewData.SUPPLIER_A, "INV-21", "10.00", "1.80");
    data.notReported(21, 3);

    var all =
        asPreparer("/api/months/2026-10/supplier-list.csv")
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();
    var one =
        asPreparer("/api/months/2026-10/supplier-list.csv", "supplier", ReviewData.SUPPLIER_A)
            .andReturn()
            .getResponse();

    assertThat(all.getContentType()).isEqualTo("text/csv;charset=UTF-8");
    assertThat(all.getHeader("Content-Disposition"))
        .isEqualTo("attachment; filename=\"supplier-list-2026-10.csv\"");
    assertThat(one.getHeader("Content-Disposition"))
        .isEqualTo("attachment; filename=\"supplier-list-2026-10-999100001.csv\"");
    String[] lines = all.getContentAsString(java.nio.charset.StandardCharsets.UTF_8).split("\r\n");
    assertThat(lines).hasSize(4);
    assertThat(lines[1]).startsWith("\"999100001\",\"Alpha Traders\",\"PV-21\"");
    assertThat(one.getContentAsString(java.nio.charset.StandardCharsets.UTF_8).split("\r\n"))
        .hasSize(2);
  }

  @Test
  @Tag("T9")
  void sendsFormulasInNamesAndNumbersAsHarmlessText() throws Exception {
    data.october();
    jdbc.update(
        "UPDATE supplier SET name = '=HYPERLINK(\"http://example.invalid\")' WHERE tin = ?",
        ReviewData.SUPPLIER_B);
    jdbc.update("UPDATE purchase SET record_ref = '@PV-3', invoice_number = '-1+1' WHERE id = 3");
    // Invoices cannot be changed, so the supplier's number comes with a new record.
    data.invoice(30, ReviewData.SUPPLIER_B, "+B-30", "10.00", "1.80", 2);
    data.purchase(22, "PV-22", "2026-10", ReviewData.SUPPLIER_B, "B-30", "10.00", "2.00");
    data.result(22, "AMOUNT_DIFFERS", "AMOUNTS_DIFFER", "VAT", 30, "10.00", "1.80", 3);

    String file =
        asPreparer("/api/months/2026-10/supplier-list.csv")
            .andReturn()
            .getResponse()
            .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

    assertThat(file)
        .contains("\"'=HYPERLINK(\"\"http://example.invalid\"\")\"")
        .contains("\"'@PV-3\"")
        .contains("\"'-1+1\"")
        .contains("\"'+B-30\"");
    for (String line : file.split("\r\n")) {
      for (String cell : line.substring(1, line.length() - 1).split("\",\"")) {
        assertThat(cell).doesNotStartWith("=").doesNotStartWith("@").doesNotStartWith("+");
      }
    }
  }

  @Test
  @Tag("T10")
  void refusesAMonthOrSupplierThatIsNotOneOnBothFormats() throws Exception {
    data.october();
    for (String path :
        List.of("/api/months/2026-10/supplier-list", "/api/months/2026-10/supplier-list.csv")) {
      asPreparer(path, "supplier", "")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
      asPreparer(path, "supplier", "12345678").andExpect(status().isBadRequest());
      asPreparer(path, "supplier", "99910000a").andExpect(status().isBadRequest());
      asPreparer(path, "supplier", "9991000010").andExpect(status().isBadRequest());
      asPreparer(path, "supplier", "99910000\u0000").andExpect(status().isBadRequest());
    }
    asPreparer("/api/months/2026-13/supplier-list").andExpect(status().isBadRequest());
    asPreparer("/api/months/2026-13/supplier-list.csv").andExpect(status().isBadRequest());
    asPreparer("/api/months/abc/supplier-list").andExpect(status().isBadRequest());
  }

  @Test
  @Tag("R12")
  void bothRolesAndNoOneElseCanReadTheSupplierList() throws Exception {
    data.october();

    asApprover("/api/months/2026-10/supplier-list").andExpect(status().isOk());
    asApprover("/api/months/2026-10/supplier-list.csv").andExpect(status().isOk());
    mvc.perform(get("/api/months/2026-10/supplier-list")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/months/2026-10/supplier-list.csv")).andExpect(status().isUnauthorized());
  }
}
