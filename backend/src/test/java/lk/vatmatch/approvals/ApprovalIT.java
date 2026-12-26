package lk.vatmatch.approvals;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import javax.sql.DataSource;
import lk.vatmatch.DatabaseTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Approving records in bulk (R13, R14, R15), through a real server and a real database. Nothing
 * rolls back at the end of a test, so every constraint is checked at a real commit.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@ExtendWith(OutputCaptureExtension.class)
class ApprovalIT extends DatabaseTestBase {

  private static final String TIN = "999100001";

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JsonMapper json;
  @Autowired DataSource dataSource;

  private final HttpClient client = HttpClient.newHttpClient();
  private Session approver;

  record Session(String cookies, String token) {}

  record Answer(int status, HttpResponse<String> raw, JsonNode body) {}

  @BeforeEach
  void freshData() throws Exception {
    jdbc.execute(
        "TRUNCATE audit_event, approval_item, approval, review_note, record_change,"
            + " unrecorded_invoice, match_candidate, match_result, purchase, credit_note,"
            + " supplier_invoice, import_problem, file_import, supplier CASCADE");
    jdbc.update("UPDATE company SET current_run = 5");
    approver = signIn("approver", APPROVER_PASSWORD);
  }

  // ---- the tests ----

  @Test
  @Tag("R13")
  void approvesFiveThousandRecordsAndSavesTheVatThatTheListShowed() throws Exception {
    seed(5000);
    JsonNode list = get("/api/months/2027-01/record-ids").body();
    assertThat(list.path("recordIds").size()).isEqualTo(5000);

    Answer answer = approve(UUID.randomUUID(), list.path("run").asInt(), ids(list));

    assertThat(answer.status()).isEqualTo(201);
    assertThat(answer.body().path("records").asInt()).isEqualTo(5000);
    assertThat(answer.body().path("vat").asString()).isEqualTo(list.path("vatToClaim").asString());
    assertThat(answer.body().path("approvedBy").asString()).isEqualTo("approver");
    BigDecimal saved = jdbc.queryForObject("SELECT sum(vat) FROM approval_item", BigDecimal.class);
    assertThat(saved.toPlainString()).isEqualTo(list.path("vatToClaim").asString());
    // The company's own VAT is not what is claimed: each record's own VAT is Rs 0.50 higher.
    BigDecimal companyVat = jdbc.queryForObject("SELECT sum(vat) FROM purchase", BigDecimal.class);
    assertThat(saved).isNotEqualByComparingTo(companyVat);
    assertThat(count("approval_item")).isEqualTo(5000);
  }

  @Test
  @Tag("R13")
  @Tag("R18")
  void writesOneHistoryEventForAnApproval() throws Exception {
    seed(3);

    Answer answer = approve(UUID.randomUUID(), 5, List.of(1001L, 1002L, 1003L));

    assertThat(answer.status()).isEqualTo(201);
    var events = jdbc.queryForList("SELECT actor, action, details::text AS d FROM audit_event");
    assertThat(events).hasSize(1);
    assertThat(events.get(0).get("action")).isEqualTo("APPROVED");
    assertThat(events.get(0).get("actor")).isEqualTo("approver");
    JsonNode details = json.readTree((String) events.get(0).get("d"));
    assertThat(details.path("approvalId").asLong()).isEqualTo(answer.body().path("id").asLong());
    assertThat(details.path("records").asInt()).isEqualTo(3);
    assertThat(details.path("viewedRun").asInt()).isEqualTo(5);
    assertThat(details.path("vat").asString()).isEqualTo(answer.body().path("vat").asString());
  }

