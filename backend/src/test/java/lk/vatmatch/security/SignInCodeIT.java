package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lk.vatmatch.common.DemoAccounts;
import lk.vatmatch.support.CompanyLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The password and then the code (R23, T23, T24). Demo mode is on, so that both kinds of account
 * can sign in: a demo account, whose code is in the answer, and a person, whose code arrives by
 * email.
 */
@SpringBootTest(properties = {"vatmatch.demo=true", "vatmatch.mail.from=vatmatch@vatmatch.example"})
@AutoConfigureMockMvc
@Tag("R23")
@Tag("T24")
class SignInCodeIT extends SignInTestBase {

  private static final String EMAIL = "sunil@people.example";
  private static final String DEMO_EMAIL = DemoAccounts.PREPARER.email();
  private static final String DEMO_PASSWORD = DemoAccounts.PREPARER.password();
  private static final Pattern SIX_DIGITS = Pattern.compile("\\b[0-9]{6}\\b");

  @DynamicPropertySource
  static void mailServer(DynamicPropertyRegistry registry) {
    registry.add("spring.mail.host", Mailbox::host);
    registry.add("spring.mail.port", Mailbox::port);
  }

  private long sunil;

  @BeforeEach
  void aPersonAndAnEmptyMailbox() throws Exception {
    Mailbox.empty();
    sunil = person("sunil");
  }

  /** A pending sign-in of the demo preparer, whose code the test can read from the answer. */
  private record Pending(Cookie cookie, String code) {}

  private Pending startAsDemo() throws Exception {
    var answer = signIn(DEMO_EMAIL, DEMO_PASSWORD, HERE);
    assertThat(outcome(answer)).isEqualTo("202");
    return new Pending(cookieOf(answer), field(answer, "demoCode"));
  }

  /** A pending sign-in of the person, with the code from the email. */
  private Pending startAsPerson() throws Exception {
    Mailbox.empty();
    var answer = signIn(EMAIL, PASSWORD, HERE);
    assertThat(outcome(answer)).isEqualTo("202");
    return new Pending(cookieOf(answer), mailedCode());
  }

  private static Cookie cookieOf(MockHttpServletResponse answer) {
    return answer.getCookie("VATMATCH_SIGN_IN");
  }

  private static String mailedCode() throws Exception {
    await().atMost(Duration.ofSeconds(20)).until(() -> Mailbox.recipients().size() == 1);
    Matcher code = SIX_DIGITS.matcher(Mailbox.newestText());
    assertThat(code.find()).isTrue();
    return code.group();
  }

  private static String wrong(String code) {
    return "%06d".formatted((Integer.parseInt(code) + 1) % 1_000_000);
  }

