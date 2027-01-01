package lk.vatmatch.review;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Locale;
import lk.vatmatch.common.DemoFullException;
import lk.vatmatch.common.LockWaitEnded;
import lk.vatmatch.history.EventLimit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * How many notes one record may have in the public demo (T21). Only demo mode has limits, and only
 * there does a note take the company lock, as an import and an approval do, so that two notes at
 * the limit cannot both pass. Without demo mode a note waits for nobody.
 */
@Component
class NoteRoom {

  private static final String LOCK_NOT_AVAILABLE = "55P03";

  private final JdbcTemplate jdbc;
  private final EventLimit events;
  private final Duration lockWait;
  private final long notes;

  NoteRoom(
      JdbcTemplate jdbc,
      EventLimit events,
      @Value("${vatmatch.lock-wait:10s}") Duration lockWait,
      @Value("${vatmatch.limit.notes:50}") long notes) {
    this.jdbc = jdbc;
    this.events = events;
    this.lockWait = lockWait;
    this.notes = notes;
  }

  /** Takes the lock, then refuses with 507 when the history or the record's notes are full. */
  @Transactional(propagation = Propagation.MANDATORY)
  void lockAndRequireRoom(long purchaseId) {
    if (!events.limited()) {
      return;
    }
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
    events.requireRoom();
    Long forThisRecord =
        jdbc.queryForObject(
            "SELECT count(*) FROM review_note n JOIN purchase p ON p.record_ref = n.record_ref"
                + " WHERE p.id = ?",
            Long.class,
            purchaseId);
    if (forThisRecord != null && forThisRecord >= notes) {
      throw new DemoFullException(
          "The demo keeps at most "
              + String.format(Locale.ROOT, "%,d", notes)
              + " notes for one record. Reset the demo to go on.");
    }
  }
}
