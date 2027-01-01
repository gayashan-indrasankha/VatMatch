package lk.vatmatch.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The counters of the table attempt_count. A counter is raised by one statement that returns the
 * new number, before the work that it counts. So requests that arrive together each get a number of
 * their own, and a restart forgets nothing. The windows of time are fixed: they begin at whole
 * multiples of their length, counted from 1970.
 */
@Component
class AttemptCounts {

  enum Kind {
    SIGN_IN_STARTED(Duration.ofMinutes(15)),
    WRONG_PASSWORD_FOR_ADDRESS(Duration.ofMinutes(15)),
    WRONG_PASSWORD_FROM_NETWORK(Duration.ofMinutes(15)),
    WRONG_CODE(Duration.ofHours(24)),
    CODE_SENT(Duration.ofHours(1));

    private final Duration window;

    Kind(Duration window) {
      this.window = window;
    }
  }

  /**
   * One row of the table, as the request that raised it saw it. Taking it back changes this row and
   * no other, also when its window has ended meanwhile.
   */
  record Count(Kind kind, byte[] subjectHash, OffsetDateTime windowStart, int attempts) {

    Instant windowEnd() {
      return windowStart.toInstant().plus(kind.window);
    }
  }

  private final JdbcTemplate jdbc;
  private final Clock clock;

  AttemptCounts(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  /**
   * Raises the counter of the current window by one, and returns what it is now.
   *
   * @param subject what is counted. The database puts it into lower case, as it does for the search
   *     for an account, so that two spellings of one address share one counter
   */
  Count add(Kind kind, String subject) {
    OffsetDateTime window = windowStart(kind);
    return jdbc.queryForObject(
        """
        INSERT INTO attempt_count (kind, subject_hash, window_start, attempts)
        VALUES (?, sha256(convert_to(lower(?), 'UTF8')), ?, 1)
        ON CONFLICT (kind, subject_hash, window_start)
        DO UPDATE SET attempts = attempt_count.attempts + 1
        RETURNING subject_hash, attempts
        """,
        (row, n) -> new Count(kind, row.getBytes(1), window, row.getInt(2)),
        kind.name(),
        storable(subject),
        window);
  }

  void takeBack(Count count) {
    jdbc.update(
        "UPDATE attempt_count SET attempts = attempts - 1"
            + " WHERE kind = ? AND subject_hash = ? AND window_start = ? AND attempts > 0",
        count.kind().name(),
        count.subjectHash(),
        count.windowStart());
  }

  /** The counter of the current window, without raising it. */
  int current(Kind kind, String subject) {
    return jdbc
        .queryForList(
            "SELECT attempts FROM attempt_count WHERE kind = ?"
                + " AND subject_hash = sha256(convert_to(lower(?), 'UTF8')) AND window_start = ?",
            Integer.class,
            kind.name(),
            storable(subject),
            windowStart(kind))
        .stream()
        .findFirst()
        .orElse(0);
  }

  Instant currentWindowEnd(Kind kind) {
    return windowStart(kind).toInstant().plus(kind.window);
  }

  /**
   * Leaves a locked row for the next time. A right password takes its counts back in one
   * transaction, and they may be old by then: to wait for one while holding the other would be a
   * deadlock.
   */
  void deleteThoseThatAreOver() {
    StringJoiner over = new StringJoiner(" OR ");
    List<Object> values = new ArrayList<>();
    for (Kind kind : Kind.values()) {
      over.add("(kind = ? AND window_start < ?)");
      values.add(kind.name());
      values.add(windowStart(kind));
    }
    jdbc.update(
        "DELETE FROM attempt_count WHERE (kind, subject_hash, window_start) IN"
            + " (SELECT kind, subject_hash, window_start FROM attempt_count WHERE "
            + over
            + " FOR UPDATE SKIP LOCKED)",
        values.toArray());
  }

  private OffsetDateTime windowStart(Kind kind) {
    long length = kind.window.toSeconds();
    long start = Math.floorDiv(clock.instant().getEpochSecond(), length) * length;
    return OffsetDateTime.ofInstant(Instant.ofEpochSecond(start), ZoneOffset.UTC);
  }

  /** PostgreSQL cannot hold the character zero, and a typed text may have it. */
  private static String storable(String subject) {
    return subject.replace('\u0000', ' ');
  }
}
