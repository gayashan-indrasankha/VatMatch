package lk.vatmatch.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Very large uploads, and many at once (T8), and an import that waits too long for the lock. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"vatmatch.demo=false", "vatmatch.lock-wait=4s"})
@Tag("T8")
class UploadLimitIT extends ImportTestBase {

  @Autowired DataSource dataSource;

  private static String one(String ref) {
    return HEADER
        + line(ref, "999100001", "Lanka Traders", "INV-" + ref, "2026-10-05", "10.00", "1.80");
  }

  /** Holds the company lock, as a slow import or approval would, until it is closed. */
  private Connection holdTheLock() throws Exception {
    Connection connection = dataSource.getConnection();
    connection.setAutoCommit(false);
    connection.createStatement().execute("SELECT 1 FROM company WHERE id = 1 FOR UPDATE");
    return connection;
  }

  private void waitUntilWaitingForTheLock(int uploads) throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (System.nanoTime() < deadline) {
      Integer waiting =
          jdbc.queryForObject(
              "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                  + " AND query LIKE '%FROM company%FOR UPDATE'",
              Integer.class);
      if (waiting != null && waiting >= uploads) {
        return;
      }
      Thread.onSpinWait();
    }
    throw new AssertionError("Fewer than " + uploads + " uploads waited for the lock");
  }

  @Test
  void answers503ToTheThirdUploadWhileTwoAreRunning() throws Exception {
    Session preparer = signInAsPreparer();
    Connection holder = holdTheLock();
    try {
      thirdUploadIsRefused(preparer, holder);
    } finally {
      holder.close();
    }
  }

  private void thirdUploadIsRefused(Session preparer, Connection holder) throws Exception {
    CompletableFuture<Answer> first =
        CompletableFuture.supplyAsync(() -> sendOne(preparer, "2026-10", "PV-1"));
    CompletableFuture<Answer> second =
        CompletableFuture.supplyAsync(() -> sendOne(preparer, "2026-11", "PV-2"));
    waitUntilWaitingForTheLock(2);

    Answer third = upload(preparer, "2026-12", one("PV-3"), null);

    assertThat(third.status()).isEqualTo(503);
    assertThat(third.code()).isEqualTo("BUSY");
    assertThat(third.raw().headers().firstValue("Retry-After")).isPresent();
    holder.commit();
    holder.close();
    assertThat(first.get(30, TimeUnit.SECONDS).status()).isEqualTo(201);
    assertThat(second.get(30, TimeUnit.SECONDS).status()).isEqualTo(201);
    // The places are free again.
    assertThat(upload(preparer, "2026-12", one("PV-3"), null).status()).isEqualTo(201);
  }

  @Test
  void answers503WhenTheLockIsNotFreeInTime() throws Exception {
    Session preparer = signInAsPreparer();
    Connection holder = holdTheLock();
    try {
      Answer answer = upload(preparer, "2026-10", one("PV-1"), null);

      assertThat(answer.status()).isEqualTo(503);
      assertThat(answer.code()).isEqualTo("BUSY");
      assertThat(answer.raw().headers().firstValue("Retry-After")).isPresent();
      assertThat(count("file_import")).isZero();
      // A waiting import is not a refused file.
      assertThat(count("audit_event")).isZero();
    } finally {
      holder.close();
    }
    assertThat(upload(preparer, "2026-10", one("PV-1"), null).status()).isEqualTo(201);
  }

  @Test
  void answers413ToAnUploadOfMoreThan20Megabytes() throws Exception {
    Session preparer = signInAsPreparer();
    byte[] big = new byte[20 * 1024 * 1024 + 1024];
    java.util.Arrays.fill(big, (byte) 'x');

    Answer answer = upload(preparer, "2026-10", "big.csv", big, null);

    assertThat(answer.status()).isEqualTo(413);
    assertThat(answer.code()).isEqualTo("TOO_LARGE");
    assertThat(count("file_import")).isZero();
  }

  private Answer sendOne(Session preparer, String month, String ref) {
    try {
      return upload(preparer, month, one(ref), null);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
