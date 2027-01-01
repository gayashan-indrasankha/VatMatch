package lk.vatmatch.history;

import java.util.Locale;
import lk.vatmatch.common.DemoFullException;
import lk.vatmatch.common.LoggedErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * How many history events the public demo may hold (T21). Only demo mode has a limit. A request
 * asks for room before anything is carried out or judged, so a refused request leaves no event, and
 * nothing is ever deleted from the history to make room.
 *
 * <p>The count is read without a lock. An import, a note and an approval ask again after they took
 * the company lock, so they never pass the limit. A refusal event is written after the lock is let
 * go, so requests that are in flight at the same moment can pass together: the history can end up
 * over the limit by at most the number of requests that Tomcat runs at once (200 threads).
 */
@Component
public class EventLimit {

  private static final Logger log = LoggerFactory.getLogger(EventLimit.class);

  private final JdbcTemplate jdbc;
  private final boolean limited;
  private final long events;

  EventLimit(
      JdbcTemplate jdbc,
      // Read as the demo package reads it: only "true" is demo mode.
      @Value("${vatmatch.demo:false}") String demo,
      @Value("${vatmatch.limit.events:20000}") long events) {
    this.jdbc = jdbc;
    this.limited = "true".equalsIgnoreCase(demo);
    this.events = events;
  }

  /** Whether the demo has limits at all. */
  public boolean limited() {
    return limited;
  }

  /**
   * For a request that would only write the event of a refusal. Full is still 507. A count that
   * fails is treated like an event that cannot be saved: it is logged and the refusal keeps its own
   * answer.
   */
  public void requireRoomForRefusal() {
    try {
      requireRoom();
    } catch (DemoFullException full) {
      throw full;
    } catch (RuntimeException e) {
      log.error("The history could not be counted for a refusal", LoggedErrors.withoutMessages(e));
    }
  }

  /** Throws {@link DemoFullException} when one more event would pass the limit. */
  public void requireRoom() {
    if (!limited) {
      return;
    }
    Long count = jdbc.queryForObject("SELECT count(*) FROM audit_event", Long.class);
    if (count != null && count >= events) {
      throw new DemoFullException(
          "The demo is full: it keeps at most "
              + String.format(Locale.ROOT, "%,d", events)
              + " history events. Reset the demo to go on.");
    }
  }
}
