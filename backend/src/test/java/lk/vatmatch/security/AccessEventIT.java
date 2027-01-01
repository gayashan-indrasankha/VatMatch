package lk.vatmatch.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Locale;
import lk.vatmatch.DatabaseTestBase;
import lk.vatmatch.common.DemoAccounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * R27: every sign-in, failed sign-in and sign-out is kept. Demo mode is on, because the record has
 * to stay after a reset of the demo and has a limit of its own for the demo accounts.
 */
@SpringBootTest(properties = "vatmatch.demo=true")
@AutoConfigureMockMvc
@Tag("R27")
class AccessEventIT extends DatabaseTestBase {

  private static final String ADDRESS = "192.0.2.7";
  private static final String NAME = DemoAccounts.PREPARER.username();
  private static final String PASSWORD = DemoAccounts.PREPARER.password();

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired AccessEvents accessEvents;
  @Autowired JdbcIndexedSessionRepository sessions;

  @BeforeEach
  void noEvents() {
    jdbc.update("DELETE FROM access_event");
  }

  @Test
  void keepsEverySignInFailedSignInAndSignOutWithTimeAndAccount() throws Exception {
    Cookie session = signIn(NAME, PASSWORD, 200);
    signIn(NAME, "not-the-password", 401);
    signIn("nobody-has-this-name", "not-the-password", 401);
    assertThat(send(post("/api/logout").cookie(session))).isEqualTo(204);

    // A demo account has no address: the demo is public, and its visitors' addresses are not
    // needed.
    assertThat(events())
        .containsExactly(
            "SIGNED_IN " + NAME + " -",
            "SIGN_IN_FAILED " + NAME + " -",
            "SIGN_IN_FAILED - " + ADDRESS,
            "SIGNED_OUT " + NAME + " -");
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM access_event WHERE occurred_at BETWEEN"
                    + " now() - interval '1 minute' AND now() + interval '1 minute'",
                Integer.class))
        .isEqualTo(4);
  }

  /** In demo mode no password opens a real account, so its events are written as a sign-in does. */
  @Test
  void keepsTheNetworkAddressOfAnAccountThatIsNotADemoAccount() throws Exception {
    jdbc.update(
        "INSERT INTO app_user (username, password_hash, display_name, role, email) VALUES"
            + " ('real-person', 'no password opens this', 'Real Person', 'ADMIN',"
            + " 'real.person@vatmatch.example')");
    try {
      accessEvents.add(AccessEvents.Kind.SIGNED_IN, "real-person", ADDRESS);
      accessEvents.add(AccessEvents.Kind.SIGN_IN_FAILED, "real-person", ADDRESS);
      Long id =
          jdbc.queryForObject("SELECT id FROM app_user WHERE username = 'real-person'", Long.class);
      assertThat(send(post("/api/logout").cookie(SignIn.sessionOf(sessions, id)))).isEqualTo(204);

      assertThat(events())
          .containsExactly(
              "SIGNED_IN real-person " + ADDRESS,
              "SIGN_IN_FAILED real-person " + ADDRESS,
              "SIGNED_OUT real-person " + ADDRESS);
    } finally {
      jdbc.update("DELETE FROM access_event");
      jdbc.update("DELETE FROM app_user WHERE username = 'real-person'");
    }
  }

  @Test
  @Tag("T19")
  void neverKeepsWhatWasTyped() throws Exception {
    // A password in the field of the name, and a name that PostgreSQL could not even hold.
    signIn("Typed-Password-Marker-88", "typed-secret-marker", 401);
    signIn("typed.address.marker@vatmatch.example", "typed-secret-marker", 401);
    signIn("zero\\u0000marker", "typed-secret-marker", 401);

    assertThat(jdbc.queryForList("SELECT access_event::text FROM access_event", String.class))
        .hasSize(3)
        .noneMatch(row -> row.toLowerCase(Locale.ROOT).contains("marker"));
    assertThat(events()).containsOnly("SIGN_IN_FAILED - " + ADDRESS);
  }

  @Test
  void isNotEmptiedByAResetOfTheDemo() throws Exception {
    Cookie session = signIn(NAME, PASSWORD, 200);
    signIn(NAME, "not-the-password", 401);

    assertThat(send(post("/api/demo/reset").cookie(session))).isEqualTo(204);

    assertThat(events()).hasSize(2);
  }

  @Test
  void cannotBeChangedOrEmptied() throws Exception {
    signIn(NAME, "not-the-password", 401);

    assertThatThrownBy(() -> jdbc.update("UPDATE access_event SET network_address = 'x'"))
        .isInstanceOf(DataAccessException.class)
        .hasStackTraceContaining("rows in access_event cannot be changed or deleted");
    assertThatThrownBy(() -> jdbc.execute("TRUNCATE access_event"))
        .isInstanceOf(DataAccessException.class)
        .hasStackTraceContaining("rows in access_event cannot be changed or deleted");

    assertThat(events()).containsExactly("SIGN_IN_FAILED " + NAME + " -");
  }

  @Test
  void deletesWhatIsOlderThanNinetyDaysWhenANewEventIsWritten() throws Exception {
    insert("91 days", null, 2);
    insert("89 days", null, 1);
    insert("91 days", NAME, 1);

    signIn(NAME, "not-the-password", 401);

    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM access_event WHERE occurred_at < now() - interval '1 day'",
                Integer.class))
        .isEqualTo(1);
    assertThat(events()).hasSize(2);
  }

  @Test
  void keepsTheNewestFiveThousandOfDemoAccountsAndTheNewestFiftyThousandOfTheRest()
      throws Exception {
    insert("2 days", null, AccessEvents.MOST);
    insert("1 day", NAME, AccessEvents.MOST_OF_DEMO_ACCOUNTS);
    long oldestOfTheRest = oldest("IS NULL");
    long oldestOfDemo = oldest("IS NOT NULL");

    signIn("nobody-has-this-name", "not-the-password", 401);

    assertThat(count("IS NULL")).isEqualTo(AccessEvents.MOST);
    assertThat(oldest("IS NULL")).isGreaterThan(oldestOfTheRest);
    assertThat(count("IS NOT NULL")).isEqualTo(AccessEvents.MOST_OF_DEMO_ACCOUNTS);
    assertThat(oldest("IS NOT NULL")).isEqualTo(oldestOfDemo);

    oldestOfTheRest = oldest("IS NULL");
    signIn(NAME, "not-the-password", 401);

    assertThat(count("IS NOT NULL")).isEqualTo(AccessEvents.MOST_OF_DEMO_ACCOUNTS);
    assertThat(oldest("IS NOT NULL")).isGreaterThan(oldestOfDemo);
    assertThat(oldest("IS NULL")).isEqualTo(oldestOfTheRest);
  }

  private void insert(String age, String username, int howMany) {
    jdbc.update(
        "INSERT INTO access_event (occurred_at, kind, user_id, network_address)"
            + " SELECT now() - ?::interval, 'SIGN_IN_FAILED',"
            + " (SELECT id FROM app_user WHERE username = ?), '192.0.2.1'"
            + " FROM generate_series(1, ?)",
        age,
        username,
        howMany);
  }

  private long count(String account) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM access_event WHERE user_id " + account, Long.class);
  }

  private long oldest(String account) {
    return jdbc.queryForObject(
        "SELECT min(id) FROM access_event WHERE user_id " + account, Long.class);
  }

  private List<String> events() {
    return jdbc.queryForList(
        "SELECT e.kind || ' ' || coalesce(u.username, '-') || ' '"
            + " || coalesce(e.network_address, '-')"
            + " FROM access_event e LEFT JOIN app_user u ON u.id = e.user_id ORDER BY e.id",
        String.class);
  }

  private Cookie signIn(String name, String password, int expected) throws Exception {
    var answer =
        mvc.perform(
                post("/api/login")
                    .with(SignIn.csrf(mvc))
                    .with(from(ADDRESS))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(name, password)))
            .andReturn()
            .getResponse();
    assertThat(answer.getStatus()).isEqualTo(expected);
    return answer.getCookie("SESSION");
  }

  private int send(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(request.with(SignIn.csrf(mvc)).with(from(ADDRESS)))
        .andReturn()
        .getResponse()
        .getStatus();
  }

  private static RequestPostProcessor from(String address) {
    return request -> {
      request.setRemoteAddr(address);
      return request;
    };
  }
}
