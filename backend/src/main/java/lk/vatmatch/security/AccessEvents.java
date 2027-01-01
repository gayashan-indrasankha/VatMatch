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
 * do the oldest above a number. Demo accounts have a number of their own, so that visitors cannot
 * push out the events of real people.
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
    boolean demo =
        Boolean.TRUE.equals(
            jdbc.queryForObject(
                """
                INSERT INTO access_event (occurred_at, kind, user_id, network_address)
                VALUES (?, ?, (SELECT id FROM app_user WHERE username = ?),
                    CASE WHEN (SELECT demo FROM app_user WHERE username = ?) THEN NULL ELSE ? END)
                RETURNING coalesce((SELECT demo FROM app_user WHERE id = user_id), false)
                """,
                Boolean.class,
                now,
                kind.name(),
                username,
                username,
                networkAddress));
    jdbc.update("DELETE FROM access_event WHERE occurred_at < ?", now.minus(KEPT));
    // Only the group of the new event can have become too large.
    jdbc.update(
        """
        DELETE FROM access_event WHERE id IN (
            SELECT e.id FROM access_event e LEFT JOIN app_user u ON u.id = e.user_id
            WHERE coalesce(u.demo, false) = ?
            ORDER BY e.id DESC OFFSET ?)
        """,
        demo,
        demo ? MOST_OF_DEMO_ACCOUNTS : MOST);
  }
}
