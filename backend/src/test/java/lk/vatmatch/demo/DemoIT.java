package lk.vatmatch.demo;

import static lk.vatmatch.support.CompanyLock.async;
import static lk.vatmatch.support.CompanyLock.waitUntilWaiting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.VatMatchApplication;
import lk.vatmatch.common.DemoAccounts;
import lk.vatmatch.support.ApiClient;
import lk.vatmatch.support.ApiClient.Answer;
import lk.vatmatch.support.ApiClient.Session;
import lk.vatmatch.support.CompanyLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The public demo (R19): the sample files, the reset, the reset at start, and C13 of
 * docs/quality.md. Every request is a real HTTP request. Nothing rolls back, so the constraints and
 * the trigger of the tables are really checked.
 *
 * <p>The annotations are those of SignInIT, so that both use one Spring context.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=true")
@AutoConfigureMockMvc
class DemoIT extends DatabaseTestBase {

  private static final Path SAMPLES = Path.of("..", "docs", "samples");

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

  private static final String TWELVE_QUERY =
      "SELECT p.record_ref || ':' || m.result || ':' || m.reason || ':' || coalesce(m.differs, '-')"
          + " FROM purchase p JOIN match_result m ON m.purchase_id = p.id"
          + " WHERE p.record_ref LIKE 'PV-10%' ORDER BY p.record_ref";

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JsonMapper json;
  @Autowired DataSource dataSource;
  @Autowired DemoReset reset;
  @Autowired MockMvc mvc;

  private ApiClient api;
  private Session preparer;
  private Session approver;

  @BeforeEach
  void signIn() throws Exception {
    api = new ApiClient(port, json);
    preparer = api.signIn("demo-preparer", DemoAccounts.PREPARER.password());
    approver = api.signIn("demo-approver", DemoAccounts.APPROVER.password());
  }

  private int currentRun() {
    return jdbc.queryForObject("SELECT current_run FROM company", Integer.class);
  }

  // ---- the sample files ----

  @Test
  @Tag("R19")
  void offersTheTwoSampleFilesWithTheSameBytesAsDocsSamples() throws Exception {
    Answer list = api.get(preparer, "/api/demo/samples");

    assertThat(list.status()).isEqualTo(200);
    List<String> names = new ArrayList<>();
    for (JsonNode sample : list.body()) {
      String name = sample.path("name").asString();
      names.add(name);
      byte[] expected = Files.readAllBytes(SAMPLES.resolve(name));
      assertThat(sample.path("bytes").asLong()).isEqualTo(expected.length);
      assertThat(sample.path("description").asString()).isNotBlank();
      assertThat(download(preparer, name)).as(name).isEqualTo(expected);
    }
    assertThat(names).containsExactly("purchases.csv", "supplier-documents.zip");
  }

  @Test
  @Tag("R19")
  @Tag("Q4")
  void describesTheSampleDownloadAsAFileInTheOpenApiDocument() throws Exception {
    String document =
        mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();

    JsonNode content =
        json.readTree(document)
            .path("paths")
            .path("/api/demo/samples/{name}")
            .path("get")
            .path("responses")
            .path("200")
            .path("content");
    List<String> types = new ArrayList<>();
    content.propertyNames().forEach(types::add);
    assertThat(types).containsExactly("application/octet-stream");
    JsonNode schema = content.path("application/octet-stream").path("schema");
    assertThat(schema.path("type").asString()).isEqualTo("string");
    assertThat(schema.path("format").asString()).isEqualTo("binary");
  }

  // A client that accepts anything, or sends no Accept header, must still get the file.
  @Test
  @Tag("R19")
  void stillAnswersTheDownloadWhenAcceptIsAnythingOrMissing() throws Exception {
    for (String accept : new String[] {"*/*", null}) {
      var builder =
          java.net.http.HttpRequest.newBuilder(
                  java.net.URI.create(
                      "http://localhost:" + port + "/api/demo/samples/purchases.csv"))
              .header("Cookie", preparer.cookies());
      if (accept != null) {
        builder.header("Accept", accept);
      }
      var response =
          java.net.http.HttpClient.newHttpClient()
              .send(builder.GET().build(), java.net.http.HttpResponse.BodyHandlers.discarding());
      assertThat(response.statusCode()).as("Accept " + accept).isEqualTo(200);
      assertThat(response.headers().firstValue("Content-Type"))
          .contains("application/octet-stream");
    }
  }

