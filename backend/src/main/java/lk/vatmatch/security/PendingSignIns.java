package lk.vatmatch.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The table pending_sign_in: a password was right and the code is not typed yet. Every rule about a
 * code is part of the statement that changes the row, so requests that arrive together cannot all
 * pass a check that they made before.
 */
@Component
class PendingSignIns {

  static final Duration LIFE = Duration.ofMinutes(10);
  static final Duration RESEND_WAIT = Duration.ofSeconds(30);
  static final int MOST_TRIES = 5;

  /** The first one and three more. */
  static final int MOST_CODES = 4;

  /** What a request that used up one try needs to go on. */
  record Tried(long accountId, int authVersion, int tries) {}

  record Waiting(
      long accountId,
      int authVersion,
      int tries,
      int codesSent,
      Instant lastSentAt,
      Instant expiresAt) {}

  private final JdbcTemplate jdbc;
  private final Clock clock;

  PendingSignIns(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  void save(byte[] tokenHash, long accountId, int authVersion, byte[] codeHash) {
    jdbc.update(
        "INSERT INTO pending_sign_in"
            + " (token_hash, user_id, auth_version, code_hash, last_sent_at, expires_at)"
            + " VALUES (?, ?, ?, ?, ?, ?)",
        tokenHash,
        accountId,
        authVersion,
        codeHash,
        at(Duration.ZERO),
        at(LIFE));
  }

  /**
   * Uses up one try, if there is one left and the time is not over. Outside a transaction it is
   * committed at once, before the code is compared.
   */
  Optional<Tried> countTry(byte[] tokenHash) {
    return jdbc
        .query(
            "UPDATE pending_sign_in SET tries = tries + 1"
                + " WHERE token_hash = ? AND tries < ? AND expires_at > ?"
                + " RETURNING user_id, auth_version, tries",
            (row, n) -> new Tried(row.getLong(1), row.getInt(2), row.getInt(3)),
            tokenHash,
            MOST_TRIES,
            at(Duration.ZERO))
        .stream()
        .findFirst();
  }

  /** The row, unless its time is over. */
  Optional<Waiting> find(byte[] tokenHash) {
    return jdbc
        .query(
            "SELECT user_id, auth_version, tries, codes_sent, last_sent_at, expires_at"
                + " FROM pending_sign_in WHERE token_hash = ? AND expires_at > ?",
            (row, n) ->
                new Waiting(
                    row.getLong(1),
                    row.getInt(2),
                    row.getInt(3),
                    row.getInt(4),
                    row.getObject(5, OffsetDateTime.class).toInstant(),
                    row.getObject(6, OffsetDateTime.class).toInstant()),
            tokenHash,
            at(Duration.ZERO))
        .stream()
        .findFirst();
  }

  /**
   * Deletes the row if the code is right. Of the requests that send the right code, only one gets
   * true.
   */
  boolean use(byte[] tokenHash, byte[] codeHash, int authVersion) {
    return jdbc.update(
            "DELETE FROM pending_sign_in"
                + " WHERE token_hash = ? AND code_hash = ? AND auth_version = ? AND expires_at > ?",
            tokenHash,
            codeHash,
            authVersion,
            at(Duration.ZERO))
        == 1;
  }

  /** Puts a new code into the row, with a new 10 minutes. The tries are not given back. */
  boolean replaceCode(byte[] tokenHash, byte[] codeHash) {
    return jdbc.update(
            "UPDATE pending_sign_in"
                + " SET code_hash = ?, codes_sent = codes_sent + 1, last_sent_at = ?, expires_at = ?"
                + " WHERE token_hash = ? AND codes_sent < ? AND last_sent_at <= ?"
                + " AND tries < ? AND expires_at > ?",
            codeHash,
            at(Duration.ZERO),
            at(LIFE),
            tokenHash,
            MOST_CODES,
            at(RESEND_WAIT.negated()),
            MOST_TRIES,
            at(Duration.ZERO))
        == 1;
  }

  /** Leaves a locked row for the next time, so it never waits for a request that holds one. */
  void deleteExpired() {
    jdbc.update(
        "DELETE FROM pending_sign_in WHERE token_hash IN (SELECT token_hash FROM pending_sign_in"
            + " WHERE expires_at <= ? FOR UPDATE SKIP LOCKED)",
        at(Duration.ZERO));
  }

  private OffsetDateTime at(Duration fromNow) {
    return OffsetDateTime.ofInstant(clock.instant().plus(fromNow), ZoneOffset.UTC);
  }
}
