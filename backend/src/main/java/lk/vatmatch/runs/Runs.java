package lk.vatmatch.runs;

import java.sql.SQLException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The lock on the company row and the run counter. Every import, approval and reset takes the lock
 * first and reads afterwards, so they happen one at a time.
 */
@Service
public class Runs {

  private static final String[] RESULTS = {
    "MATCHED", "AMOUNT_DIFFERS", "POSSIBLE_DUPLICATE", "NOT_REPORTED", "UNCLEAR"
  };

  private static final String LOCK_NOT_AVAILABLE = "55P03";
  private static final int RETRY_AFTER_SECONDS = 10;

  private final JdbcTemplate jdbc;
  private final Duration lockWait;

  Runs(JdbcTemplate jdbc, @Value("${vatmatch.lock-wait:10s}") Duration lockWait) {
    this.jdbc = jdbc;
    this.lockWait = lockWait;
  }

  /**
   * Locks the company row, waiting at most the configured time, and returns the current run. A wait
   * that ends throws a lock failure that the caller turns into 503. The wait is set for this
   * transaction only, so it does not leak to the next user of the connection.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public int lockCompany() {
    jdbc.execute("SET LOCAL lock_timeout = '" + lockWait.toMillis() + "ms'");
    try {
      Integer run =
          jdbc.queryForObject(
              "SELECT current_run FROM company WHERE id = 1 FOR UPDATE", Integer.class);
      return run == null ? 0 : run;
    } catch (DataAccessException e) {
      // Spring does not know this state, so it arrives as an uncategorized error.
      if (e.getRootCause() instanceof SQLException sql
          && LOCK_NOT_AVAILABLE.equals(sql.getSQLState())) {
        throw new BusyException(RETRY_AFTER_SECONDS);
      }
      throw e;
    }
  }

  /**
   * Empties the tables. TRUNCATE waits for a table lock under the lock_timeout of this transaction,
   * which {@link #lockCompany()} set, so a wait that ends is the same busy answer.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void truncate(String tables) {
    try {
      jdbc.execute("TRUNCATE " + tables);
    } catch (DataAccessException e) {
      if (e.getRootCause() instanceof SQLException sql
          && LOCK_NOT_AVAILABLE.equals(sql.getSQLState())) {
        throw new BusyException(RETRY_AFTER_SECONDS);
      }
      throw e;
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void setCurrentRun(int run) {
    jdbc.update("UPDATE company SET current_run = ? WHERE id = 1", run);
  }

  /** How many unapproved records have each result, for all months. Every result is in the map. */
  @Transactional(propagation = Propagation.MANDATORY)
  public Map<String, Integer> resultCounts() {
    Map<String, Integer> counts = new LinkedHashMap<>();
    for (String result : RESULTS) {
      counts.put(result, 0);
    }
    jdbc.query(
        """
        SELECT m.result, count(*) FROM match_result m
        WHERE NOT EXISTS (SELECT 1 FROM approval_item a WHERE a.purchase_id = m.purchase_id)
        GROUP BY m.result
        """,
        rs -> {
          counts.put(rs.getString(1), rs.getInt(2));
        });
    return counts;
  }
}