  @Test
  @Tag("R19")
  void doesNotLetTheAcceptHeaderChangeWhatTheDownloadAnswers() throws Exception {
    var unknown = getWithAccept("/api/demo/samples/unknown.csv", "application/json");
    assertThat(unknown.statusCode()).isEqualTo(404);

    var known = getWithAccept("/api/demo/samples/purchases.csv", "application/json");
    assertThat(known.statusCode()).isEqualTo(200);
    assertThat(known.body()).isEqualTo(Files.readAllBytes(SAMPLES.resolve("purchases.csv")));
  }

  private java.net.http.HttpResponse<byte[]> getWithAccept(String path, String accept)
      throws Exception {
    var request =
        java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + path))
            .header("Cookie", preparer.cookies())
            .header("Accept", accept)
            .GET()
            .build();
    return java.net.http.HttpClient.newHttpClient()
        .send(request, java.net.http.HttpResponse.BodyHandlers.ofByteArray());
  }

  /** The container may refuse an encoded slash before Spring, with a page and not a problem. */
  private int rawStatus(Session session, String path) throws Exception {
    var request =
        java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + path))
            .header("Cookie", session.cookies())
            .GET()
            .build();
    return java.net.http.HttpClient.newHttpClient()
        .send(request, java.net.http.HttpResponse.BodyHandlers.discarding())
        .statusCode();
  }

  private byte[] download(Session session, String name) throws Exception {
    var request =
        java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://localhost:" + port + "/api/demo/samples/" + name))
            .header("Cookie", session.cookies())
            .GET()
            .build();
    return java.net.http.HttpClient.newHttpClient()
        .send(request, java.net.http.HttpResponse.BodyHandlers.ofByteArray())
        .body();
  }

  @Test
  @Tag("R19")
  void answers404ToAnythingThatIsNotOnTheListOfSamples() throws Exception {
    for (String name : List.of("invoice.xml", "unknown.csv", "purchases", "purchases.csv.bak")) {
      Answer answer = api.get(preparer, "/api/demo/samples/" + name);
      assertThat(answer.status()).as(name).isEqualTo(404);
      assertThat(answer.code()).as(name).isEqualTo("NOT_FOUND");
    }
    // A path is never built from the name: the web server refuses an encoded slash with 400.
    for (String name : List.of("..%2Fpom.xml", "%2E%2E%2Fpom.xml")) {
      assertThat(rawStatus(preparer, "/api/demo/samples/" + name)).as(name).isEqualTo(400);
    }
  }

  // ---- the reset ----

  @Test
  @Tag("R19")
  void theTruncateListHasEveryTableExceptThoseOfTheAccountsTheCompanyAndFlyway() {
    Set<String> inSchema =
        new TreeSet<>(
            jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables"
                    + " WHERE table_schema = 'public' AND table_type = 'BASE TABLE'",
                String.class));
    inSchema.removeAll(
        Set.of(
            "app_user",
            "company",
            // The record of access stays after a reset (R27).
            "access_event",
            // A reset neither interrupts a sign-in nor forgets what was tried (R23, R26).
            "pending_sign_in",
            "attempt_count",
            "flyway_schema_history",
            // A reset must not sign anybody out.
            "spring_session",
            "spring_session_attributes"));

    assertThat(new TreeSet<>(List.of(DemoReset.TABLES.split(", ")))).isEqualTo(inSchema);
  }

  @Test
  @Tag("R19")
  void emptiesWhatVisitorsUploadedAndLoadsTheSampleMonthInTheNameOfTheDemoPreparer()
      throws Exception {
    resetAs(approver);
    uploadTheSamples();
    assertThat(count("purchase")).isGreaterThan(2000);
    long oldestId = jdbc.queryForObject("SELECT min(id) FROM purchase", Long.class);
    int runBefore = currentRun();

    assertThat(resetAs(approver).status()).isEqualTo(204);

    assertThat(count("purchase")).isEqualTo(2000);
    assertThat(jdbc.queryForList("SELECT DISTINCT claim_month::text FROM purchase", String.class))
        .containsExactly("2026-09-01");
    assertThat(jdbc.queryForObject("SELECT min(id) FROM purchase", Long.class))
        .as("ids go on counting")
        .isGreaterThan(oldestId);
    assertThat(currentRun()).as("the run counter goes on counting").isEqualTo(runBefore + 2);
    assertThat(
            jdbc.queryForList(
                "SELECT actor || ' ' || action FROM audit_event ORDER BY id", String.class))
        .containsExactly(
            "demo-approver DEMO_RESET",
            "demo-preparer PURCHASES_IMPORTED",
            "demo-preparer DOCUMENTS_IMPORTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT details->>'automatic' FROM audit_event WHERE action = 'DEMO_RESET'",
                String.class))
        .isEqualTo("false");
    // The accounts stay. Other tests share the database, so only the demo accounts are counted.
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM app_user WHERE username LIKE 'demo-%'", Integer.class))
        .isEqualTo(2);
  }

  @Test
  @Tag("R19")
  void givesTheTwelveResultsAndRemovesNothingWhenTheDownloadedSamplesAreUploadedAfterAReset()
      throws Exception {
    resetAs(preparer);
    long before = count("purchase");

    Answer purchases =
        api.upload(
            preparer,
            "/api/months/2026-10/purchases",
            "purchases.csv",
            download(preparer, "purchases.csv"));
    Answer documents =
        api.upload(
            preparer,
            "/api/supplier-documents",
            "supplier-documents.zip",
            download(preparer, "supplier-documents.zip"));

    assertThat(purchases.status()).isEqualTo(201);
    assertThat(purchases.body().path("removed").asInt()).isZero();
    assertThat(purchases.body().path("rejected").asInt()).isZero();
    assertThat(documents.status()).isEqualTo(201);
    assertThat(documents.body().path("rejected").asInt()).isZero();
    assertThat(count("purchase")).isEqualTo(before + 12);
    assertThat(jdbc.queryForList(TWELVE_QUERY, String.class)).isEqualTo(TWELVE);
  }

  // ---- C13 ----

  @Test
  @Tag("R19")
  @Tag("C13")
  void c13_aResetDuringAReviewMakesTheOpenListRefuseApprovals() throws Exception {
    resetAs(approver);
    JsonNode list = api.get(approver, "/api/months/2026-09/record-ids").body();
    int viewedRun = list.path("run").asInt();
    List<Long> oldIds = new ArrayList<>();
    list.path("recordIds").forEach(id -> oldIds.add(id.asLong()));
    assertThat(oldIds).hasSizeGreaterThan(100);
    // The review is open. Another visitor presses the reset, and has to wait for the lock.
    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      var otherVisitor = async(() -> resetAs(preparer));
      waitUntilWaiting(jdbc, 1);
      // The reset takes the lock before it touches anything: while it waits, its session holds
      // no lock on any of the tables that it is going to empty.
      assertThat(
              jdbc.queryForObject(
                  """
                  SELECT count(*) FROM pg_locks l
                  JOIN pg_stat_activity a ON a.pid = l.pid
                  WHERE a.wait_event_type = 'Lock' AND a.query LIKE '%FROM company%FOR UPDATE'
                    AND l.granted AND l.relation IS NOT NULL
                    AND l.relation::regclass::text = ANY(string_to_array(?, ', '))
                  """,
                  Integer.class, DemoReset.TABLES))
          .isZero();
      lock.commit();
      assertThat(otherVisitor.get(120, TimeUnit.SECONDS).status()).isEqualTo(204);
    }

    Answer approval = api.approve(approver, UUID.randomUUID(), viewedRun, oldIds);

    assertThat(approval.status()).isEqualTo(409);
    assertThat(approval.code()).isEqualTo("RECORDS_CHANGED");
    assertThat(approval.body().path("records").get(0).path("problem").asString())
        .isEqualTo("REMOVED");
    assertThat(count("approval")).isZero();
    assertThat(count("approval_item")).isZero();
    // The ids of the new records are higher, so no old id points at a new record.
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM purchase WHERE id = ANY(?::bigint[])",
                Integer.class,
                (Object) oldIds.toArray(Long[]::new)))
        .isZero();
    // And the old run number does not approve the new records either.
    JsonNode fresh = api.get(approver, "/api/months/2026-09/record-ids").body();
    List<Long> newIds = new ArrayList<>();
    fresh.path("recordIds").forEach(id -> newIds.add(id.asLong()));
    assertThat(fresh.path("run").asInt()).isGreaterThan(viewedRun);
    Answer old = api.approve(approver, UUID.randomUUID(), viewedRun, newIds);
    assertThat(old.status()).isEqualTo(409);
    assertThat(count("approval")).isZero();
  }

  @Test
  @Tag("R19")
  void answers503BusyWithRetryAfterWhenAnImportOrApprovalHoldsTheLockTooLong() throws Exception {
    resetAs(approver);
    long firstId = jdbc.queryForObject("SELECT min(id) FROM purchase", Long.class);
    int run = currentRun();

    // The wait for the lock ends by itself after the lock-wait of the settings. The test does not
    // sleep: PostgreSQL ends the wait.
    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      Answer busy = resetAs(preparer);

      assertThat(busy.status()).isEqualTo(503);
      assertThat(busy.code()).isEqualTo("BUSY");
      assertThat(busy.raw().headers().firstValue("Retry-After")).isPresent();
    }

    assertThat(jdbc.queryForObject("SELECT min(id) FROM purchase", Long.class)).isEqualTo(firstId);
    assertThat(currentRun()).isEqualTo(run);
    assertThat(resetAs(preparer).status()).as("works again").isEqualTo(204);
  }

  @Test
  @Tag("R19")
  void answers503BusyWhenALongReadKeepsTheTruncateWaiting() throws Exception {
    resetAs(approver);
    long firstId = jdbc.queryForObject("SELECT min(id) FROM purchase", Long.class);

    // A read that stays open holds a lock that TRUNCATE has to wait for. PostgreSQL ends the wait
    // after the lock-wait of the settings, and the answer is the same as for the company lock.
    try (Connection reader = dataSource.getConnection()) {
      reader.setAutoCommit(false);
      reader.createStatement().execute("SELECT 1 FROM purchase LIMIT 1");
      try {
        Answer busy = resetAs(preparer);

        assertThat(busy.status()).isEqualTo(503);
        assertThat(busy.code()).isEqualTo("BUSY");
        assertThat(busy.raw().headers().firstValue("Retry-After")).isPresent();
      } finally {
        reader.rollback();
      }
    }

    assertThat(jdbc.queryForObject("SELECT min(id) FROM purchase", Long.class)).isEqualTo(firstId);
    assertThat(resetAs(preparer).status()).as("works again").isEqualTo(204);
  }

  // ---- a note takes the company lock, because only the demo has limits ----

  private long aMismatchId() {
    return jdbc.queryForObject(
        "SELECT min(purchase_id) FROM match_result WHERE result <> 'MATCHED'", Long.class);
  }

  private Answer writeANote(long id) throws Exception {
    return api.postJson(
        preparer, "/api/records/" + id + "/notes", null, "{\"decision\":\"NO_ACTION\"}");
  }

  @Test
  @Tag("T21")
  void aNoteWaitsForTheCompanyLockBeforeItIsCounted() throws Exception {
    resetAs(approver);
    long id = aMismatchId();

    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      var note = async(() -> writeANote(id));
      waitUntilWaiting(jdbc, 1);
      assertThat(count("review_note")).isZero();
      lock.commit();
      assertThat(note.get(60, TimeUnit.SECONDS).status()).isEqualTo(201);
    }

    assertThat(count("review_note")).isEqualTo(1);
  }

  @Test
  @Tag("T21")
  void answers503BusyWithRetryAfterWhenANoteCannotGetTheLockInTime() throws Exception {
    resetAs(approver);
    long id = aMismatchId();
    long events = count("audit_event");

    try (CompanyLock lock = CompanyLock.hold(dataSource)) {
      Answer busy = writeANote(id);

      assertThat(busy.status()).isEqualTo(503);
      assertThat(busy.code()).isEqualTo("BUSY");
      assertThat(busy.raw().headers().firstValue("Retry-After")).isPresent();
    }

    assertThat(count("review_note")).isZero();
    assertThat(count("audit_event")).isEqualTo(events);
  }

  // ---- the reset at start ----

  @Test
  @Tag("R19")
  void resetsAtStartOnlyWhenThereWasNoResetOrTheLastOneIsOlderThanTwentyHours() {
    // No reset at all: the audit table is empty.
    jdbc.execute("TRUNCATE audit_event");
    assertThat(reset.atStartIfOld()).isTrue();
    assertThat(resetEvents()).containsExactly("system true");

    // 19 hours old: nothing happens, and the data and the event stay.
    long purchaseBefore = jdbc.queryForObject("SELECT min(id) FROM purchase", Long.class);
    setTheLastResetTo("19 hours");
    assertThat(reset.atStartIfOld()).isFalse();
    assertThat(jdbc.queryForObject("SELECT min(id) FROM purchase", Long.class))
        .isEqualTo(purchaseBefore);
    assertThat(count("audit_event")).isEqualTo(1);

    // 21 hours old: it resets.
    setTheLastResetTo("21 hours");
    assertThat(reset.atStartIfOld()).isTrue();
    assertThat(jdbc.queryForObject("SELECT min(id) FROM purchase", Long.class))
        .isGreaterThan(purchaseBefore);
    assertThat(resetEvents()).containsExactly("system true");
  }

  private void setTheLastResetTo(String age) {
    jdbc.execute("TRUNCATE audit_event");
    jdbc.update(
        "INSERT INTO audit_event (actor, action, details, happened_at)"
            + " VALUES ('system', 'DEMO_RESET', '{\"automatic\":true}', now() - ?::interval)",
        age);
  }

  private List<String> resetEvents() {
    return jdbc.queryForList(
        "SELECT actor || ' ' || (details->>'automatic') FROM audit_event"
            + " WHERE action = 'DEMO_RESET'",
        String.class);
  }

  @Test
  @Tag("R19")
  void startsAgainOnTheDatabaseOfAResetAndDoesNotResetAgain() throws Exception {
    String url = freshDatabase();

    long firstIds;
    try (var first = start(url)) {
      var firstJdbc = first.getBean(JdbcTemplate.class);
      assertThat(firstJdbc.queryForObject("SELECT count(*) FROM purchase", Integer.class))
          .isEqualTo(2000);
      firstIds = firstJdbc.queryForObject("SELECT min(id) FROM purchase", Long.class);
    }
    try (var second = start(url)) {
      var secondJdbc = second.getBean(JdbcTemplate.class);
      assertThat(secondJdbc.queryForObject("SELECT min(id) FROM purchase", Long.class))
          .as("no second reset")
          .isEqualTo(firstIds);
      assertThat(
              secondJdbc.queryForObject(
                  "SELECT count(*) FROM audit_event WHERE action = 'DEMO_RESET'", Integer.class))
          .isEqualTo(1);
      assertThat(secondJdbc.queryForObject("SELECT count(*) FROM app_user", Integer.class))
          .isEqualTo(2);
    }
  }

  private static String freshDatabase() throws Exception {
    String name = "demo_" + System.nanoTime();
    try (Connection connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE " + name);
    }
    return "jdbc:postgresql://%s:%d/%s"
        .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), name);
  }

  private static ConfigurableApplicationContext start(String url) {
    return new SpringApplicationBuilder(VatMatchApplication.class)
        .web(WebApplicationType.SERVLET)
        .run(
            "--vatmatch.demo=true",
            "--vatmatch.company.tin=" + COMPANY_TIN,
            "--vatmatch.company.name=Made Up Traders",
            "--spring.datasource.url=" + url,
            "--spring.datasource.username=" + POSTGRES.getUsername(),
            "--spring.datasource.password=" + POSTGRES.getPassword(),
            "--server.port=0",
            "--spring.main.banner-mode=off");
  }

  // ---- helpers ----

  private Answer resetAs(Session session) throws Exception {
    return api.postJson(session, "/api/demo/reset", null, "");
  }

  private void uploadTheSamples() throws Exception {
    assertThat(
            api.upload(
                    preparer,
                    "/api/months/2026-10/purchases",
                    "purchases.csv",
                    Files.readAllBytes(SAMPLES.resolve("purchases.csv")))
                .status())
        .isEqualTo(201);
    assertThat(
            api.upload(
                    preparer,
                    "/api/supplier-documents",
                    "supplier-documents.zip",
                    Files.readAllBytes(SAMPLES.resolve("supplier-documents.zip")))
                .status())
        .isEqualTo(201);
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }
}
