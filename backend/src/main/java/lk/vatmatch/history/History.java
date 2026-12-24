package lk.vatmatch.history;

import java.util.Map;
import lk.vatmatch.common.SignedIn;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Saves history events. The actor is always the signed-in person, so no caller can write another
 * name. The details are the fields of HistoryDetails in docs/api.yaml, and money is text.
 */
@Service
public class History {

  private final JdbcTemplate jdbc;
  private final JsonMapper json;
  private final SignedIn signedIn;

  History(JdbcTemplate jdbc, JsonMapper json, SignedIn signedIn) {
    this.jdbc = jdbc;
    this.json = json;
    this.signedIn = signedIn;
  }

  /**
   * Saves an event in the transaction of the change that it describes, so both stay or both go. It
   * refuses to run without one, because an event that outlives its change would be a lie.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void record(Action action, Map<String, Object> details) {
    insert(action, details);
  }

  /**
   * Saves the event of a refusal. The change was undone, so the event needs a transaction of its
   * own, which commits whatever happens to the caller's transaction.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void recordRefusal(Action action, Map<String, Object> details) {
    insert(action, details);
  }

  private void insert(Action action, Map<String, Object> details) {
    jdbc.update(
        "INSERT INTO audit_event (actor, action, details) VALUES (?, ?, ?::jsonb)",
        signedIn.require().username(),
        action.name(),
        json.writeValueAsString(details));
  }
}
