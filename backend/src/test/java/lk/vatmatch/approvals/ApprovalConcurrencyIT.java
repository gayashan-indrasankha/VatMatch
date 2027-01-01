package lk.vatmatch.approvals;

import static lk.vatmatch.support.CompanyLock.async;
import static lk.vatmatch.support.CompanyLock.waitUntilWaiting;
import static lk.vatmatch.support.MatchedMonth.count;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import javax.sql.DataSource;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.support.ApiClient;
import lk.vatmatch.support.ApiClient.Answer;
import lk.vatmatch.support.ApiClient.Session;
import lk.vatmatch.support.CompanyLock;
import lk.vatmatch.support.MatchedMonth;
import org.junit.jupiter.api.AfterEach;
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
 * C1 to C12 of docs/quality.md "Approving at the same time", written from that table and from
 * docs/design.md "Approving, step by step". Every request is a real HTTP request with its own
 * database connection. Two requests meet at the lock because the test holds it, and the test lets
 * go only when PostgreSQL says that both wait. Nothing sleeps.
 *
 * <p>The properties are those of ApprovalIT and CreditNoteIT, so that the tests share their Spring
 * context and the connection pool of another context stays out of PostgreSQL's limit.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
class ApprovalConcurrencyIT extends DatabaseTestBase {

  private static final String SUPPLIER = "999100001";
  private static final String OTHER_SUPPLIER = "999100002";

  /** The sample invoice 26OCT_COL_00140 has net 40000.00 and VAT 7200.00. */
  private static final String PV_1006 =
      "record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount\n"
          + "PV-1006,999100001,Sample Paper Supplies (Pvt) Ltd,26OCT_COL_00140,2026-10-12,"
          + "40000.00,7200.00\n";

  /** The same record again, and one new record of another supplier that has no invoice. */
  private static final String PV_1006_AND_A_NEW_ONE =
      PV_1006 + "PV-2000,999100002,Other Supplier,ZZ-1,2026-10-12,1000.00,180.00\n";

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JsonMapper json;
  @Autowired DataSource dataSource;

  private ApiClient api;
  private Session approver;

  @BeforeEach
  void freshData() throws Exception {
    MatchedMonth.empty(jdbc);
    api = new ApiClient(port, json);
    approver = api.signIn("approver", APPROVER_PASSWORD);
  }

  @AfterEach
  void removeTheSecondApprover() {
    MatchedMonth.empty(jdbc);
  }

  // ---- C1 and C2: one big request ----

