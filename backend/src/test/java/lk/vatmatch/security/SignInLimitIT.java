package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.http.Cookie;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import lk.vatmatch.mail.Mail;
import lk.vatmatch.review.StatementLog;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * The limits of docs/design.md "Accounts and sign-in" (R26, T23). Demo mode is off, and a mail
 * server is set although nothing listens there, so that a person with an address can sign in.
 */
@SpringBootTest(
    properties = {
      "vatmatch.demo=false",
      "vatmatch.limits.sign-ins-per-network=50",
      "spring.mail.host=localhost",
      "spring.mail.port=1",
      "vatmatch.mail.from=vatmatch@vatmatch.example"
    })
@AutoConfigureMockMvc
@Import(StatementLog.class)
@Tag("R26")
@Tag("T23")
class SignInLimitIT extends SignInTestBase {

  private static final String WRONG = "not-the-password";
  private static final String EMAIL = "ruwan@people.example";

  @Autowired StatementLog statements;
  @Autowired DataSource dataSource;
  @Autowired AttemptCounts counts;
  @Autowired PendingSignIns pending;
  @Autowired AccessEvents events;
  @MockitoSpyBean PasswordEncoder comparing;
  @MockitoSpyBean Mail mail;

  private static final ExecutorService THREADS = Executors.newFixedThreadPool(50);

  @AfterAll
  static void stopTheThreads() {
    THREADS.shutdownNow();
  }

