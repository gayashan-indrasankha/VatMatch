package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.VatMatchApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Sessions live in the database (T15, docs/design.md "Sessions"). The application is started as it
 * is started for real, without demo mode, and a second copy on the same database stands for a
 * restart.
 */
@Tag("T15")
class SessionIT extends DatabaseTestBase {

  private static final String PREPARER_HASH = hash(PREPARER_PASSWORD);
  private static final String APPROVER_HASH = hash(APPROVER_PASSWORD);

  private static String database;
  private static ConfigurableApplicationContext application;
  private static JdbcTemplate jdbc;
  private static Http http;

  @BeforeAll
  static void start() throws Exception {
    database = freshDatabase();
    application = start(database, PREPARER_HASH, false);
    jdbc = application.getBean(JdbcTemplate.class);
    http = new Http(port(application));
  }

  @AfterAll
  static void stop() {
    application.close();
  }

  @BeforeEach
  void forgetSessions() {
    jdbc.update("DELETE FROM spring_session");
    jdbc.update("UPDATE app_user SET auth_version = 0");
  }

  @Test
  void aSessionMadeByOneCopyOfTheApplicationWorksInAnother() throws Exception {
    Http.Who preparer = signInAsPreparer();

    try (var other = start(database, PREPARER_HASH, false)) {
      assertThat(me(new Http(port(other)), preparer).statusCode()).isEqualTo(200);
    }
  }

  @Test
  void aSessionHoldsTheIdAndTheVersionOfTheAccountAndNoObjectOfTheApplication() throws Exception {
    signInAsPreparer();

    Map<String, Object> held = new HashMap<>();
    for (Map<String, Object> row :
        jdbc.queryForList(
            "SELECT attribute_name, attribute_bytes FROM spring_session_attributes")) {
      byte[] bytes = (byte[]) row.get("attribute_bytes");
      assertThat(new String(bytes, StandardCharsets.ISO_8859_1))
          .doesNotContain("vatmatch")
          .doesNotContain("springframework");
      try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
        held.put((String) row.get("attribute_name"), in.readObject());
      }
    }

