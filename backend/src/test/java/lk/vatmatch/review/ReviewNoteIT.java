package lk.vatmatch.review;

import static lk.vatmatch.support.CompanyLock.async;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import lk.vatmatch.support.CompanyLock;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

/** R21: a note records a decision, says whether the result changed since, and changes nothing. */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Import(StatementLog.class)
class ReviewNoteIT extends ReviewTestBase {

  @Autowired DataSource dataSource;

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  private List<Map<String, Object>> results() {
    return jdbc.queryForList("SELECT * FROM match_result ORDER BY purchase_id");
  }

  private static String body(String decision, String note) {
    return note == null
        ? "{\"decision\":\"%s\"}".formatted(decision)
        : "{\"decision\":\"%s\",\"note\":%s}"
            .formatted(
                decision, new tools.jackson.databind.json.JsonMapper().writeValueAsString(note));
  }

  @Test
  @Tag("R21")
  void savesTheNoteWithWhoAndWhenAndLeavesEveryResultAsItWas() throws Exception {
    data.october();
    var before = results();
    long purchases = count("purchase");

    JsonNode saved =
        read(
            postAsPreparer("/api/records/3/notes", body("ASKED_SUPPLIER", "Called Beta on Monday"))
                .andExpect(status().isCreated()));

    assertThat(saved.get("decision").asString()).isEqualTo("ASKED_SUPPLIER");
    assertThat(saved.get("note").asString()).isEqualTo("Called Beta on Monday");
    assertThat(saved.get("writtenBy").asString()).isEqualTo("preparer");
    assertThat(saved.get("writtenAt").asString()).isNotEmpty();
    assertThat(saved.get("resultChangedSince").asBoolean()).isFalse();
    assertThat(results()).isEqualTo(before);
    assertThat(count("purchase")).isEqualTo(purchases);
    Map<String, Object> row = jdbc.queryForMap("SELECT record_ref, on_run FROM review_note");
    assertThat(row.get("record_ref")).isEqualTo("PV-3");
    assertThat(row.get("on_run")).isEqualTo(3);
  }