  @Test
  @Tag("R14")
  @Tag("R18")
  void refusesTheWholeRequestWhenOneRecordChanged() throws Exception {
    seed(3);
    // PV 1002 was changed by run 6, after the approver looked at run 5.
    jdbc.update("UPDATE company SET current_run = 6");
    jdbc.update("UPDATE match_result SET changed_in_run = 6 WHERE purchase_id = 1002");

    Answer answer = approve(UUID.randomUUID(), 5, List.of(1001L, 1002L, 1003L));

    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.body().path("code").asString()).isEqualTo("RECORDS_CHANGED");
    assertThat(answer.body().path("currentRun").asInt()).isEqualTo(6);
    assertThat(answer.body().path("records").toString())
        .isEqualTo("[{\"id\":1002,\"recordRef\":\"JR-2\",\"problem\":\"CHANGED\"}]");
    assertThat(count("approval")).isZero();
    assertThat(count("approval_item")).isZero();
    var events = jdbc.queryForList("SELECT action, details::text AS d FROM audit_event");
    assertThat(events).hasSize(1);
    assertThat(events.get(0).get("action")).isEqualTo("APPROVAL_REFUSED");
    JsonNode details = json.readTree((String) events.get(0).get("d"));
    assertThat(details.path("code").asString()).isEqualTo("RECORDS_CHANGED");
    assertThat(details.path("records").asInt()).isEqualTo(3);
    assertThat(details.path("refused").size()).isEqualTo(1);
  }

  @Test
  @Tag("R18")
  void keepsOnlyTheFirstTwentyRefusedRecordsInTheHistory() throws Exception {
    seed(25);
    jdbc.update("UPDATE company SET current_run = 6");
    jdbc.update("UPDATE match_result SET changed_in_run = 6");
    List<Long> ids = LongStream.rangeClosed(1001, 1025).boxed().toList();

    Answer answer = approve(UUID.randomUUID(), 5, ids);

    assertThat(answer.status()).isEqualTo(409);
    // The answer to the approver still names every record, the history keeps only the first 20.
    assertThat(answer.body().path("records").size()).isEqualTo(25);
    String details =
        jdbc.queryForObject(
            "SELECT details::text FROM audit_event WHERE action = 'APPROVAL_REFUSED'",
            String.class);
    JsonNode event = json.readTree(details);
    assertThat(event.path("records").asInt()).isEqualTo(25);
    assertThat(event.path("refused").size()).isEqualTo(20);
  }

  @Test
  @Tag("T19")
  void logsOnlyClassNamesWhenTheHistoryEventOfARefusalCannotBeSaved(CapturedOutput output)
      throws Exception {
    seed(2);
    jdbc.update("UPDATE company SET current_run = 6");
    jdbc.update("UPDATE match_result SET changed_in_run = 6 WHERE purchase_id = 1002");
    jdbc.execute(
        "CREATE FUNCTION refuse_every_event() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN"
            + " RAISE EXCEPTION 'ROW-VALUE-MARKER %', NEW.actor; END $$");
    jdbc.execute(
        "CREATE TRIGGER refuse_every_event BEFORE INSERT ON audit_event"
            + " FOR EACH ROW EXECUTE FUNCTION refuse_every_event()");
    try {
      Answer answer = approve(UUID.randomUUID(), 5, List.of(1001L, 1002L));

      // The answer is still the refusal. Only the event is lost.
      assertThat(answer.status()).isEqualTo(409);
    } finally {
      jdbc.execute("DROP TRIGGER refuse_every_event ON audit_event");
      jdbc.execute("DROP FUNCTION refuse_every_event()");
    }
    assertThat(output.getAll())
        .contains("The history event of a refused approval could not be saved")
        .doesNotContain("ROW-VALUE-MARKER");
  }

  @Test
  @Tag("R14")
  void namesEveryKindOfRecordThatCannotBeApproved() throws Exception {
    seed(4);
    jdbc.update("DELETE FROM match_result WHERE purchase_id = 1004");
    jdbc.update(
        "UPDATE match_result SET result = 'NOT_REPORTED', reason = 'NOTHING_FOUND',"
            + " invoice_id = NULL, net_left = NULL, vat_left = NULL WHERE purchase_id = 1003");
    // 1001 is approved by a colleague, 1002 stays matched, 1003 is no longer matched, 1005 is gone.
    approveDirectly(1001);

    Answer answer = approve(UUID.randomUUID(), 5, List.of(1001L, 1002L, 1003L, 1004L, 1005L));

    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.body().path("records").toString())
        .contains("{\"id\":1001,\"recordRef\":\"JR-1\",\"problem\":\"ALREADY_APPROVED\"}")
        .contains("{\"id\":1003,\"recordRef\":\"JR-3\",\"problem\":\"NOT_MATCHED\"}")
        .contains("{\"id\":1004,\"recordRef\":\"JR-4\",\"problem\":\"NOT_MATCHED\"}")
        .contains("{\"id\":1005,\"recordRef\":null,\"problem\":\"REMOVED\"}")
        .doesNotContain("1002");
    assertThat(count("approval")).isEqualTo(1);
  }

  @Test
  @Tag("R15")
  void givesTheFirstAnswerWhenTheSameKeyComesAgain() throws Exception {
    seed(2);
    UUID key = UUID.randomUUID();
    Answer first = approve(key, 5, List.of(1001L, 1002L));
    // A change that happened after the first approval must not turn the retry into a refusal.
    jdbc.update("UPDATE company SET current_run = 6");
    jdbc.update("UPDATE match_result SET changed_in_run = 6");

    Answer again = approve(key, 5, List.of(1002L, 1001L));

    assertThat(first.status()).isEqualTo(201);
    assertThat(again.status()).isEqualTo(200);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(count("approval")).isEqualTo(1);
    assertThat(count("approval_item")).isEqualTo(2);
    assertThat(jdbc.queryForList("SELECT action FROM audit_event", String.class))
        .containsExactly("APPROVED");
  }

  @Test
  @Tag("R15")
  @Tag("R18")
  void refusesADifferentRequestThatUsesTheSameKey() throws Exception {
    seed(3);
    UUID key = UUID.randomUUID();
    approve(key, 5, List.of(1001L, 1002L));

    Answer other = approve(key, 5, List.of(1003L));

    assertThat(other.status()).isEqualTo(422);
    assertThat(other.body().path("code").asString()).isEqualTo("KEY_REUSED");
    assertThat(count("approval_item")).isEqualTo(2);
    assertThat(jdbc.queryForList("SELECT action FROM audit_event ORDER BY id", String.class))
        .containsExactly("APPROVED", "APPROVAL_REFUSED");
  }

  @Test
  @Tag("R13")
  void answers400ForARequestThatIsNotValid() throws Exception {
    seed(2);
    UUID key = UUID.randomUUID();

    assertThat(approve(key, 5, List.of()).status()).isEqualTo(400);
    assertThat(approve(key, 5, List.of(1001L, 1001L)).status()).isEqualTo(400);
    assertThat(approve(key, 0, List.of(1001L)).status()).isEqualTo(400);
    // Run 9 does not exist yet.
    assertThat(approve(key, 9, List.of(1001L)).status()).isEqualTo(400);
    assertThat(
            post("/api/approvals", "not-a-uuid", "{\"viewedRun\":5,\"recordIds\":[1001]}").status())
        .isEqualTo(400);
    assertThat(count("approval")).isZero();
  }

  @Test
  @Tag("R13")
  void doesNotLetAPreparerApprove() throws Exception {
    seed(1);
    Session preparer = signIn("preparer", PREPARER_PASSWORD);

    Answer answer =
        post(
            preparer,
            "/api/approvals",
            UUID.randomUUID().toString(),
            "{\"viewedRun\":5,\"recordIds\":[1001]}");

    assertThat(answer.status()).isEqualTo(403);
    assertThat(count("approval")).isZero();
  }

  @Test
  @Tag("R13")
  @Tag("R14")
  void takesTheCompanyLockBeforeReadingWhatIsSaved() throws Exception {
    seed(2);
    // A colleague's approval of record 1001 holds the lock and has not committed. Our request must
    // wait for it and then see 1001 as approved. Read before the lock, it would see an unapproved
    // record and run into the unique constraint of approval_item instead of answering 409.
    try (Connection holder = dataSource.getConnection()) {
      holder.setAutoCommit(false);
      var statement = holder.createStatement();
      statement.execute("SELECT 1 FROM company WHERE id = 1 FOR UPDATE");
      statement.execute(
          "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by)"
              + " VALUES (nextval('approval_seq'), gen_random_uuid(), 'h', 5,"
              + " (SELECT id FROM app_user WHERE username = 'approver'))");
      statement.execute(
          "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
              + " SELECT m.purchase_id, m.invoice_id, (SELECT max(id) FROM approval), m.net_left,"
              + " m.vat_left FROM match_result m WHERE m.purchase_id = 1001");
      CompletableFuture<Answer> later =
          CompletableFuture.supplyAsync(() -> {
            try {
              return approve(UUID.randomUUID(), 5, List.of(1001L, 1002L));
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          });
      waitUntilSomeoneWaitsForTheCompanyLock();
      holder.commit();

      Answer answer = later.get(30, TimeUnit.SECONDS);

      assertThat(answer.status()).isEqualTo(409);
      assertThat(answer.body().path("records").toString())
          .isEqualTo("[{\"id\":1001,\"recordRef\":\"JR-1\",\"problem\":\"ALREADY_APPROVED\"}]");
    }
    assertThat(count("approval_item")).isEqualTo(1);
    assertThat(count("approval")).isEqualTo(1);
  }

  @Test
  @Tag("R14")
  void seesAChangeThatWasCommittedWhileItWaitedForTheLock() throws Exception {
    seed(2);
    // An import holds the lock, changes record 1002 in run 6 and commits. The approver's list was
    // from run 5, so the approval must be refused and the answer must name 1002.
    try (Connection holder = dataSource.getConnection()) {
      holder.setAutoCommit(false);
      var statement = holder.createStatement();
      statement.execute("SELECT 1 FROM company WHERE id = 1 FOR UPDATE");
      statement.execute("UPDATE match_result SET changed_in_run = 6 WHERE purchase_id = 1002");
      statement.execute("UPDATE company SET current_run = 6");
      CompletableFuture<Answer> later =
          CompletableFuture.supplyAsync(() -> {
            try {
              return approve(UUID.randomUUID(), 5, List.of(1001L, 1002L));
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          });
      waitUntilSomeoneWaitsForTheCompanyLock();
      holder.commit();

      Answer answer = later.get(30, TimeUnit.SECONDS);

      assertThat(answer.status()).isEqualTo(409);
      assertThat(answer.body().path("currentRun").asInt()).isEqualTo(6);
      assertThat(answer.body().path("records").toString())
          .isEqualTo("[{\"id\":1002,\"recordRef\":\"JR-2\",\"problem\":\"CHANGED\"}]");
    }
    assertThat(count("approval_item")).isZero();
  }

  @Test
  @Tag("R13")
  void answers503WithRetryAfterWhenTheLockStaysTaken() throws Exception {
    seed(1);
    try (Connection holder = dataSource.getConnection()) {
      holder.setAutoCommit(false);
      holder.createStatement().execute("SELECT 1 FROM company WHERE id = 1 FOR UPDATE");

      Answer answer = approve(UUID.randomUUID(), 5, List.of(1001L));

      assertThat(answer.status()).isEqualTo(503);
      assertThat(answer.body().path("code").asString()).isEqualTo("BUSY");
      assertThat(answer.raw().headers().firstValue("Retry-After")).contains("10");
      holder.rollback();
    }
    assertThat(count("approval")).isZero();
    // Waiting for a lock is not a refused approval, so it is not history.
    assertThat(count("audit_event")).isZero();
  }

  @Test
  @Tag("R15")
  void answersADoubleClickWithTheFirstAnswerWhenBothRequestsWaitForTheLock() throws Exception {
    seed(2);
    UUID key = UUID.randomUUID();
    // Both clicks arrive while another writer holds the lock. The key must be looked up after the
    // lock, or both see no saved approval, and the second one is refused with 409 instead of 200.
    try (Connection holder = dataSource.getConnection()) {
      holder.setAutoCommit(false);
      holder.createStatement().execute("SELECT 1 FROM company WHERE id = 1 FOR UPDATE");
      CompletableFuture<Answer> first = async(key, 5, List.of(1001L, 1002L));
      waitUntilWaiters(1);
      CompletableFuture<Answer> second = async(key, 5, List.of(1002L, 1001L));
      waitUntilWaiters(2);
      holder.commit();

      List<Integer> statuses =
          List.of(
              first.get(30, TimeUnit.SECONDS).status(), second.get(30, TimeUnit.SECONDS).status());

      assertThat(statuses).containsExactlyInAnyOrder(201, 200);
    }
    assertThat(count("approval")).isEqualTo(1);
    assertThat(count("approval_item")).isEqualTo(2);
  }

  @Test
  @Tag("R13")
  void savesTheSuppliersNetAndNotTheNetThatTheCompanyTyped() throws Exception {
    seed(3);

    Answer answer = approve(UUID.randomUUID(), 5, List.of(1001L, 1002L, 1003L));

    // The company typed Rs 0.25 more for each record than the supplier's invoice says.
    BigDecimal invoices =
        jdbc.queryForObject("SELECT sum(net) FROM supplier_invoice", BigDecimal.class);
    BigDecimal typed = jdbc.queryForObject("SELECT sum(net) FROM purchase", BigDecimal.class);
    assertThat(typed).isNotEqualByComparingTo(invoices);
    assertThat(answer.body().path("net").asString()).isEqualTo(invoices.toPlainString());
    assertThat(jdbc.queryForObject("SELECT sum(net) FROM approval_item", BigDecimal.class))
        .isEqualByComparingTo(invoices);
  }

  // ---- helpers ----

  private CompletableFuture<Answer> async(UUID key, int run, List<Long> ids) {
    return CompletableFuture.supplyAsync(() -> {
      try {
        return approve(key, run, ids);
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
    });
  }

  private void waitUntilWaiters(int expected) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    int waiting = 0;
    while (waiting < expected && System.nanoTime() < deadline) {
      waiting =
          jdbc.queryForObject(
              "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                  + " AND query LIKE '%FROM company%FOR UPDATE'",
              Integer.class);
      Thread.onSpinWait();
    }
    if (waiting < expected) {
      throw new AssertionError("Only " + waiting + " approvals waited for the company lock");
    }
  }

  private void waitUntilSomeoneWaitsForTheCompanyLock() {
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
      throw new AssertionError("The approval never waited for the company lock");
    }
  }

  /**
   * January 2027 with the given number of matched records 1001 to 1000+n, each with its own
   * invoice. The VAT to claim is Rs 0.50 less than the company's own VAT, so the two never agree.
   */
  private void seed(int records) {
    jdbc.update("INSERT INTO supplier (tin, name) VALUES (?, 'Alpha Traders')", TIN);
    jdbc.update(
        "INSERT INTO file_import (id, kind, file_name, run_number, added, changed, removed,"
            + " repeated, rejected, imported_by) VALUES (1, 'SUPPLIER_DOCUMENTS', 'd.zip', 2, 0, 0,"
            + " 0, 0, 0, (SELECT id FROM app_user WHERE username = 'preparer'))");
    jdbc.update(
        "INSERT INTO file_import (id, kind, claim_month, file_name, run_number, added, changed,"
            + " removed, repeated, rejected, imported_by) VALUES (2, 'PURCHASES', DATE"
            + " '2027-01-01', 'p.csv', 3, 0, 0, 0, 0, 0, (SELECT id FROM app_user WHERE username ="
            + " 'preparer'))");
    jdbc.update(
        "INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)"
            + " SELECT 1000 + g, ?, 'J-' || g, DATE '2027-01-03', 100 + g, 17.50 + g, 1"
            + " FROM generate_series(1, ?) g",
        TIN,
        records);
    jdbc.update(
        "INSERT INTO purchase (id, record_ref, claim_month, supplier_tin, invoice_number,"
            + " invoice_date, net, vat, import_id) SELECT 1000 + g, 'JR-' || g, DATE"
            + " '2027-01-01', ?, 'J-' || g, DATE '2027-01-02', 100.25 + g, 18 + g, 2"
            + " FROM generate_series(1, ?) g",
        TIN,
        records);
    jdbc.update(
        "INSERT INTO match_result (purchase_id, result, reason, invoice_id, net_left, vat_left,"
            + " changed_in_run) SELECT 1000 + g, 'MATCHED', 'SAME_NUMBER', 1000 + g, 100 + g,"
            + " 17.50 + g, 2 FROM generate_series(1, ?) g",
        records);
  }

  /** What a colleague's earlier approval of one record leaves behind. */
  private void approveDirectly(long purchaseId) {
    jdbc.update(
        "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by)"
            + " VALUES (nextval('approval_seq'), gen_random_uuid(), 'h', 5,"
            + " (SELECT id FROM app_user WHERE username = 'approver'))");
    jdbc.update(
        "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
            + " SELECT purchase_id, invoice_id, (SELECT max(id) FROM approval), net_left, vat_left"
            + " FROM match_result WHERE purchase_id = ?",
        purchaseId);
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  private static List<Long> ids(JsonNode list) {
    return list.path("recordIds").valueStream().map(JsonNode::asLong).toList();
  }

  private Answer approve(UUID key, int viewedRun, List<Long> ids) throws Exception {
    return post(
        approver,
        "/api/approvals",
        key.toString(),
        "{\"viewedRun\":%d,\"recordIds\":%s}".formatted(viewedRun, ids));
  }

  private Answer post(String path, String key, String body) throws Exception {
    return post(approver, path, key, body);
  }

  private Answer get(String path) throws Exception {
    return send("GET", path, approver, null, null);
  }

  private Answer post(Session session, String path, String key, String body) throws Exception {
    return send("POST", path, session, key, body);
  }

  private Session signIn(String user, String password) throws Exception {
    HttpResponse<String> info = raw("GET", "/api/info", null, null, null, null);
    String xsrf = cookie(info, "XSRF-TOKEN");
    HttpResponse<String> login =
        raw(
            "POST",
            "/api/login",
            "XSRF-TOKEN=" + xsrf,
            xsrf,
            null,
            "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(user, password));
    if (login.statusCode() != 200) {
      throw new AssertionError("Sign-in answered " + login.statusCode());
    }
    return new Session(
        "JSESSIONID=" + cookie(login, "JSESSIONID") + "; XSRF-TOKEN=" + cookie(login, "XSRF-TOKEN"),
        cookie(login, "XSRF-TOKEN"));
  }

  private Answer send(String method, String path, Session session, String key, String body)
      throws Exception {
    HttpResponse<String> response =
        raw(method, path, session.cookies(), session.token(), key, body);
    String text = response.body();
    return new Answer(
        response.statusCode(),
        response,
        text == null || text.isBlank() ? json.createObjectNode() : json.readTree(text));
  }

  private HttpResponse<String> raw(
      String method, String path, String cookies, String token, String key, String body)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .timeout(Duration.ofSeconds(60))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    if (body != null) {
      request.header("Content-Type", "application/json");
    }
    if (cookies != null) {
      request.header("Cookie", cookies);
    }
    if (token != null) {
      request.header("X-XSRF-TOKEN", token);
    }
    if (key != null) {
      request.header("Idempotency-Key", key);
    }
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static String cookie(HttpResponse<?> response, String name) {
    return response.headers().allValues("set-cookie").stream()
        .filter(h -> h.startsWith(name + "="))
        .map(h -> h.substring(name.length() + 1).split(";")[0])
        .reduce((first, second) -> second)
        .orElseThrow(() -> new AssertionError("No cookie " + name));
  }
}