  private int sessionsOf(Cookie session) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM spring_session WHERE session_id = ?",
        Integer.class,
        new String(Base64.getDecoder().decode(session.getValue()), StandardCharsets.UTF_8));
  }

  @Test
  void thePasswordAloneOpensNothing() throws Exception {
    var answer = signIn(EMAIL, PASSWORD, HERE);

    assertThat(outcome(answer)).isEqualTo("202");
    assertThat(answer.getCookie("SESSION")).isNull();
    assertThat(answer.getHeader("Set-Cookie"))
        .startsWith("VATMATCH_SIGN_IN=")
        .contains("HttpOnly")
        .contains("Secure")
        .contains("SameSite=Strict")
        .contains("Path=/api/sign-in");
    String value = cookieOf(answer).getValue();
    assertThat(Base64.getUrlDecoder().decode(value)).hasSize(32);
    for (Cookie tried : List.of(cookieOf(answer), new Cookie("SESSION", value))) {
      assertThat(mvc.perform(get("/api/me").cookie(tried)).andReturn().getResponse().getStatus())
          .isEqualTo(401);
      assertThat(
              mvc.perform(get("/api/months").cookie(tried)).andReturn().getResponse().getStatus())
          .isEqualTo(401);
    }
  }

  @Test
  void aPersonGetsTheCodeByEmailAndSignsInWithIt() throws Exception {
    var answer = signIn("SUNIL@People.Example", PASSWORD, HERE);

    assertThat(field(answer, "sentTo")).isEqualTo("s***@people.example");
    assertThat(field(answer, "resendAfterSeconds")).isEqualTo("30");
    assertThat(json.readTree(answer.getContentAsString()).path("demoCode").isNull()).isTrue();
    String code = mailedCode();
    assertThat(answer.getContentAsString()).doesNotContain(code);
    assertThat(Mailbox.recipients()).containsExactly(EMAIL);
    assertThat(Mailbox.newestText())
        .contains("10 minutes")
        // For everybody, and so before the words for somebody who did not ask for the code.
        .containsSubsequence("Do not give the code to anyone.", "If you did not try to sign in");

    // Only hashes are saved: of the cookie value, and of the cookie value with the code.
    String value = cookieOf(answer).getValue();
    var row = jdbc.queryForMap("SELECT token_hash, code_hash FROM pending_sign_in");
    assertThat((byte[]) row.get("token_hash")).isEqualTo(sha256(value));
    assertThat((byte[]) row.get("code_hash")).isEqualTo(sha256(value + code));

    var signedIn = typeCode(cookieOf(answer), code, HERE);

    assertThat(outcome(signedIn)).isEqualTo("200");
    assertThat(field(signedIn, "username")).isEqualTo("sunil");
    assertThat(field(signedIn, "role")).isEqualTo("ADMIN");
    // The first cookie of this name deletes the old token, and a later one has the new token.
    assertThat(signedIn.getCookies())
        .anyMatch(c -> c.getName().equals("XSRF-TOKEN") && !c.getValue().isEmpty());
    assertThat(signedIn.getCookie("VATMATCH_SIGN_IN").getMaxAge()).isZero();
    var me =
        mvc.perform(get("/api/me").cookie(signedIn.getCookie("SESSION"))).andReturn().getResponse();
    assertThat(field(me, "username")).isEqualTo("sunil");
    assertThat(
            jdbc.queryForList(
                "SELECT kind || ' ' || user_id || ' ' || network_address FROM access_event",
                String.class))
        .containsExactly("SIGNED_IN " + sunil + " " + HERE);
    assertThat(counted("WRONG_CODE")).isZero();
  }

  @Test
  void aDemoAccountGetsItsCodeInTheAnswerAndNoEmail() throws Exception {
    Pending demo = startAsDemo();
    assertThat(demo.code()).matches("[0-9]{6}");
    assertThat(outcome(typeCode(demo.cookie(), demo.code(), HERE))).isEqualTo("200");

    // The email of a person who signs in afterwards arrives, so one for the demo would have too.
    assertThat(outcome(signIn(EMAIL, PASSWORD, HERE))).isEqualTo("202");
    await().atMost(Duration.ofSeconds(20)).until(() -> Mailbox.recipients().contains(EMAIL));
    assertThat(Mailbox.recipients()).containsExactly(EMAIL);
  }

  @Test
  @Tag("R19")
  void infoNamesTheAddressesOfTheDemoAccounts() throws Exception {
    var info = mvc.perform(get("/api/info")).andReturn().getResponse().getContentAsString();

    assertThat(info).contains(DemoAccounts.PREPARER.email(), DemoAccounts.APPROVER.email());
  }

  @Test
  void aCodeWorksOnce() throws Exception {
    Pending pending = startAsDemo();
    assertThat(outcome(typeCode(pending.cookie(), pending.code(), HERE))).isEqualTo("200");

    assertThat(outcome(typeCode(pending.cookie(), pending.code(), HERE)))
        .isEqualTo("401 SIGN_IN_OVER");
  }

  @Test
  void aCodeWorksForTenMinutes() throws Exception {
    Pending inTime = startAsDemo();
    time().move(Duration.ofMinutes(10).minusSeconds(1));
    assertThat(outcome(typeCode(inTime.cookie(), inTime.code(), HERE))).isEqualTo("200");

    Pending late = startAsDemo();
    time().move(Duration.ofMinutes(10));
    assertThat(outcome(typeCode(late.cookie(), late.code(), HERE))).isEqualTo("401 SIGN_IN_OVER");
    assertThat(outcome(resend(late.cookie(), HERE))).isEqualTo("401 SIGN_IN_OVER");
  }

  @Test
  void aCodeHasFiveTries() throws Exception {
    Pending pending = startAsPerson();
    for (int i = 0; i < 4; i++) {
      assertThat(outcome(typeCode(pending.cookie(), wrong(pending.code()), HERE)))
          .isEqualTo("401 WRONG_CODE");
    }
    assertThat(outcome(typeCode(pending.cookie(), wrong(pending.code()), HERE)))
        .isEqualTo("401 NO_TRIES_LEFT");

    assertThat(outcome(typeCode(pending.cookie(), pending.code(), HERE)))
        .isEqualTo("401 NO_TRIES_LEFT");
    time().move(Duration.ofSeconds(30));
    assertThat(outcome(resend(pending.cookie(), HERE))).isEqualTo("401 NO_TRIES_LEFT");

    assertThat(counted("WRONG_CODE")).isEqualTo(5);
    assertThat(jdbc.queryForList("SELECT kind || ' ' || user_id FROM access_event", String.class))
        .hasSize(5)
        .containsOnly("SIGN_IN_FAILED " + sunil);
  }

  @Test
  void aBodyThatIsNoCodeUsesUpNoTry() throws Exception {
    Pending pending = startAsDemo();

    for (String body : new String[] {"12345", "1234567", "abcdef", ""}) {
      assertThat(outcome(typeCode(pending.cookie(), body, HERE))).isEqualTo("400 INVALID_REQUEST");
    }

    assertThat(jdbc.queryForObject("SELECT tries FROM pending_sign_in", Integer.class)).isZero();
  }

  @Test
  void withoutTheCookieThereIsNoSignInToFinish() throws Exception {
    startAsDemo();

    assertThat(outcome(send("/api/sign-in/code", body("code", "123456"), HERE)))
        .isEqualTo("401 SIGN_IN_OVER");
    assertThat(outcome(send("/api/sign-in/resend", null, HERE))).isEqualTo("401 SIGN_IN_OVER");
    assertThat(outcome(typeCode(new Cookie("VATMATCH_SIGN_IN", "made-up"), "123456", HERE)))
        .isEqualTo("401 SIGN_IN_OVER");
  }

  @Test
  void twentyRequestsWithTheRightCodeAtTheSameMomentMakeOneSession() throws Exception {
    Pending pending = startAsPerson();
    int sessionsBefore = jdbc.queryForObject("SELECT count(*) FROM spring_session", Integer.class);
    List<CompletableFuture<MockHttpServletResponse>> answers = new ArrayList<>();

    try (Connection held = lockTheAccount()) {
      for (int i = 0; i < 20; i++) {
        answers.add(CompanyLock.async(() -> typeCode(pending.cookie(), pending.code(), HERE)));
      }
      // Five have a try and wait for the account. The others are answered without it.
      await()
          .atMost(Duration.ofSeconds(30))
          .until(() -> waitingForTheAccount() == 5 && done(answers) == 15);
      held.rollback();
    }

    List<String> outcomes = answers.stream().map(answer -> outcome(answer.join())).toList();
    assertThat(outcomes).filteredOn("200"::equals).hasSize(1);
    assertThat(outcomes).filteredOn("401 SIGN_IN_OVER"::equals).hasSize(4);
    assertThat(outcomes).filteredOn("401 NO_TRIES_LEFT"::equals).hasSize(15);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM spring_session", Integer.class))
        .isEqualTo(sessionsBefore + 1);
    // Nobody typed a wrong code.
    assertThat(counted("WRONG_CODE")).isZero();
  }

  @Test
  @Tag("T26")
  void notAfterTheAccountWasDisabledInBetween() throws Exception {
    Pending pending = startAsPerson();
    jdbc.update("UPDATE app_user SET state = 'DISABLED' WHERE id = ?", sunil);

    assertThat(outcome(typeCode(pending.cookie(), pending.code(), HERE)))
        .isEqualTo("401 SIGN_IN_OVER");
    time().move(Duration.ofSeconds(30));
    assertThat(outcome(resend(pending.cookie(), HERE))).isEqualTo("401 SIGN_IN_OVER");
  }

  @Test
  @Tag("T26")
  void notAfterTheVersionOfTheAccountWasRaisedInBetween() throws Exception {
    Pending pending = startAsPerson();
    jdbc.update("UPDATE app_user SET auth_version = auth_version + 1 WHERE id = ?", sunil);

    assertThat(outcome(typeCode(pending.cookie(), pending.code(), HERE)))
        .isEqualTo("401 SIGN_IN_OVER");
  }

  @Test
  @Tag("T26")
  void notWhenTheAccountIsBeingDisabledWhileTheCodeArrives() throws Exception {
    Pending pending = startAsPerson();
    CompletableFuture<MockHttpServletResponse> answer;

    try (Connection disabling = lockTheAccount();
        Statement statement = disabling.createStatement()) {
      statement.execute("UPDATE app_user SET state = 'DISABLED' WHERE id = " + sunil);
      answer = CompanyLock.async(() -> typeCode(pending.cookie(), pending.code(), HERE));
      // Either it waits for the account, or it did not ask for its lock and is done already.
      await()
          .atMost(Duration.ofSeconds(30))
          .until(() -> waitingForTheAccount() == 1 || answer.isDone());
      disabling.commit();
    }

    assertThat(outcome(answer.join())).isEqualTo("401 SIGN_IN_OVER");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM access_event", Integer.class)).isZero();
  }

  @Test
  void aNewCodeReplacesTheOldOneAfterThirtySeconds() throws Exception {
    Pending pending = startAsPerson();
    time().move(Duration.ofSeconds(29));

    var tooSoon = resend(pending.cookie(), HERE);

    assertThat(outcome(tooSoon)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    assertThat(tooSoon.getHeader("Retry-After")).isEqualTo("1");

    time().move(Duration.ofSeconds(1));
    Mailbox.empty();
    var again = resend(pending.cookie(), HERE);
    assertThat(outcome(again)).isEqualTo("202");
    assertThat(field(again, "sentTo")).isEqualTo("s***@people.example");
    String second = mailedCode();

    // Two codes are the same once in a million times.
    if (!second.equals(pending.code())) {
      assertThat(outcome(typeCode(pending.cookie(), pending.code(), HERE)))
          .isEqualTo("401 WRONG_CODE");
    }
    assertThat(outcome(typeCode(pending.cookie(), second, HERE))).isEqualTo("200");
  }

  @Test
  void aCodeCanBeSentAgainThreeTimesWithTenNewMinutesAndNoNewTries() throws Exception {
    Pending pending = startAsDemo();
    assertThat(outcome(typeCode(pending.cookie(), wrong(pending.code()), HERE)))
        .isEqualTo("401 WRONG_CODE");

    String code = null;
    for (int i = 0; i < 3; i++) {
      time().move(Duration.ofMinutes(9));
      var again = resend(pending.cookie(), HERE);
      assertThat(outcome(again)).isEqualTo("202");
      code = field(again, "demoCode");
    }
    time().move(Duration.ofMinutes(1));

    var fourth = resend(pending.cookie(), HERE);

    assertThat(outcome(fourth)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    // Until this sign-in ends, nine minutes from now.
    assertThat(fourth.getHeader("Retry-After")).isEqualTo("540");
    assertThat(jdbc.queryForObject("SELECT tries FROM pending_sign_in", Integer.class))
        .isEqualTo(1);
    assertThat(outcome(typeCode(pending.cookie(), code, HERE))).isEqualTo("200");
  }

  /** So somebody else who has the password cannot cancel the sign-in of the owner. */
  @Test
  void aNewSignInDoesNotEndAnOlderOne() throws Exception {
    Pending first = startAsDemo();
    Pending second = startAsDemo();

    assertThat(outcome(typeCode(first.cookie(), first.code(), HERE))).isEqualTo("200");
    assertThat(outcome(typeCode(second.cookie(), second.code(), HERE))).isEqualTo("200");
  }

  @Test
  void rowsWhoseTimeIsOverAreDeletedWhenSomebodyStartsASignIn() throws Exception {
    startAsDemo();
    time().move(Duration.ofMinutes(10));

    startAsDemo();

    assertThat(jdbc.queryForObject("SELECT count(*) FROM pending_sign_in", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void aSessionThatTheBrowserHadBeforeEndsAtTheNewSignIn() throws Exception {
    Pending first = startAsDemo();
    Cookie before = typeCode(first.cookie(), first.code(), HERE).getCookie("SESSION");
    Pending second = startAsDemo();

    var again =
        send("/api/sign-in/code", body("code", second.code()), HERE, second.cookie(), before);

    assertThat(outcome(again)).isEqualTo("200");
    assertThat(sessionsOf(before)).isZero();
    assertThat(sessionsOf(again.getCookie("SESSION"))).isEqualTo(1);
  }

  /** The two limits for one account from everywhere are not for the public accounts. */
  @Test
  @Tag("R26")
  void theLimitsForOneAccountDoNotCountForADemoAccount() throws Exception {
    for (int i = 0; i < 12; i++) {
      Pending pending = startAsDemo();
      for (int t = 0; t < 3; t++) {
        assertThat(outcome(typeCode(pending.cookie(), wrong(pending.code()), HERE)))
            .isEqualTo("401 WRONG_CODE");
      }
    }

    assertThat(counted("CODE_SENT")).isZero();
    assertThat(counted("WRONG_CODE")).isZero();
    assertThat(outcome(signIn(DEMO_EMAIL, DEMO_PASSWORD, HERE))).isEqualTo("202");
  }

  /** Also when a person's account is named like a demo account, it needs a code. */
  @Test
  void theOldSignInRefusesAPersonsAccountThatHasTheNameOfADemoAccount() throws Exception {
    jdbc.update(
        "UPDATE app_user SET demo = false, email = 'made.by.a.person@vatmatch.example'"
            + " WHERE username = 'demo-preparer'");
    try {
      assertThat(outcome(login("demo-preparer", DEMO_PASSWORD, HERE)))
          .isEqualTo("401 NOT_SIGNED_IN");
    } finally {
      jdbc.update(
          "UPDATE app_user SET demo = true, email = ? WHERE username = 'demo-preparer'",
          DEMO_EMAIL);
    }
  }

  /** A connection of the test that holds the row of the person, as disabling them would. */
  private Connection lockTheAccount() throws Exception {
    Connection connection =
        DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    connection.setAutoCommit(false);
    connection
        .createStatement()
        .execute("SELECT 1 FROM app_user WHERE id = " + sunil + " FOR NO KEY UPDATE");
    return connection;
  }

  private int waitingForTheAccount() {
    return jdbc.queryForObject(
        "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
            + " AND query LIKE '%FROM app_user WHERE id = %FOR NO KEY UPDATE'",
        Integer.class);
  }

  private static long done(List<? extends CompletableFuture<?>> answers) {
    return answers.stream().filter(CompletableFuture::isDone).count();
  }

  private static byte[] sha256(String text) throws Exception {
    return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
  }
}
