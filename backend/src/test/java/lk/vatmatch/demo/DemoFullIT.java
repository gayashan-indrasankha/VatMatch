package lk.vatmatch.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.common.DemoAccounts;
import lk.vatmatch.support.ApiClient;
import lk.vatmatch.support.ApiClient.Answer;
import lk.vatmatch.support.ApiClient.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * T21: the demo keeps at most so many notes for a record and so many history events. At a limit the
 * request is refused with 507 DEMO_FULL before anything is carried out or judged, so nothing is
 * saved and no event is written. The limits are small here so that a few rows reach them.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"vatmatch.demo=true", "vatmatch.limit.notes=3", "vatmatch.limit.events=200"})
@Tag("T21")
class DemoFullIT extends DatabaseTestBase {

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JsonMapper json;

  private ApiClient api;
  private Session preparer;
  private Session approver;

  @BeforeEach
  void startFromTheSampleMonth() throws Exception {
    api = new ApiClient(port, json);
    preparer = api.signIn("demo-preparer", DemoAccounts.PREPARER.password());
    approver = api.signIn("demo-approver", DemoAccounts.APPROVER.password());
    assertThat(api.postJson(preparer, "/api/demo/reset", null, "").status()).isEqualTo(204);
  }

  private long events() {
    return jdbc.queryForObject("SELECT count(*) FROM audit_event", Long.class);
  }

  private long notes() {
    return jdbc.queryForObject("SELECT count(*) FROM review_note", Long.class);
  }

  private void fillTheHistory() {
    jdbc.update(
        "INSERT INTO audit_event (actor, action, details)"
            + " SELECT 'demo-preparer', 'NOTE_WRITTEN', '{}'::jsonb"
            + " FROM generate_series(1, 200 - (SELECT count(*) FROM audit_event)::int)");
    assertThat(events()).isEqualTo(200);
  }

  private long aMismatch() throws Exception {
    JsonNode records = api.get(preparer, "/api/months/2026-09/records").body();
    for (JsonNode record : records.path("items")) {
      if (!"MATCHED".equals(record.path("result").asString())) {
        return record.path("id").asLong();
      }
    }
    throw new AssertionError("The sample month has a mismatch");
  }

  private Answer note(long id) throws Exception {
    return api.postJson(
        preparer, "/api/records/" + id + "/notes", null, "{\"decision\":\"NO_ACTION\"}");
  }

  private List<Long> matchedIds() throws Exception {
    JsonNode list = api.get(approver, "/api/months/2026-09/record-ids").body();
    List<Long> ids = new ArrayList<>();
    list.path("recordIds").forEach(id -> ids.add(id.asLong()));
    return ids;
  }

  private int run() {
    return jdbc.queryForObject("SELECT current_run FROM company", Integer.class);
  }

  @Test
  void refusesTheNoteAboveTheLimitForOneRecordAndKeepsTheOthers() throws Exception {
    long id = aMismatch();
    for (int i = 0; i < 3; i++) {
      assertThat(note(id).status()).isEqualTo(201);
    }
    long eventsBefore = events();

    Answer answer = note(id);

    assertThat(answer.status()).isEqualTo(507);
    assertThat(answer.code()).isEqualTo("DEMO_FULL");
    assertThat(answer.body().path("detail").asString()).contains("at most 3 notes");
    assertThat(notes()).isEqualTo(3);
    assertThat(events()).isEqualTo(eventsBefore);
  }