  @Test
  void theOldSignInRefusesTheSixthWrongPasswordForOneNameFromOneNetwork() throws Exception {
    for (int i = 0; i < 5; i++) {
      assertThat(outcome(login("preparer", WRONG, HERE))).isEqualTo("401 NOT_SIGNED_IN");
    }

    var refused = login("preparer", PREPARER_PASSWORD, HERE);

    assertThat(outcome(refused)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    // The clock stands one minute after the start of a window of 15.
    assertThat(refused.getHeader("Retry-After")).isEqualTo("840");
    // The refused request compared nothing, so it is not counted.
    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isEqualTo(5);
    assertThat(counted("WRONG_PASSWORD_FROM_NETWORK")).isEqualTo(5);
    // A stranger keeps nobody else out: the owner signs in from another network.
    assertThat(outcome(login("preparer", PREPARER_PASSWORD, ELSEWHERE))).isEqualTo("200");

    time().move(Duration.ofMinutes(14));
    assertThat(outcome(login("preparer", PREPARER_PASSWORD, HERE))).isEqualTo("200");
  }

  @Test
  void theOldSignInRefusesTheThirtyFirstWrongPasswordFromOneNetwork() throws Exception {
    for (int i = 0; i < 30; i++) {
      assertThat(outcome(login("nobody-" + i, WRONG, HERE))).isEqualTo("401 NOT_SIGNED_IN");
    }

    var refused = login("approver", APPROVER_PASSWORD, HERE);

    assertThat(outcome(refused)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    assertThat(refused.getHeader("Retry-After")).isEqualTo("840");
    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isEqualTo(30);
    assertThat(outcome(login("approver", APPROVER_PASSWORD, ELSEWHERE))).isEqualTo("200");
  }

  @Test
  void aRightPasswordIsNotCounted() throws Exception {
    for (int i = 0; i < 8; i++) {
      assertThat(outcome(login("preparer", PREPARER_PASSWORD, HERE))).isEqualTo("200");
    }

    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isZero();
    assertThat(counted("WRONG_PASSWORD_FROM_NETWORK")).isZero();
  }

  @Test
  void aPasswordOfMoreThan72BytesIsRefusedBeforeAnythingIsCounted() throws Exception {
    // 37 characters, and 74 bytes in UTF-8.
    String tooLong = "é".repeat(37);

    assertThat(outcome(login("preparer", tooLong, HERE))).isEqualTo("400 INVALID_REQUEST");

    assertThat(counted("WRONG_PASSWORD_FROM_NETWORK")).isZero();
  }

  /** R23: the old sign-in opens only the accounts that the settings made. */
  @Test
  @Tag("R23")
  void theOldSignInRefusesAPersonsAccountThatHasTheNameOfASettingAccount() throws Exception {
    jdbc.update(
        "UPDATE app_user SET email = 'made.by.a.person@vatmatch.example'"
            + " WHERE username = 'preparer'");
    try {
      assertThat(outcome(login("preparer", PREPARER_PASSWORD, HERE)))
          .isEqualTo("401 NOT_SIGNED_IN");
    } finally {
      jdbc.update("UPDATE app_user SET email = NULL WHERE username = 'preparer'");
    }
  }

  // ---- POST /api/sign-in ----

  @Test
  @Tag("T25")
  void everyFailedFirstStepHasTheSameAnswerTheSameStatementsAndOneComparison() throws Exception {
    person("ruwan");
    person("invited");
    person("disabled");
    person("visitor");
    jdbc.update(
        "UPDATE app_user SET state = 'INVITED', password_hash = NULL WHERE username = 'invited'");
    jdbc.update("UPDATE app_user SET state = 'DISABLED' WHERE username = 'disabled'");
    // A demo account on a copy that is not in demo mode.
    jdbc.update("UPDATE app_user SET demo = true WHERE username = 'visitor'");
    List<String[]> failures =
        List.of(
            new String[] {"nobody@people.example", PASSWORD},
            new String[] {EMAIL, WRONG},
            new String[] {"invited@people.example", PASSWORD},
            new String[] {"disabled@people.example", PASSWORD},
            new String[] {"visitor@people.example", PASSWORD});
    List<String> answers = new ArrayList<>();
    List<List<String>> ran = new ArrayList<>();

    for (String[] typed : failures) {
      clearInvocations(comparing);
      statements.clear();

      var answer = signIn(typed[0], typed[1], HERE);

      ran.add(List.copyOf(statements.statements()));
      answers.add(answer.getStatus() + " " + answer.getContentAsString());
      assertThat(answer.getCookie("VATMATCH_SIGN_IN")).isNull();
      var hash = ArgumentCaptor.forClass(String.class);
      verify(comparing).matches(any(), hash.capture());
      assertThat(hash.getValue()).as(typed[0]).startsWith("$2a$10$");
    }

    assertThat(answers).allMatch(a -> a.startsWith("401 ") && a.contains("NOT_SIGNED_IN"));
    assertThat(answers).containsOnly(answers.getFirst());
    assertThat(ran.getFirst()).isNotEmpty();
    assertThat(ran).containsOnly(ran.getFirst());
    // A right password that opens nothing stays counted like a wrong one.
    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isEqualTo(5);
    assertThat(counted("WRONG_PASSWORD_FROM_NETWORK")).isEqualTo(5);
    verify(mail, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void refusesTheSixthWrongPasswordForOneAddressWhateverItsCapitals() throws Exception {
    person("ruwan");
    for (String typed :
        List.of(EMAIL, "RUWAN@people.example", EMAIL, "Ruwan@People.Example", EMAIL)) {
      assertThat(outcome(signIn(typed, WRONG, HERE))).isEqualTo("401 NOT_SIGNED_IN");
    }

    var refused = signIn("rUwAn@people.example", PASSWORD, HERE);

    assertThat(outcome(refused)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    assertThat(refused.getHeader("Retry-After")).isEqualTo("840");
    // A stranger keeps nobody else out.
    assertThat(outcome(signIn(EMAIL, PASSWORD, ELSEWHERE))).isEqualTo("202");
  }

  @Test
  void refusesTheThirtyFirstWrongPasswordFromOneNetwork() throws Exception {
    person("ruwan");
    for (int i = 0; i < 30; i++) {
      assertThat(outcome(signIn("nobody-" + i + "@people.example", WRONG, HERE)))
          .isEqualTo("401 NOT_SIGNED_IN");
    }

    assertThat(outcome(signIn(EMAIL, PASSWORD, HERE))).isEqualTo("429 TOO_MANY_ATTEMPTS");
    assertThat(outcome(signIn(EMAIL, PASSWORD, ELSEWHERE))).isEqualTo("202");
  }

  /** An IPv6 subscriber has many addresses, so the first 64 bits are the network. */
  @Test
  void countsAnIpv6NetworkAndNotOneOfItsAddresses() throws Exception {
    person("ruwan");
    for (int i = 1; i <= 5; i++) {
      signIn(EMAIL, WRONG, "2001:db8:1:2::" + i);
    }

    assertThat(outcome(signIn(EMAIL, PASSWORD, "2001:db8:1:2:ffff::9")))
        .isEqualTo("429 TOO_MANY_ATTEMPTS");
    assertThat(outcome(signIn(EMAIL, PASSWORD, "2001:db8:1:3::1"))).isEqualTo("202");
  }

  /** The number of the test settings is 50. */
  @Test
  void refusesASignInAfterTheNumberThatOneNetworkMayStart() throws Exception {
    person("ruwan");
    for (int i = 0; i < 49; i++) {
      counts.add(AttemptCounts.Kind.SIGN_IN_STARTED, HERE);
    }
    assertThat(outcome(signIn(EMAIL, PASSWORD, HERE))).isEqualTo("202");

    var refused = signIn(EMAIL, PASSWORD, HERE);

    assertThat(outcome(refused)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    assertThat(refused.getHeader("Retry-After")).isEqualTo("840");
    assertThat(counted("SIGN_IN_STARTED")).isEqualTo(51);
    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isZero();
    assertThat(outcome(signIn(EMAIL, PASSWORD, ELSEWHERE))).isEqualTo("202");
  }

  @Test
  void sendsTenCodesInAnHourToOneAccount() throws Exception {
    person("ruwan");
    Pending first = start(network(0));
    for (int i = 1; i < 10; i++) {
      assertThat(outcome(signIn(EMAIL, PASSWORD, network(i)))).isEqualTo("202");
    }
    clearInvocations(mail);

    var refused = signIn(EMAIL, PASSWORD, HERE);

    assertThat(outcome(refused)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    // The window of an hour began one minute ago.
    assertThat(refused.getHeader("Retry-After")).isEqualTo("3540");
    // It compared a right password, so that one is not counted as wrong.
    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isZero();
    assertThat(counted("WRONG_PASSWORD_FROM_NETWORK")).isZero();
    // A wrong password says nothing about the account.
    assertThat(outcome(signIn(EMAIL, WRONG, HERE))).isEqualTo("401 NOT_SIGNED_IN");

    time().move(Duration.ofSeconds(30));
    assertThat(outcome(resend(first.cookie(), HERE))).isEqualTo("429 TOO_MANY_ATTEMPTS");
    verify(mail, never()).send(anyString(), anyString(), anyString());
    assertThat(jdbc.queryForObject("SELECT count(*) FROM pending_sign_in", Integer.class))
        .isEqualTo(10);
    // The refused new code did not replace the old one.
    assertThat(outcome(typeCode(first.cookie(), first.code(), HERE))).isEqualTo("200");

    time().move(Duration.ofHours(1));
    assertThat(outcome(signIn(EMAIL, PASSWORD, HERE))).isEqualTo("202");
  }

  @Test
  void refusesAnAccountAfterThirtyWrongCodesInADay() throws Exception {
    person("ruwan");
    Pending older = start(network(0));
    for (int i = 1; i <= 6; i++) {
      Pending pending = start(network(i));
      for (int t = 0; t < 5; t++) {
        assertThat(typeCode(pending.cookie(), wrong(pending.code()), HERE).getStatus())
            .isEqualTo(401);
      }
    }
    assertThat(counted("WRONG_CODE")).isEqualTo(30);
    clearInvocations(mail);

    var refused = signIn(EMAIL, PASSWORD, HERE);

    assertThat(outcome(refused)).isEqualTo("429 TOO_MANY_ATTEMPTS");
    long day = Duration.ofDays(1).toSeconds();
    assertThat(refused.getHeader("Retry-After"))
        .isEqualTo(Long.toString(day - time().instant().getEpochSecond() % day));
    assertThat(outcome(typeCode(older.cookie(), older.code(), HERE)))
        .isEqualTo("429 TOO_MANY_ATTEMPTS");
    time().move(Duration.ofSeconds(30));
    assertThat(outcome(resend(older.cookie(), HERE))).isEqualTo("429 TOO_MANY_ATTEMPTS");
    verify(mail, never()).send(anyString(), anyString(), anyString());
    assertThat(counted("WRONG_CODE")).isEqualTo(30);
    assertThat(outcome(signIn(EMAIL, WRONG, HERE))).isEqualTo("401 NOT_SIGNED_IN");
  }

  // ---- requests that arrive together ----

  @Test
  void ofFiftyWrongPasswordsForOneAddressOnlyFiveAreCompared() throws Exception {
    person("ruwan");

    List<String> outcomes = togetherWhileNothingIsCompared(5, i -> () -> post(EMAIL, WRONG, HERE));

    assertThat(outcomes).filteredOn("401 NOT_SIGNED_IN"::equals).hasSize(5);
    assertThat(outcomes).filteredOn("429 TOO_MANY_ATTEMPTS"::equals).hasSize(45);
  }

  @Test
  void ofFiftyWrongPasswordsFromOneNetworkOnlyThirtyAreCompared() throws Exception {
    List<String> outcomes =
        togetherWhileNothingIsCompared(
            30, i -> () -> post("nobody-" + i + "@people.example", WRONG, HERE));

    assertThat(outcomes).filteredOn("401 NOT_SIGNED_IN"::equals).hasSize(30);
    assertThat(outcomes).filteredOn("429 TOO_MANY_ATTEMPTS"::equals).hasSize(20);
  }

  /** Right passwords that arrive together may be refused, but they do not lock their owner out. */
  @Test
  void rightPasswordsThatArriveTogetherLeaveNothingCountedAsWrong() throws Exception {
    person("ruwan");

    List<String> outcomes =
        togetherWhileNothingIsCompared(5, i -> () -> post(EMAIL, PASSWORD, HERE));

    assertThat(outcomes).filteredOn("202"::equals).hasSize(5);
    assertThat(outcomes).filteredOn("429 TOO_MANY_ATTEMPTS"::equals).hasSize(45);
    assertThat(counted("WRONG_PASSWORD_FOR_ADDRESS")).isZero();
    assertThat(counted("WRONG_PASSWORD_FROM_NETWORK")).isZero();
    // The fifty have used up the started sign-ins of these settings, which is another limit.
    jdbc.update("DELETE FROM attempt_count WHERE kind = 'SIGN_IN_STARTED'");
    assertThat(outcome(signIn(EMAIL, PASSWORD, HERE))).isEqualTo("202");
  }

  @Test
  void ofFiftySignInsThatArriveTogetherNoMoreStartThanTheNetworkHasLeft() throws Exception {
    person("ruwan");
    for (int i = 0; i < 45; i++) {
      counts.add(AttemptCounts.Kind.SIGN_IN_STARTED, HERE);
    }

    List<String> outcomes = together(i -> () -> post(EMAIL, PASSWORD, HERE));

    assertThat(outcomes).filteredOn("202"::equals).hasSize(5);
    assertThat(outcomes).filteredOn("429 TOO_MANY_ATTEMPTS"::equals).hasSize(45);
  }

  @Test
  void ofFiftyRightPasswordsFromFiftyNetworksTenGetACode() throws Exception {
    person("ruwan");

    List<String> outcomes = together(i -> () -> post(EMAIL, PASSWORD, network(i)));

    assertThat(outcomes).filteredOn("202"::equals).hasSize(10);
    assertThat(outcomes).filteredOn("429 TOO_MANY_ATTEMPTS"::equals).hasSize(40);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM pending_sign_in", Integer.class))
        .isEqualTo(10);
  }

  @Test
  void ofFiftyWrongCodesThatArriveTogetherThirtyAreCompared() throws Exception {
    person("ruwan");
    List<Pending> pending = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      pending.add(start(network(i)));
    }

    List<String> outcomes =
        together(i -> {
          Pending one = pending.get(i % 10);
          return () -> typeCode(one.cookie(), wrong(one.code()), HERE);
        });

    assertThat(outcomes).filteredOn("429 TOO_MANY_ATTEMPTS"::equals).hasSize(20);
    assertThat(outcomes)
        .filteredOn(o -> o.equals("401 WRONG_CODE") || o.equals("401 NO_TRIES_LEFT"))
        .hasSize(30);
    assertThat(counted("WRONG_CODE")).isEqualTo(30);
  }

  /** A right password takes back exactly the row that it raised, also when its window has ended. */
  @Test
  void takesBackTheCountInTheWindowInWhichItWasCounted() throws Exception {
    person("ruwan");
    time().move(Duration.ofMinutes(14).minusSeconds(1));
    var once = new AtomicBoolean();
    doAnswer(
            call -> {
              if (once.compareAndSet(false, true)) {
                time().move(Duration.ofSeconds(2));
                // Somebody types a wrong password in the new window meanwhile.
                counts.add(AttemptCounts.Kind.WRONG_PASSWORD_FOR_ADDRESS, HERE + " " + EMAIL);
              }
              return call.callRealMethod();
            })
        .when(comparing)
        .matches(any(), any());

    assertThat(outcome(signIn(EMAIL, PASSWORD, HERE))).isEqualTo("202");

    assertThat(
            jdbc.queryForList(
                "SELECT attempts FROM attempt_count WHERE kind = 'WRONG_PASSWORD_FOR_ADDRESS'"
                    + " ORDER BY window_start",
                Integer.class))
        .containsExactly(0, 1);
  }

  // ---- the deletion of old rows ----

  /*
   * A right password takes its two counts back in one transaction, and they can be old by then. A
   * DELETE that waited for one of them, and held the other, would end in a deadlock. So no deletion
   * of old rows waits: it leaves a locked row for the next time.
   */

  @Test
  void deletingOldCountersDoesNotWaitForOneThatIsLocked() throws Exception {
    counts.add(AttemptCounts.Kind.WRONG_PASSWORD_FOR_ADDRESS, "one");
    counts.add(AttemptCounts.Kind.WRONG_PASSWORD_FROM_NETWORK, "one");
    time().move(Duration.ofMinutes(15));

    whileLocked(
        "SELECT 1 FROM attempt_count WHERE kind = 'WRONG_PASSWORD_FOR_ADDRESS' FOR UPDATE",
        counts::deleteThoseThatAreOver);

    assertThat(jdbc.queryForList("SELECT kind FROM attempt_count", String.class))
        .containsExactly("WRONG_PASSWORD_FOR_ADDRESS");
  }

  @Test
  void deletingExpiredSignInsDoesNotWaitForOneThatIsLocked() throws Exception {
    long id = person("ruwan");
    byte[] locked = new byte[32];
    byte[] free = new byte[32];
    free[0] = 1;
    pending.save(locked, id, 0, new byte[32]);
    pending.save(free, id, 0, new byte[32]);
    time().move(Duration.ofMinutes(10));

    whileLocked(
        "SELECT 1 FROM pending_sign_in WHERE get_byte(token_hash, 0) = 0 FOR UPDATE",
        pending::deleteExpired);

    assertThat(
            jdbc.queryForList("SELECT get_byte(token_hash, 0) FROM pending_sign_in", Integer.class))
        .containsExactly(0);
  }

  @Test
  void deletingOldAccessEventsDoesNotWaitForOneThatIsLocked() throws Exception {
    events("192.0.2.1", "91 days", 2);

    whileLocked(
        "SELECT 1 FROM access_event ORDER BY id LIMIT 1 FOR UPDATE",
        () -> events.add(AccessEvents.Kind.SIGN_IN_FAILED, null, HERE));

    // The locked one and the new one are left.
    assertThat(jdbc.queryForList("SELECT network_address FROM access_event", String.class))
        .containsExactlyInAnyOrder("192.0.2.1", HERE);
  }

  @Test
  void trimmingAccessEventsDoesNotWaitForOneThatIsLocked() throws Exception {
    // With the new one, there are two more than the number for failed sign-ins.
    events("192.0.2.1", "1 day", AccessEvents.MOST_FAILED + 1);
    long oldest = jdbc.queryForObject("SELECT min(id) FROM access_event", Long.class);

    whileLocked(
        "SELECT 1 FROM access_event WHERE id = " + oldest + " FOR UPDATE",
        () -> events.add(AccessEvents.Kind.SIGN_IN_FAILED, null, HERE));

    assertThat(jdbc.queryForObject("SELECT count(*) FROM access_event", Integer.class))
        .isEqualTo(AccessEvents.MOST_FAILED + 1);
    assertThat(jdbc.queryForObject("SELECT min(id) FROM access_event", Long.class))
        .isEqualTo(oldest);
  }

  private void events(String address, String age, int howMany) {
    jdbc.update(
        "INSERT INTO access_event (occurred_at, kind, network_address)"
            + " SELECT now() - ?::interval, 'SIGN_IN_FAILED', ? FROM generate_series(1, ?)",
        age,
        address,
        howMany);
  }

  /** Runs the deletion while a connection of the test holds a row, and expects it to finish. */
  private void whileLocked(String lock, Runnable deletion) throws Exception {
    CompletableFuture<Void> done;
    try (Connection held =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Statement statement = held.createStatement()) {
      held.setAutoCommit(false);
      statement.execute(lock);
      done = CompletableFuture.runAsync(deletion, THREADS);
      assertThat(done).succeedsWithin(Duration.ofSeconds(10));
      held.rollback();
    }
  }

  // ---- helpers ----

  /** A sign-in that waits for its code, which the test reads from what was given to the mail. */
  private record Pending(Cookie cookie, String code) {}

  private Pending start(String from) throws Exception {
    clearInvocations(mail);
    var answer = signIn(EMAIL, PASSWORD, from);
    assertThat(outcome(answer)).isEqualTo("202");
    var text = ArgumentCaptor.forClass(String.class);
    verify(mail).send(eq(EMAIL), anyString(), text.capture());
    Matcher code = Pattern.compile("\\b[0-9]{6}\\b").matcher(text.getValue());
    assertThat(code.find()).isTrue();
    return new Pending(answer.getCookie("VATMATCH_SIGN_IN"), code.group());
  }

  private static String wrong(String code) {
    return "%06d".formatted((Integer.parseInt(code) + 1) % 1_000_000);
  }

  private static String network(int i) {
    return "203.0.113." + (i + 1);
  }

  private MockHttpServletResponse post(String email, String password, String from) {
    try {
      return signIn(email, password, from);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private interface Request {
    MockHttpServletResponse send() throws Exception;
  }

  private List<CompletableFuture<MockHttpServletResponse>> fifty(IntFunction<Request> requests) {
    List<CompletableFuture<MockHttpServletResponse>> answers = new ArrayList<>();
    for (int i = 0; i < 50; i++) {
      Request request = requests.apply(i);
      Supplier<MockHttpServletResponse> call =
          () -> {
            try {
              return request.send();
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          };
      answers.add(CompletableFuture.supplyAsync(call, THREADS));
    }
    return answers;
  }

  private List<String> outcomes(List<CompletableFuture<MockHttpServletResponse>> answers) {
    List<String> outcomes = new ArrayList<>();
    for (var answer : answers) {
      MockHttpServletResponse response = answer.join();
      outcomes.add(outcome(response));
      if (response.getStatus() == 429) {
        assertThat(Integer.parseInt(response.getHeader("Retry-After"))).isPositive();
      }
    }
    return outcomes;
  }

  private List<String> together(IntFunction<Request> requests) {
    return outcomes(fifty(requests));
  }

  /**
   * Sends fifty requests and holds every password comparison until the others are answered. So
   * exactly the expected number has got as far as BCrypt, and none of them holds a database
   * connection there.
   */
  private List<String> togetherWhileNothingIsCompared(int compared, IntFunction<Request> requests)
      throws Exception {
    var release = new CountDownLatch(1);
    var arrived = new AtomicInteger();
    doAnswer(
            call -> {
              arrived.incrementAndGet();
              release.await(60, TimeUnit.SECONDS);
              return call.callRealMethod();
            })
        .when(comparing)
        .matches(any(), any());
    List<CompletableFuture<MockHttpServletResponse>> answers = fifty(requests);
    try {
      await()
          .atMost(Duration.ofSeconds(40))
          .untilAsserted(() -> {
            assertThat(arrived.get()).isEqualTo(compared);
            assertThat(answers.stream().filter(CompletableFuture::isDone).count())
                .isEqualTo(50 - compared);
          });
      assertThat(
              dataSource
                  .unwrap(HikariDataSource.class)
                  .getHikariPoolMXBean()
                  .getActiveConnections())
          .isZero();
    } finally {
      release.countDown();
    }
    return outcomes(answers);
  }
}