    Long id =
        jdbc.queryForObject("SELECT id FROM app_user WHERE username = 'preparer'", Long.class);
    assertThat(held).isEqualTo(Map.of("accountId", id, "authVersion", 0));
  }

  /** Runs code of its own while Java builds it from bytes, as a harmful class would. */
  static final class Intruder implements Serializable {
    private static final long serialVersionUID = 1;
    static boolean built;

    private void readObject(ObjectInputStream in) {
      built = true;
    }
  }

  static Stream<Serializable> otherValues() {
    return Stream.of(new Intruder(), "1", new HashMap<>(), new long[] {1}, Double.valueOf(1));
  }

  @ParameterizedTest
  @MethodSource("otherValues")
  void anythingElseThanTheTwoSimpleTypesIsRefusedAndEndsTheSession(Serializable value)
      throws Exception {
    Http.Who preparer = signInAsPreparer();
    var bytes = new ByteArrayOutputStream();
    try (var out = new ObjectOutputStream(bytes)) {
      out.writeObject(value);
    }
    // What somebody who can write to the session tables could put there.
    assertThat(
            jdbc.update(
                "UPDATE spring_session_attributes SET attribute_bytes = ?"
                    + " WHERE attribute_name = 'accountId'",
                bytes.toByteArray()))
        .isEqualTo(1);
    Intruder.built = false;

    assertThat(me(http, preparer).statusCode()).isEqualTo(401);
    assertThat(Intruder.built).as("no code of the object ran").isFalse();
    assertThat(sessions()).isZero();
  }

  @Test
  void everyRequestAnswersWithWhatTheAccountSaysNow() throws Exception {
    Http.Who preparer = signInAsPreparer();
    assertThat(me(http, preparer).body()).contains("\"displayName\":\"Preparer\"");

    jdbc.update("UPDATE app_user SET display_name = 'Renamed' WHERE username = 'preparer'");
    try {
      assertThat(me(http, preparer).body()).contains("\"displayName\":\"Renamed\"");
    } finally {
      jdbc.update("UPDATE app_user SET display_name = 'Preparer' WHERE username = 'preparer'");
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"DISABLED", "INVITED"})
  @Tag("R25")
  void anAccountThatIsNotActiveCannotSignInAndItsOpenSessionEnds(String state) throws Exception {
    Http.Who preparer = signInAsPreparer();

    jdbc.update("UPDATE app_user SET state = ? WHERE username = 'preparer'", state);
    try {
      assertThat(me(http, preparer).statusCode()).isEqualTo(401);
      assertThat(sessions()).isZero();
      String xsrf = http.anonymousToken();
      HttpResponse<String> refused =
          signIn(new Http.Who("XSRF-TOKEN=" + xsrf, xsrf), PREPARER_PASSWORD);
      assertThat(refused.statusCode()).isEqualTo(401);
      assertThat(refused.body()).contains("The username or the password is wrong.");
    } finally {
      jdbc.update("UPDATE app_user SET state = 'ACTIVE' WHERE username = 'preparer'");
    }
  }

  @Test
  void raisingTheVersionOfAnAccountEndsItsSessionsAndNobodyElses() throws Exception {
    Http.Who first = signInAsPreparer();
    Http.Who second = signInAsPreparer();
    Http.Who approver = http.signIn("approver", APPROVER_PASSWORD);

    jdbc.update("UPDATE app_user SET auth_version = auth_version + 1 WHERE username = 'preparer'");

    assertThat(me(http, first).statusCode()).isEqualTo(401);
    assertThat(me(http, second).statusCode()).isEqualTo(401);
    assertThat(me(http, approver).statusCode()).isEqualTo(200);
    assertThat(sessions()).as("the dead sessions are deleted").isEqualTo(1);
    // A sign-in afterwards holds the new version.
    assertThat(me(http, signInAsPreparer()).statusCode()).isEqualTo(200);
  }

  @Test
  void refusesASessionOlderThanTwelveHoursAlthoughItIsInUse() throws Exception {
    Http.Who preparer = signInAsPreparer();

    startedAgo(Duration.ofHours(12).minusMinutes(1));
    assertThat(me(http, preparer).statusCode()).isEqualTo(200);

    startedAgo(Duration.ofHours(12).plusMinutes(1));
    assertThat(me(http, preparer).statusCode()).isEqualTo(401);
    assertThat(sessions()).isZero();
  }

  @Test
  void aNewSignInStartsTheTwelveHoursAgain() throws Exception {
    Http.Who before = signInAsPreparer();
    startedAgo(Duration.ofHours(11));

    // The same browser signs in again, with the cookie of the old session.
    HttpResponse<String> again = signIn(before, PREPARER_PASSWORD);

    assertThat(again.statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT creation_time FROM spring_session", Long.class))
        .isGreaterThan(System.currentTimeMillis() - Duration.ofMinutes(1).toMillis());
    assertThat(me(http, before).statusCode()).isEqualTo(401);
  }

  @Test
  void endsASessionAfterThirtyIdleMinutes() throws Exception {
    Http.Who preparer = signInAsPreparer();
    assertThat(
            jdbc.queryForObject("SELECT max_inactive_interval FROM spring_session", Integer.class))
        .isEqualTo(Duration.ofMinutes(30).toSeconds());

    idleFor(Duration.ofMinutes(31));

    assertThat(me(http, preparer).statusCode()).isEqualTo(401);
  }

  @Test
  void deletesExpiredSessionsWhenSomebodySignsInAndNotBefore() throws Exception {
    signInAsPreparer();
    idleFor(Duration.ofMinutes(31));
    Http.Who visitor = new Http.Who("", "");

    me(http, visitor);
    assertThat(sessions()).isEqualTo(1);

    Http.Who approver = http.signIn("approver", APPROVER_PASSWORD);

    assertThat(sessions()).isEqualTo(1);
    assertThat(me(http, approver).statusCode()).isEqualTo(200);
  }

  @Test
  void runsNoTimerThatWouldKeepTheDatabaseAwake() {
    assertThat(
            ReflectionTestUtils.getField(
                application.getBean(JdbcIndexedSessionRepository.class), "taskScheduler"))
        .isNull();
  }

  @Test
  void makesNoSessionForAVisitorOrForAFailedSignIn() throws Exception {
    String xsrf = http.anonymousToken();
    me(http, new Http.Who("XSRF-TOKEN=" + xsrf, xsrf));
    assertThat(signIn(new Http.Who("XSRF-TOKEN=" + xsrf, xsrf), "wrong-password").statusCode())
        .isEqualTo(401);

    assertThat(sessions()).isZero();
  }

  @Test
  void signingOutDeletesTheSessionAndTheCookie() throws Exception {
    Http.Who preparer = signInAsPreparer();

    HttpResponse<String> answer = http.json("POST", "/api/logout", preparer, "");

    assertThat(answer.statusCode()).isEqualTo(204);
    assertThat(sessions()).isZero();
    assertThat(answer.headers().allValues("set-cookie"))
        .anyMatch(c -> c.startsWith("SESSION=;") && c.contains("Max-Age=0"));
    assertThat(me(http, preparer).statusCode()).isEqualTo(401);
  }

  @Test
  void aNewPasswordInTheSettingsEndsTheSessionsOfThatAccount() throws Exception {
    String own = freshDatabase();
    List<Http.Who> signedIn = new ArrayList<>();
    try (var before = start(own, PREPARER_HASH, false)) {
      Http first = new Http(port(before));
      signedIn.add(first.signIn("preparer", PREPARER_PASSWORD));
      signedIn.add(first.signIn("approver", APPROVER_PASSWORD));
    }

    try (var after = start(own, hash("another-made-up-password"), false)) {
      Http second = new Http(port(after));
      assertThat(me(second, signedIn.get(0)).statusCode()).isEqualTo(401);
      assertThat(me(second, signedIn.get(1)).statusCode()).isEqualTo(200);
    }
  }

  @Test
  void aSessionDoesNotOutliveAChangeOfTheMode() throws Exception {
    String own = freshDatabase();
    Http.Who preparer;
    try (var before = start(own, PREPARER_HASH, false)) {
      preparer = new Http(port(before)).signIn("preparer", PREPARER_PASSWORD);
    }

    // In demo mode only the demo accounts exist, also for a session that is already there.
    try (var demo = start(own, PREPARER_HASH, true)) {
      assertThat(me(new Http(port(demo)), preparer).statusCode()).isEqualTo(401);
    }
  }

  private static Http.Who signInAsPreparer() throws Exception {
    return http.signIn("preparer", PREPARER_PASSWORD);
  }

  /** A sign-in that sends the cookies of {@code who}. */
  private static HttpResponse<String> signIn(Http.Who who, String password) throws Exception {
    return http.json(
        "POST",
        "/api/login",
        who,
        "{\"username\":\"preparer\",\"password\":\"%s\"}".formatted(password));
  }

  private static HttpResponse<String> me(Http server, Http.Who who) throws Exception {
    return server.send("GET", "/api/me", who.cookies(), null, null, null);
  }

  private static int sessions() {
    return jdbc.queryForObject("SELECT count(*) FROM spring_session", Integer.class);
  }

  /** Moves the sign-in of every session into the past. They were last used just now. */
  private static void startedAgo(Duration age) {
    long now = System.currentTimeMillis();
    jdbc.update(
        "UPDATE spring_session SET creation_time = ?, last_access_time = ?, expiry_time = ?",
        now - age.toMillis(),
        now,
        now + Duration.ofMinutes(30).toMillis());
  }

  /** Moves the last use of every session into the past, as if nobody had touched it since. */
  private static void idleFor(Duration idle) {
    long last = System.currentTimeMillis() - idle.toMillis();
    jdbc.update(
        "UPDATE spring_session SET last_access_time = ?, expiry_time = ?",
        last,
        last + Duration.ofMinutes(30).toMillis());
  }

  private static String hash(String password) {
    return new BCryptPasswordEncoder().encode(password);
  }

  private static String freshDatabase() throws Exception {
    String name = "session_" + System.nanoTime();
    try (var connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE " + name);
    }
    return "jdbc:postgresql://%s:%d/%s"
        .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), name);
  }

  private static ConfigurableApplicationContext start(
      String url, String preparerHash, boolean demo) {
    return new SpringApplicationBuilder(VatMatchApplication.class)
        .web(WebApplicationType.SERVLET)
        .run(
            "--vatmatch.demo=" + demo,
            "--vatmatch.company.tin=" + COMPANY_TIN,
            "--vatmatch.company.name=Made Up Traders",
            "--vatmatch.preparer.hash=" + preparerHash,
            "--vatmatch.approver.hash=" + APPROVER_HASH,
            "--spring.datasource.url=" + url,
            "--spring.datasource.username=" + POSTGRES.getUsername(),
            "--spring.datasource.password=" + POSTGRES.getPassword(),
            "--server.port=0",
            "--spring.main.banner-mode=off");
  }

  private static int port(ConfigurableApplicationContext context) {
    return context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
  }
}
