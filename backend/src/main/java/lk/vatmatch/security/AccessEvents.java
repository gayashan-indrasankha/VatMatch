package lk.vatmatch.security;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The record of access, in the table access_event (R27). An event has its time, its kind, the
 * account if there is one, and the network address. It never has the text that was typed, because
 * people sometimes type a password where the name belongs. An event of a demo account has no
 * network address: the demo is public, and the addresses of its visitors are not needed.
 *
 * <p>The table is kept small here, when an event is written: events older than 90 days go, and so
 * do the oldest above a number. There are three numbers, for demo accounts, for failed sign-ins of
 * everybody else, and for the rest, so that neither visitors nor a stranger who tries passwords can
 * push out the sign-ins of real people.
 */
@Component
class AccessEvents {

  enum Kind {
    SIGNED_IN,
    SIGN_IN_FAILED,
    SIGNED_OUT
  }

  static final Duration KEPT = Duration.ofDays(90);
  static final int MOST = 50_000;
  static final int MOST_OF_DEMO_ACCOUNTS = 5_000;
  static final int MOST_FAILED = 5_000;

  /**
   * Which rows of the joined table one number is for. The texts are fixed, never from a request.
   */
  private enum Group {
    DEMO("coalesce(u.demo, false)", MOST_OF_DEMO_ACCOUNTS),
    FAILED("NOT coalesce(u.demo, false) AND e.kind = 'SIGN_IN_FAILED'", MOST_FAILED),
    REST("NOT coalesce(u.demo, false) AND e.kind <> 'SIGN_IN_FAILED'", MOST);

    private final String rows;
    private final int most;

    Group(String rows, int most) {
      this.rows = rows;
      this.most = most;
    }
  }

  private final JdbcTemplate jdbc;
  private final Clock clock;

  AccessEvents(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  /**
   * @param username the name of an account, or null if none was meant
   */
  void add(Kind kind, String username, String networkAddress) {
    OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    jdbc.update(
        """
        INSERT INTO access_event (occurred_at, kind, user_id, network_address)
        VALUES (?, ?, (SELECT id FROM app_user WHERE username = ?),
            CASE WHEN (SELECT demo FROM app_user WHERE username = ?) THEN NULL ELSE ? END)
        """,
        now,
        kind.name(),
        username,
        username,
        networkAddress);
    // Requests that arrive together delete the same old rows, each statement in the order of its
    // own plan. So that they cannot deadlock, each one skips a row that another one has locked.
    jdbc.update(
        "DELETE FROM access_event WHERE id IN (SELECT id FROM access_event"
            + " WHERE occurred_at < ? FOR UPDATE SKIP LOCKED)",
        now.minus(KEPT));
    // All of them, although only one can have grown: the time of an answer must not show which.
    for (Group group : Group.values()) {
      // The rows are chosen first and locked afterwards: a lock in the inner query would also
      // take the rows that OFFSET passes over, which are the ones that stay.
      jdbc.update(
          "DELETE FROM access_event WHERE id IN (SELECT id FROM access_event WHERE id IN"
              + " (SELECT e.id FROM access_event e LEFT JOIN app_user u ON u.id = e.user_id WHERE "
              + group.rows
              + " ORDER BY e.id DESC OFFSET ?) FOR UPDATE SKIP LOCKED)",
          group.most);
    }
  }
}
