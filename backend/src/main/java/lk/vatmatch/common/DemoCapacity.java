package lk.vatmatch.common;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * How many notes and history events the public demo may hold (T21). Only demo mode has limits. The
 * checks come before anything is carried out or judged, so a refused request leaves no event, and
 * nothing is ever deleted from the history to make room.
 */
@Component
public class DemoCapacity {

  private static final String LOCK_NOT_AVAILABLE = "55P03";

  private final JdbcTemplate jdbc;
  private final Duration lockWait;
  private final boolean limited;
  private final long events;
  private final long notes;

  DemoCapacity(
      JdbcTemplate jdbc,
      @Value("${vatmatch.lock-wait:10s}") Duration lockWait,
      // Read as the demo package reads it: only "true" is demo mode.
      @Value("${vatmatch.demo:false}") String demo,
      @Value("${vatmatch.limit.events:20000}") long events,
      @Value("${vatmatch.limit.notes:50}") long notes) {
    this.jdbc = jdbc;
    this.lockWait = lockWait;
    this.limited = "true".equalsIgnoreCase(demo);
    this.events = events;
    this.notes = notes;
  }

  /** For an import, which writes an event whatever its result. */
  public void requireRoomForAnEvent() {
    if (limited && count("SELECT count(*) FROM audit_event") >= events) {
      throw new DemoFullException(
          "The demo is full: it keeps at most "
              + number(events)
              + " history events. Reset the demo to go on.");
    }
  }

  /** For an approval. A key that was used before gets its first answer, so it is not refused. */
  public void requireRoomForAnApproval(UUID key) {
    if (limited
        && key != null
        && Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM approval WHERE request_key = ?)",
                Boolean.class,
                key))) {
      return;
    }
    requireRoomForAnEvent();
  }

  /**
   * For a note: takes the company lock first, as an import and an approval do, so that two notes at
   * the limit cannot both pass, and then looks at the room.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void lockAndRequireRoomForANote(long purchaseId) {
    jdbc.execute("SET LOCAL lock_timeout = '" + lockWait.toMillis() + "ms'");
    try {
      jdbc.queryForObject("SELECT current_run FROM company WHERE id = 1 FOR UPDATE", Integer.class);
    } catch (DataAccessException e) {
      if (e.getRootCause() instanceof SQLException sql
          && LOCK_NOT_AVAILABLE.equals(sql.getSQLState())) {
        throw new LockWaitEnded();
      }
      throw e;
    }
    if (!limited) {
      return;
    }
    requireRoomForAnEvent();
    long forThisRecord =
        count(
            "SELECT count(*) FROM review_note n JOIN purchase p ON p.record_ref = n.record_ref"
                + " WHERE p.id = ?",
            purchaseId);
    if (forThisRecord >= notes) {
      throw new DemoFullException(
          "The demo keeps at most "
              + number(notes)
              + " notes for one record. Reset the demo to go on.");
    }
  }

  private long count(String sql, Object... args) {
    Long n = jdbc.queryForObject(sql, Long.class, args);
    return n == null ? 0 : n;
  }

  private static String number(long n) {
    return String.format(Locale.ROOT, "%,d", n);
  }
}