  /** Only the demo has limits to count, so only there does a note take the company lock. */
  @Test
  @Tag("R21")
  void doesNotWaitForTheCompanyLockWithoutDemoMode() throws Exception {
    data.october();

    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      var note =
          async(() -> postAsPreparer("/api/records/3/notes", body("NO_ACTION", null)).andReturn());

      // Ends long before a wait for the lock would, because the lock is held until then.
      assertThat(note.get(30, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(201);
    }
  }

  @Test
  @Tag("R21")
  void takesAnyOfTheFourDecisionsAndOnlyOtherNeedsAComment() throws Exception {
    data.october();

    postAsPreparer("/api/records/3/notes", body("FIXING_OUR_BOOKS", null))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.note").value((Object) null));
    postAsPreparer("/api/records/3/notes", body("NO_ACTION", null)).andExpect(status().isCreated());
    postAsPreparer("/api/records/3/notes", body("OTHER", "Waiting for a new invoice"))
        .andExpect(status().isCreated());

    assertThat(count("review_note")).isEqualTo(3);
    assertThat(read(asPreparer("/api/records/3")).get("record").get("latestDecision").asString())
        .isEqualTo("OTHER");
  }

  @Test
  @Tag("R21")
  void writesNotesOnEveryKindOfMismatch() throws Exception {
    data.october();

    // PV-3 amount differs, PV-4 not reported, PV-5 unclear, PV-6 possible duplicate.
    for (int id : List.of(3, 4, 5, 6)) {
      postAsPreparer("/api/records/" + id + "/notes", body("NO_ACTION", null))
          .andExpect(status().isCreated());
    }
  }

  /** PV-3 is Amount differs now. An import in run 4 changed it from the result that is named. */
  private void importInRun4ChangedItFrom(String resultBefore, String reasonBefore, String diff) {
    data.run(4);
    data.documentImport(10, 4);
    String version =
        "{\"supplierTin\":\"999100002\",\"invoiceNumber\":\"B-3\",\"invoiceDate\":"
            + "\"2026-10-04\",\"net\":\"500.00\",\"vat\":\"100.00\",\"result\":\"%s\","
            + "\"reason\":\"%s\",\"difference\":%s,\"matchedNumber\":null,"
            + "\"netLeft\":null,\"vatLeft\":null}";
    String before = version.formatted(resultBefore, reasonBefore, diff);
    String after = version.formatted("AMOUNT_DIFFERS", "AMOUNTS_DIFFER", "\"VAT\"");
    data.change(10, "PV-3", 10, "RESULT_CHANGED", before, after);
    jdbc.update("UPDATE match_result SET changed_in_run = 4 WHERE purchase_id = 3");
  }

  private boolean noteOfPv3SaysChanged() throws Exception {
    return read(asPreparer("/api/records/3"))
        .get("notes")
        .get(0)
        .get("resultChangedSince")
        .asBoolean();
  }

  @Test
  @Tag("R21")
  void saysThatTheResultChangedWhenAnImportChangedItAfterTheNote() throws Exception {
    data.october();
    postAsPreparer("/api/records/3/notes", body("ASKED_SUPPLIER", null))
        .andExpect(status().isCreated());
    assertThat(noteOfPv3SaysChanged()).isFalse();

    importInRun4ChangedItFrom("UNCLEAR", "ONLY_AMOUNT_FITS", "null");

    assertThat(noteOfPv3SaysChanged()).isTrue();
  }

  private static String version(String result) {
    return "{\"supplierTin\":\"999100002\",\"invoiceNumber\":\"B-3\",\"invoiceDate\":"
        + "\"2026-10-04\",\"net\":\"500.00\",\"vat\":\"100.00\",\"result\":\""
        + result
        + "\",\"reason\":\"AMOUNTS_DIFFER\",\"difference\":\"VAT\",\"matchedNumber\":null,"
        + "\"netLeft\":null,\"vatLeft\":null}";
  }

  @Test
  @Tag("R21")
  void saysThatTheResultChangedWhenTheRecordWasRemovedAndUploadedAgainWithTheSameResult()
      throws Exception {
    data.october();
    postAsPreparer("/api/records/3/notes", body("ASKED_SUPPLIER", null))
        .andExpect(status().isCreated());
    data.run(5);
    data.documentImport(10, 4);
    data.documentImport(11, 5);
    data.change(10, "PV-3", 10, "REMOVED", version("AMOUNT_DIFFERS"), null);

    // PV-3 came back in run 5 with the result it had. No row says so, but the removal is one.
    assertThat(noteOfPv3SaysChanged()).isTrue();
  }

  @Test
  @Tag("R21")
  void saysThatTheResultChangedWhenItWentToMatchedAndBack() throws Exception {
    data.october();
    postAsPreparer("/api/records/3/notes", body("ASKED_SUPPLIER", null))
        .andExpect(status().isCreated());
    data.run(5);
    data.documentImport(10, 4);
    data.documentImport(11, 5);
    data.change(10, "PV-3", 10, "RESULT_CHANGED", version("AMOUNT_DIFFERS"), version("MATCHED"));
    data.change(11, "PV-3", 11, "RESULT_CHANGED", version("MATCHED"), version("AMOUNT_DIFFERS"));

    assertThat(noteOfPv3SaysChanged()).isTrue();
  }

  @Test
  @Tag("R21")
  void doesNotSayThatTheResultChangedWhenOnlyTheDifferenceChanged() throws Exception {
    data.october();
    postAsPreparer("/api/records/3/notes", body("ASKED_SUPPLIER", null))
        .andExpect(status().isCreated());

    // Amount differs before and after. Only the difference and the reason are not the same.
    importInRun4ChangedItFrom("AMOUNT_DIFFERS", "CREDIT_NOTE_NOT_DEDUCTED", "\"BOTH\"");

    assertThat(noteOfPv3SaysChanged()).isFalse();
  }

  @Test
  @Tag("R21")
  void doesNotSayThatTheResultChangedWhenOnlyThePossibleInvoicesChanged() throws Exception {
    data.october();
    postAsPreparer("/api/records/3/notes", body("ASKED_SUPPLIER", null))
        .andExpect(status().isCreated());

    // The result gets the new run number, and no record_change row is written.
    data.run(4);
    jdbc.update("UPDATE match_result SET changed_in_run = 4 WHERE purchase_id = 3");

    assertThat(noteOfPv3SaysChanged()).isFalse();
  }

  @Test
  @Tag("R21")
  void neverMakesARecordApprovable() throws Exception {
    data.october();
    for (int id : List.of(3, 4, 5, 6)) {
      postAsPreparer("/api/records/" + id + "/notes", body("NO_ACTION", null))
          .andExpect(status().isCreated());
    }

    JsonNode ids = read(asApprover("/api/months/2026-10/record-ids"));

    // Only PV-1 and PV-9 are matched and not yet approved.
    assertThat(ids.get("recordIds")).hasSize(2);
    assertThat(
            jdbc.queryForList(
                "SELECT purchase_id FROM match_result WHERE result = 'MATCHED' AND purchase_id IN"
                    + " (3, 4, 5, 6)"))
        .isEmpty();
  }

  @Test
  @Tag("R21")
  void refusesANoteOnAMatchedRecordAndOnAnApprovedOneWithoutWritingAnything() throws Exception {
    data.october();

    for (int id : List.of(1, 2, 8)) {
      postAsPreparer("/api/records/" + id + "/notes", body("NO_ACTION", null))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("NOT_A_MISMATCH"));
    }

    assertThat(count("review_note")).isZero();
    assertThat(count("audit_event")).isZero();
  }