  @Test
  void refusesANoteImportAndApprovalWhenTheHistoryIsFullWithoutWritingAnEvent() throws Exception {
    long id = aMismatch();
    List<Long> ids = matchedIds();
    fillTheHistory();

    Answer aNote = note(id);
    Answer anApproval = api.approve(approver, UUID.randomUUID(), run(), ids);
    Answer anImport =
        api.upload(
            preparer,
            "/api/months/2026-10/purchases",
            "p.csv",
            ("record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,"
                    + "vat_amount\nFULL-1,999100001,Sample,INV-F1,2026-10-05,100.00,18.00\n")
                .getBytes(StandardCharsets.UTF_8));
    Answer aBadFile =
        api.upload(
            preparer,
            "/api/supplier-documents",
            "x.xml",
            "not xml".getBytes(StandardCharsets.UTF_8));

    for (Answer refused : List.of(aNote, anApproval, anImport, aBadFile)) {
      assertThat(refused.status()).isEqualTo(507);
      assertThat(refused.code()).isEqualTo("DEMO_FULL");
      assertThat(refused.body().path("detail").asString())
          .contains("20,000".isEmpty() ? "" : "200");
    }
    assertThat(events()).isEqualTo(200);
    assertThat(notes()).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM approval", Long.class)).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM purchase WHERE record_ref = 'FULL-1'", Long.class))
        .isZero();
  }

  @Test
  void aKeyThatWasUsedBeforeStillGetsItsFirstAnswerAtTheLimit() throws Exception {
    List<Long> ids = matchedIds();
    UUID key = UUID.randomUUID();
    Answer first = api.approve(approver, key, run(), ids);
    assertThat(first.status()).as(first.raw().body()).isEqualTo(201);
    fillTheHistory();

    Answer again = api.approve(approver, key, run(), ids);

    assertThat(again.status()).isEqualTo(200);
    assertThat(again.body().path("id").asLong()).isEqualTo(first.body().path("id").asLong());
    assertThat(api.approve(approver, UUID.randomUUID(), run(), ids).status()).isEqualTo(507);
  }

  @Test
  void aUsedKeyWithAnotherBodyIsRefusedWithoutAnEventAtTheLimit() throws Exception {
    List<Long> ids = matchedIds();
    UUID key = UUID.randomUUID();
    assertThat(api.approve(approver, key, run(), ids).status()).isEqualTo(201);
    fillTheHistory();

    Answer other = api.approve(approver, key, run(), ids.subList(0, ids.size() - 1));

    assertThat(other.status()).isEqualTo(507);
    assertThat(other.code()).isEqualTo("DEMO_FULL");
    assertThat(events()).isEqualTo(200);
  }

  @Test
  void answers507InsteadOfARefusalThatWouldOnlyWriteAnEventAtTheLimit() throws Exception {
    List<Long> ids = matchedIds();
    fillTheHistory();

    Answer outdated = api.approve(approver, UUID.randomUUID(), 1, ids);
    Answer wrongRole = api.approve(preparer, UUID.randomUUID(), run(), ids);
    Answer invalid = api.approve(approver, UUID.randomUUID(), 0, ids);

    for (Answer refused : List.of(outdated, wrongRole, invalid)) {
      assertThat(refused.status()).isEqualTo(507);
      assertThat(refused.code()).isEqualTo("DEMO_FULL");
    }
    assertThat(events()).isEqualTo(200);
  }

  @Test
  void belowTheLimitEveryRefusalForAnotherReasonKeepsItsEvent() throws Exception {
    List<Long> ids = matchedIds();
    long before = events();

    Answer outdated = api.approve(approver, UUID.randomUUID(), 1, ids);
    Answer wrongRole = api.approve(preparer, UUID.randomUUID(), run(), ids);
    Answer badFile =
        api.upload(
            preparer,
            "/api/supplier-documents",
            "x.xml",
            "not xml".getBytes(StandardCharsets.UTF_8));

    assertThat(outdated.status()).isEqualTo(409);
    assertThat(wrongRole.status()).isEqualTo(403);
    assertThat(badFile.status()).isEqualTo(201);
    assertThat(events() - before).isEqualTo(2 + 1);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM audit_event WHERE action = 'APPROVAL_REFUSED'", Long.class))
        .isEqualTo(2);
  }

  @Test
  void theResetStillWorksWhenTheHistoryIsFull() throws Exception {
    fillTheHistory();

    assertThat(api.postJson(preparer, "/api/demo/reset", null, "").status()).isEqualTo(204);

    assertThat(events()).isLessThan(200);
    assertThat(note(aMismatch()).status()).isEqualTo(201);
  }
}