  @Test
  @Tag("R13")
  @Tag("T16")
  void c1_approvesFiveThousandRecordsAndSavesTheTotalThatTheListShowed() throws Exception {
    MatchedMonth.seed(jdbc, 5000);
    JsonNode list = api.get(approver, "/api/months/2027-01/record-ids").body();
    assertThat(list.path("recordIds").size()).isEqualTo(5000);

    Answer answer = api.approve(approver, UUID.randomUUID(), list.path("run").asInt(), ids(list));

    assertThat(answer.status()).isEqualTo(201);
    assertThat(answer.body().path("records").asInt()).isEqualTo(5000);
    assertThat(answer.body().path("vat").asString()).isEqualTo(list.path("vatToClaim").asString());
    BigDecimal saved = jdbc.queryForObject("SELECT sum(vat) FROM approval_item", BigDecimal.class);
    assertThat(saved.toPlainString()).isEqualTo(list.path("vatToClaim").asString());
    // Worked out from the supplier's invoices and not from the list, so that the list cannot
    // agree with a wrong total just because it shares the mistake.
    BigDecimal invoices =
        jdbc.queryForObject(
            "SELECT sum(17.50 + g) FROM generate_series(1, 5000) g", BigDecimal.class);
    assertThat(saved).isEqualByComparingTo(invoices);
    BigDecimal typed = jdbc.queryForObject("SELECT sum(vat) FROM purchase", BigDecimal.class);
    assertThat(typed.subtract(saved)).isGreaterThan(new BigDecimal("1000"));
    // Each saved row is its own invoice's amount, whatever the count of records.
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM approval_item i JOIN supplier_invoice s ON s.id = i.invoice_id"
                    + " WHERE i.vat <> s.vat OR i.net <> s.net",
                Long.class))
        .isZero();
    assertThat(count(jdbc, "approval_item")).isEqualTo(5000);
    assertThat(count(jdbc, "approval")).isEqualTo(1);
  }

  @Test
  @Tag("R14")
  @Tag("T16")
  void c2_refusesFiveThousandRecordsWhenOneOfThemChangedAndNamesIt() throws Exception {
    MatchedMonth.seed(jdbc, 5000);
    jdbc.update("UPDATE company SET current_run = 6");
    // The middle record, so that a check of only the first or last records would miss it.
    jdbc.update("UPDATE match_result SET changed_in_run = 6 WHERE purchase_id = 3500");

    Answer answer = api.approve(approver, UUID.randomUUID(), 5, allIds(5000));

    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.body().path("code").asString()).isEqualTo("RECORDS_CHANGED");
    assertThat(answer.body().path("records").toString())
        .isEqualTo("[{\"id\":3500,\"recordRef\":\"JR-2500\",\"problem\":\"CHANGED\"}]");
    assertThat(count(jdbc, "approval")).isZero();
    assertThat(count(jdbc, "approval_item")).isZero();
  }

  // ---- C3 and C4: two approvers ----

  @Test
  @Tag("R14")
  @Tag("T16")
  void c3_approvesOnlyTheRecordsOfTheFirstWhenTwoApproversSelectTheSameRecord() throws Exception {
    MatchedMonth.seed(jdbc, 3);
    Session second = api.signIn("approver", APPROVER_PASSWORD);

    CompletableFuture<Answer> first;
    CompletableFuture<Answer> late;
    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      first = async(() -> api.approve(approver, UUID.randomUUID(), 5, List.of(1001L, 1002L)));
      waitUntilWaiting(jdbc, 1);
      late = async(() -> api.approve(second, UUID.randomUUID(), 5, List.of(1002L, 1003L)));
      waitUntilWaiting(jdbc, 2);
      lock.commit();
    }

    Answer won = first.get(30, TimeUnit.SECONDS);
    Answer lost = late.get(30, TimeUnit.SECONDS);
    assertThat(won.status()).isEqualTo(201);
    assertThat(lost.status()).isEqualTo(409);
    assertThat(lost.body().path("records").toString())
        .isEqualTo("[{\"id\":1002,\"recordRef\":\"JR-2\",\"problem\":\"ALREADY_APPROVED\"}]");
    assertThat(
            jdbc.queryForList(
                "SELECT purchase_id FROM approval_item ORDER BY purchase_id", Long.class))
        .containsExactly(1001L, 1002L);
    assertThat(jdbc.queryForList("SELECT DISTINCT approval_id FROM approval_item", Long.class))
        .containsExactly(won.body().path("id").asLong());
    assertThat(count(jdbc, "approval")).isEqualTo(1);
  }

  @Test
  @Tag("R14")
  @Tag("T16")
  void c3_givesExactlyOneWinnerWhenTwoApproversClickTogetherWithoutAnyoneHoldingTheLock()
      throws Exception {
    MatchedMonth.seed(jdbc, 5000);
    Session second = api.signIn("approver", APPROVER_PASSWORD);
    List<Long> low = LongStream.rangeClosed(1001, 4000).boxed().toList();
    List<Long> high = LongStream.rangeClosed(2001, 5000).boxed().toList();
    CountDownLatch go = new CountDownLatch(1);

    CompletableFuture<Answer> a =
        async(() -> {
          go.await();
          return api.approve(approver, UUID.randomUUID(), 5, low);
        });
    CompletableFuture<Answer> b =
        async(() -> {
          go.await();
          return api.approve(second, UUID.randomUUID(), 5, high);
        });
    go.countDown();
    Answer ra = a.get(60, TimeUnit.SECONDS);
    Answer rb = b.get(60, TimeUnit.SECONDS);

    // Whoever is first wins. A 500 would mean that both read before either one wrote.
    assertThat(List.of(ra.status(), rb.status())).containsExactlyInAnyOrder(201, 409);
    Answer won = ra.status() == 201 ? ra : rb;
    assertThat(count(jdbc, "approval")).isEqualTo(1);
    assertThat(count(jdbc, "approval_item")).isEqualTo(3000);
    assertThat(jdbc.queryForList("SELECT DISTINCT approval_id FROM approval_item", Long.class))
        .containsExactly(won.body().path("id").asLong());
  }

  @Test
  @Tag("R13")
  @Tag("T16")
  void c4_approvesBothWhenTwoApproversSelectDifferentRecords() throws Exception {
    MatchedMonth.seed(jdbc, 4);
    Session second = api.signIn("approver", APPROVER_PASSWORD);

    CompletableFuture<Answer> first;
    CompletableFuture<Answer> other;
    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      first = async(() -> api.approve(approver, UUID.randomUUID(), 5, List.of(1001L, 1002L)));
      waitUntilWaiting(jdbc, 1);
      other = async(() -> api.approve(second, UUID.randomUUID(), 5, List.of(1003L, 1004L)));
      waitUntilWaiting(jdbc, 2);
      lock.commit();
    }

    assertThat(first.get(30, TimeUnit.SECONDS).status()).isEqualTo(201);
    assertThat(other.get(30, TimeUnit.SECONDS).status()).isEqualTo(201);
    assertThat(count(jdbc, "approval")).isEqualTo(2);
    assertThat(count(jdbc, "approval_item")).isEqualTo(4);
  }

  // ---- C5 and C6: the key ----

  @Test
  @Tag("R15")
  @Tag("T16")
  void c5_approvesOnceAndAnswersTheSameWhenTheSameRequestComesTwiceTogether() throws Exception {
    MatchedMonth.seed(jdbc, 2);
    UUID key = UUID.randomUUID();

    CompletableFuture<Answer> first;
    CompletableFuture<Answer> second;
    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      first = async(() -> api.approve(approver, key, 5, List.of(1001L, 1002L)));
      waitUntilWaiting(jdbc, 1);
      second = async(() -> api.approve(approver, key, 5, List.of(1002L, 1001L)));
      waitUntilWaiting(jdbc, 2);
      lock.commit();
    }

    Answer one = first.get(30, TimeUnit.SECONDS);
    Answer two = second.get(30, TimeUnit.SECONDS);
    assertThat(List.of(one.status(), two.status())).containsExactlyInAnyOrder(201, 200);
    assertThat(two.body()).isEqualTo(one.body());
    assertThat(count(jdbc, "approval")).isEqualTo(1);
    assertThat(count(jdbc, "approval_item")).isEqualTo(2);
    assertThat(jdbc.queryForList("SELECT action FROM audit_event", String.class))
        .containsExactly("APPROVED");
  }

  @Test
  @Tag("R15")
  @Tag("T16")
  void c6_refusesTheKeyWithOtherRecords() throws Exception {
    MatchedMonth.seed(jdbc, 3);
    UUID key = UUID.randomUUID();
    assertThat(api.approve(approver, key, 5, List.of(1001L, 1002L)).status()).isEqualTo(201);

    Answer other = api.approve(approver, key, 5, List.of(1001L, 1002L, 1003L));
    Answer otherRun = api.approve(approver, key, 4, List.of(1001L, 1002L));

    assertThat(other.status()).isEqualTo(422);
    assertThat(other.code()).isEqualTo("KEY_REUSED");
    assertThat(otherRun.status()).isEqualTo(422);
    assertThat(count(jdbc, "approval_item")).isEqualTo(2);
  }

  @Test
  @Tag("R15")
  @Tag("T16")
  void c6_refusesTheKeyOfAnotherUserEvenForTheSameRecords() throws Exception {
    MatchedMonth.seed(jdbc, 2);
    UUID key = UUID.randomUUID();
    Answer mine = api.approve(approver, key, 5, List.of(1001L, 1002L));
    assertThat(mine.status()).isEqualTo(201);

    // Someone who learned the key must not read the first approver's answer. Another approver
    // signs in.
    MatchedMonth.giveTheNameApproverToAnotherUser(jdbc);
    Session another = api.signIn("approver", APPROVER_PASSWORD);
    Answer theirs = api.approve(another, key, 5, List.of(1001L, 1002L));

    assertThat(theirs.status()).isEqualTo(422);
    assertThat(theirs.code()).isEqualTo("KEY_REUSED");
    assertThat(theirs.body().path("id").isMissingNode()).isTrue();
    assertThat(count(jdbc, "approval")).isEqualTo(1);
  }

  // ---- C7 to C9: an import and an approval ----

  @Test
  @Tag("R14")
  @Tag("T16")
  void c7_refusesTheApprovalThatWaitedForACreditNoteImport() throws Exception {
    Session preparer = api.signIn("preparer", PREPARER_PASSWORD);
    importInvoiceAndRecord(preparer, PV_1006);
    JsonNode list = api.get(approver, "/api/months/2026-10/record-ids").body();
    assertThat(list.path("recordIds").size()).isEqualTo(1);
    int viewedRun = list.path("run").asInt();

    CompletableFuture<Answer> credit;
    CompletableFuture<Answer> approval;
    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      credit =
          async(() ->
              api.upload(
                  preparer,
                  "/api/supplier-documents",
                  "credit-note.xml",
                  sample("credit-note.xml")));
      waitUntilWaiting(jdbc, 1);
      approval = async(() -> api.approve(approver, UUID.randomUUID(), viewedRun, ids(list)));
      waitUntilWaiting(jdbc, 2);
      lock.commit();
    }

    assertThat(credit.get(30, TimeUnit.SECONDS).status()).isEqualTo(201);
    Answer answer = approval.get(30, TimeUnit.SECONDS);
    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("RECORDS_CHANGED");
    assertThat(answer.body().path("currentRun").asInt()).isEqualTo(viewedRun + 1);
    assertThat(answer.body().path("records").toString()).contains("\"problem\":\"CHANGED\"");
    assertThat(count(jdbc, "approval_item")).isZero();
  }

  @Test
  @Tag("R14")
  @Tag("R16")
  void c8_approvesWhenItIsFirstAndListsTheRecordAsChangedLaterAfterTheCreditNote()
      throws Exception {
    Session preparer = api.signIn("preparer", PREPARER_PASSWORD);
    importInvoiceAndRecord(preparer, PV_1006);
    JsonNode list = api.get(approver, "/api/months/2026-10/record-ids").body();

    Answer approved = api.approve(approver, UUID.randomUUID(), list.path("run").asInt(), ids(list));
    assertThat(approved.status()).isEqualTo(201);
    assertThat(api.get(approver, "/api/approvals/changed-later").body().path("total").asInt())
        .isZero();
    Answer credit =
        api.upload(
            preparer, "/api/supplier-documents", "credit-note.xml", sample("credit-note.xml"));

    assertThat(credit.status()).isEqualTo(201);
    JsonNode later = api.get(approver, "/api/approvals/changed-later").body();
    assertThat(later.path("total").asInt()).isEqualTo(1);
    assertThat(later.path("items").get(0).path("recordRef").asString()).isEqualTo("PV-1006");
    assertThat(later.path("items").get(0).path("approvedVat").asString()).isEqualTo("7200.00");
    assertThat(later.path("items").get(0).path("vatLeft").asString()).isEqualTo("6300.00");
    // The approval itself is as it was.
    assertThat(jdbc.queryForObject("SELECT vat FROM approval_item", BigDecimal.class))
        .isEqualByComparingTo("7200.00");
  }

  @Test
  @Tag("R14")
  @Tag("T16")
  void c9_approvesWhenAnImportThatWaitedChangedNoneOfTheSelectedRecords() throws Exception {
    Session preparer = api.signIn("preparer", PREPARER_PASSWORD);
    importInvoiceAndRecord(preparer, PV_1006);
    JsonNode list = api.get(approver, "/api/months/2026-10/record-ids").body();
    int viewedRun = list.path("run").asInt();

    CompletableFuture<Answer> importing;
    CompletableFuture<Answer> approval;
    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      importing =
          async(() ->
              api.upload(
                  preparer,
                  "/api/months/2026-10/purchases",
                  "purchases.csv",
                  PV_1006_AND_A_NEW_ONE.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
      waitUntilWaiting(jdbc, 1);
      approval = async(() -> api.approve(approver, UUID.randomUUID(), viewedRun, ids(list)));
      waitUntilWaiting(jdbc, 2);
      lock.commit();
    }

    assertThat(importing.get(30, TimeUnit.SECONDS).status()).isEqualTo(201);
    // The import really ran in between: a new run began and a new record exists.
    assertThat(jdbc.queryForObject("SELECT current_run FROM company", Integer.class))
        .isGreaterThan(viewedRun);
    assertThat(count(jdbc, "purchase")).isEqualTo(2);
    Answer answer = approval.get(30, TimeUnit.SECONDS);
    assertThat(answer.status()).as(answer.body().toString()).isEqualTo(201);
    assertThat(answer.body().path("records").asInt()).isEqualTo(1);
  }

  // ---- C10 to C12: refusals and failures ----

  @Test
  @Tag("R13")
  @Tag("R18")
  @Tag("T12")
  void c10_refusesAPreparerAndKeepsTheAttemptInTheHistory() throws Exception {
    MatchedMonth.seed(jdbc, 2);
    Session preparer = api.signIn("preparer", PREPARER_PASSWORD);

    Answer answer = api.approve(preparer, UUID.randomUUID(), 5, List.of(1001L, 1002L));

    assertThat(answer.status()).isEqualTo(403);
    assertThat(count(jdbc, "approval")).isZero();
    assertThat(count(jdbc, "approval_item")).isZero();
    var events = jdbc.queryForList("SELECT actor, action, details::text AS d FROM audit_event");
    assertThat(events).hasSize(1);
    assertThat(events.get(0).get("action")).isEqualTo("APPROVAL_REFUSED");
    assertThat(events.get(0).get("actor")).isEqualTo("preparer");
    assertThat(json.readTree((String) events.get(0).get("d")).path("code").asString())
        .isEqualTo("WRONG_ROLE");
  }

  @Test
  @Tag("R13")
  @Tag("R15")
  void c11_savesNothingWhenTheDatabaseFailsAfterTheApprovalRowAndTheSameKeyWorksAfterwards()
      throws Exception {
    MatchedMonth.seed(jdbc, 3);
    UUID key = UUID.randomUUID();
    List<Long> ids = List.of(1001L, 1002L, 1003L);
    // The failure is made by the database: the first record of the approval is refused. At that
    // moment the approval row is already written in the same transaction.
    Answer failed;
    try {
      jdbc.execute(
          "CREATE FUNCTION test_refuse_item() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN"
              + " RAISE EXCEPTION 'made-up failure'; END $$");
      jdbc.execute(
          "CREATE TRIGGER test_refuse_item BEFORE INSERT ON approval_item"
              + " FOR EACH ROW EXECUTE FUNCTION test_refuse_item()");
      failed = api.approve(approver, key, 5, ids);
    } finally {
      jdbc.execute("DROP TRIGGER IF EXISTS test_refuse_item ON approval_item");
      jdbc.execute("DROP FUNCTION IF EXISTS test_refuse_item()");
    }

    assertThat(failed.status()).isEqualTo(500);
    assertThat(count(jdbc, "approval")).isZero();
    assertThat(count(jdbc, "approval_item")).isZero();
    assertThat(count(jdbc, "audit_event")).isZero();

    Answer again = api.approve(approver, key, 5, ids);

    assertThat(again.status()).isEqualTo(201);
    assertThat(again.body().path("records").asInt()).isEqualTo(3);
    assertThat(count(jdbc, "approval")).isEqualTo(1);
    assertThat(count(jdbc, "approval_item")).isEqualTo(3);
  }

  @Test
  @Tag("R13")
  @Tag("R15")
  void c12_answers503WithRetryAfterWhenTheLockStaysTakenAndTheSameKeyWorksAfterwards()
      throws Exception {
    MatchedMonth.seed(jdbc, 2);
    UUID key = UUID.randomUUID();
    Answer busy;
    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      // The server gives up by itself after 10 seconds. The test only waits for its answer.
      busy = api.approve(approver, key, 5, List.of(1001L, 1002L));
      lock.rollback();
    }

    assertThat(busy.status()).isEqualTo(503);
    assertThat(busy.code()).isEqualTo("BUSY");
    assertThat(busy.raw().headers().firstValue("Retry-After")).contains("10");
    assertThat(count(jdbc, "approval")).isZero();

    Answer again = api.approve(approver, key, 5, List.of(1001L, 1002L));

    assertThat(again.status()).isEqualTo(201);
    assertThat(count(jdbc, "approval_item")).isEqualTo(2);
  }

  // ---- helpers ----

  /** Saves the sample invoice 26OCT_COL_00140 and a purchase file for October 2026. */
  private void importInvoiceAndRecord(Session preparer, String csv) throws Exception {
    Answer invoice =
        api.upload(preparer, "/api/supplier-documents", "invoice.xml", sample("invoice.xml"));
    assertThat(invoice.status()).isEqualTo(201);
    Answer purchases =
        api.upload(
            preparer,
            "/api/months/2026-10/purchases",
            "purchases.csv",
            csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    assertThat(purchases.status()).isEqualTo(201);
    assertThat(jdbc.queryForObject("SELECT result FROM match_result", String.class))
        .isEqualTo("MATCHED");
  }

  private static byte[] sample(String name) {
    try {
      return Files.readAllBytes(Path.of("..", "docs", "samples", name));
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private static List<Long> ids(JsonNode list) {
    return list.path("recordIds").valueStream().map(JsonNode::asLong).toList();
  }

  private static List<Long> allIds(int records) {
    return LongStream.rangeClosed(1001, 1000L + records).boxed().toList();
  }
}