  @Test
  @Tag("R21")
  void answers404ForARecordThatIsNotThere() throws Exception {
    data.october();

    postAsPreparer("/api/records/999/notes", body("NO_ACTION", null))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    postAsPreparer("/api/records/0/notes", body("NO_ACTION", null))
        .andExpect(status().isBadRequest());
  }

  @Test
  @Tag("R21")
  void refusesWhatTheContractDoesNotAllow() throws Exception {
    data.october();
    String path = "/api/records/3/notes";

    for (String bad :
        List.of(
            "{}",
            "{\"note\":\"x\"}",
            "{\"decision\":null}",
            "{\"decision\":\"\"}",
            "{\"decision\":\"asked_supplier\"}",
            "{\"decision\":\"SHRUG\"}",
            "{\"decision\":5}",
            "{\"decision\":\"OTHER\"}",
            "{\"decision\":\"OTHER\",\"note\":null}",
            "{\"decision\":\"OTHER\",\"note\":\"\"}",
            "{\"decision\":\"OTHER\",\"note\":\"   \"}",
            "{\"decision\":\"NO_ACTION\",\"note\":\"\"}",
            "{\"decision\":\"NO_ACTION\",\"note\":\"a\\u0000b\"}",
            "{\"decision\":\"NO_ACTION\",\"note\":[]}",
            body("NO_ACTION", "a".repeat(501)),
            "[]",
            "not json",
            "")) {
      postAsPreparer(path, bad)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    assertThat(count("review_note")).isZero();
    assertThat(count("audit_event")).isZero();
  }

  @Test
  @Tag("R21")
  void takesANoteOf500CharactersAsTheContractCountsThem() throws Exception {
    data.october();

    // 500 code points, each of them two UTF-16 units.
    postAsPreparer("/api/records/3/notes", body("OTHER", "\uD83D\uDE00".repeat(500)))
        .andExpect(status().isCreated());
    postAsPreparer("/api/records/3/notes", body("OTHER", "a".repeat(500)))
        .andExpect(status().isCreated());
    postAsPreparer("/api/records/3/notes", body("OTHER", "\uD83D\uDE00".repeat(501)))
        .andExpect(status().isBadRequest());
  }

  @Test
  @Tag("R21")
  void keepsAScriptAsTextAndAnswersWithTheSameText() throws Exception {
    data.october();
    String text = "<script>alert(1)</script> '; DROP TABLE review_note; --";

    JsonNode saved =
        read(
            postAsPreparer("/api/records/3/notes", body("OTHER", text))
                .andExpect(status().isCreated()));

    assertThat(saved.get("note").asString()).isEqualTo(text);
    assertThat(jdbc.queryForObject("SELECT note FROM review_note", String.class)).isEqualTo(text);
  }

  @Test
  @Tag("R21")
  void onlyAPreparerWritesNotes() throws Exception {
    data.october();

    postAsApprover("/api/records/3/notes", body("NO_ACTION", null))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("WRONG_ROLE"));
    postSignedOut("/api/records/3/notes", body("NO_ACTION", null))
        .andExpect(status().isUnauthorized());

    assertThat(count("review_note")).isZero();
  }

  @Test
  @Tag("R18")
  void savesTheHistoryEventWithTheNote() throws Exception {
    data.october();

    postAsPreparer("/api/records/3/notes", body("ASKED_SUPPLIER", "x"))
        .andExpect(status().isCreated());

    Map<String, Object> event =
        jdbc.queryForMap("SELECT actor, action, details::text AS details FROM audit_event");
    assertThat(event.get("actor")).isEqualTo("preparer");
    assertThat(event.get("action")).isEqualTo("NOTE_WRITTEN");
    JsonNode details = json.readTree((String) event.get("details"));
    assertThat(details.get("recordRef").asString()).isEqualTo("PV-3");
    assertThat(details.get("decision").asString()).isEqualTo("ASKED_SUPPLIER");
    // The comment is not copied into the history.
    assertThat(details.has("note")).isFalse();
  }

  @Test
  @Tag("R18")
  void keepsNoNoteWhenItsHistoryEventCannotBeSaved() throws Exception {
    data.october();
    jdbc.execute(
        "CREATE FUNCTION refuse_test_event() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN"
            + " RAISE EXCEPTION 'test refuses'; END $$");
    jdbc.execute(
        "CREATE TRIGGER refuse_test_event BEFORE INSERT ON audit_event"
            + " FOR EACH ROW EXECUTE FUNCTION refuse_test_event()");
    try {
      postAsPreparer("/api/records/3/notes", body("NO_ACTION", null))
          .andExpect(status().isInternalServerError());
    } finally {
      jdbc.execute("DROP TRIGGER refuse_test_event ON audit_event");
      jdbc.execute("DROP FUNCTION refuse_test_event()");
    }

    assertThat(count("review_note")).isZero();
  }
}
