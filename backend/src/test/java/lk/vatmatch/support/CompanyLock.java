package lk.vatmatch.support;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The lock on the company row, held by the test on a connection of its own, so that the test
 * decides when the requests that wait for it are let go. It never sleeps: it asks PostgreSQL who is
 * waiting.
 */
public final class CompanyLock implements AutoCloseable {

  private static final long WAIT_NANOS = 30_000_000_000L;

  // One thread for each request, so that two blocked requests are really two at once.
  private static final ExecutorService THREADS = Executors.newVirtualThreadPerTaskExecutor();

  private final Connection connection;
  private boolean open = true;

  private CompanyLock(Connection connection) {
    this.connection = connection;
  }

  public static CompanyLock hold(DataSource dataSource) throws SQLException {
    Connection connection = dataSource.getConnection();
    try {
      connection.setAutoCommit(false);
      connection.createStatement().execute("SELECT 1 FROM company WHERE id = 1 FOR UPDATE");
    } catch (SQLException | RuntimeException e) {
      connection.close();
      throw e;
    }
    return new CompanyLock(connection);
  }

  /** The connection that holds the lock, for a test that writes something before it lets go. */
  public Connection connection() {
    return connection;
  }

  /** Lets go and keeps what was written on this connection. */
  public void commit() throws SQLException {
    connection.commit();
    open = false;
  }

  /** Lets go and throws away what was written on this connection. */
  public void rollback() throws SQLException {
    connection.rollback();
    open = false;
  }

  @Override
  public void close() throws SQLException {
    if (open) {
      connection.rollback();
    }
    connection.close();
  }

  /** Runs the call on a new thread. */
  public static <T> CompletableFuture<T> async(Callable<T> call) {
    return CompletableFuture.supplyAsync(
        () -> {
          try {
            return call.call();
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        },
        THREADS);
  }

  /**
   * Returns when at least this many sessions wait for the company row, and fails after 30 seconds.
   * Imports, approvals and resets all ask with the same statement.
   */
  public static void waitUntilWaiting(JdbcTemplate jdbc, int expected) {
    long deadline = System.nanoTime() + WAIT_NANOS;
    int waiting = 0;
    while (waiting < expected && System.nanoTime() < deadline) {
      waiting =
          jdbc.queryForObject(
              "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                  + " AND query LIKE '%FROM company%FOR UPDATE'",
              Integer.class);
      Thread.onSpinWait();
    }
    if (waiting < expected) {
      throw new AssertionError(
          "Only " + waiting + " of " + expected + " requests waited for the company lock");
    }
  }
}
