package lk.vatmatch.history;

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
  public void record(Action action, HistoryDetails details) {
    insert(action, details);
  }

  /**
   * Saves the event of a refusal, after the refused transaction has ended, so it holds neither the
   * company lock nor a second connection. It refuses to run inside a transaction, and its single
   * insert commits on its own.
   */
  @Transactional(propagation = Propagation.NEVER)
  public void recordRefusal(Action action, HistoryDetails details) {
    insert(action, details);
  }

  /**
   * The reset that the application starts by itself, with nobody signed in (docs/design.md "Reset
   * the demo"). It takes no action and no name, so it cannot write anything else as "system".
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void recordAutomaticReset() {
    save("system", Action.DEMO_RESET, HistoryDetails.automaticReset());
  }

  private void insert(Action action, HistoryDetails details) {
    save(signedIn.require().username(), action, details);
  }

  private void save(String actor, Action action, HistoryDetails details) {
    jdbc.update(
        "INSERT INTO audit_event (actor, action, details) VALUES (?, ?, ?::jsonb)",
        actor,
        action.name(),
        json.writeValueAsString(details));
  }
}
