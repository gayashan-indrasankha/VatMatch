package lk.vatmatch.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import lk.vatmatch.mail.Mail;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The sign-in with a password and then a code (docs/design.md "Accounts and sign-in").
 *
 * <p>No method is one transaction. The counters and the used tries are committed at once, and no
 * database connection is held while BCrypt runs. The writes that belong together are made in a
 * transaction of their own, after that. A refusal inside it is returned and thrown outside, because
 * a thrown one would also undo what has to stay.
 */
@Service
class CodeSignIn {

  /** The shape is the schema CodeSent in docs/api.yaml. demoCode is only for a demo account. */
  record CodeSent(String sentTo, int resendAfterSeconds, String demoCode) {}

  /** The value for the cookie, and the answer. */
  record Started(String token, CodeSent answer) {}

  /** The account of the typed address, whatever its state. */
  private record Found(
      long id,
      String username,
      int authVersion,
      String passwordHash,
      String email,
      boolean demo,
      String state) {}

  private record Locked(String username, String email, boolean demo) {}

  private record Submitted(Account account, boolean wrong, String username) {}

  private record Resent(CodeSent answer, SignInRefused refused) {}

  private static final int TOKEN_BYTES = 32;

  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final PasswordEncoder encoder;
  private final AccountService accounts;
  private final PendingSignIns pending;
  private final SignInLimits limits;
  private final AccessEvents events;
  private final Mail mail;
  private final Mode mode;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  /** What a password is compared with when there is no other hash. It has the same cost. */
  private final String madeUpHash;

  CodeSignIn(
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      PasswordEncoder encoder,
      AccountService accounts,
      PendingSignIns pending,
      SignInLimits limits,
      AccessEvents events,
      Mail mail,
      Mode mode,
      Clock clock) {
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.encoder = encoder;
    this.accounts = accounts;
    this.pending = pending;
    this.limits = limits;
    this.events = events;
    this.mail = mail;
    this.mode = mode;
    this.clock = clock;
    this.madeUpHash = encoder.encode(newToken());
  }

  /** The password step. Every way to fail runs the same statements and one BCrypt comparison. */
  Started start(String email, String password, String network, String remoteAddress) {
    limits.countStarted(network);
    var counted = limits.countPassword(email, network);
    pending.deleteExpired();
    limits.deleteCountsThatAreOver();
    Optional<Found> found = findByAddress(email);
    String hash = found.map(Found::passwordHash).orElse(null);
    boolean right = encoder.matches(password, hash != null ? hash : madeUpHash);
    if (!right
        || hash == null
        || !found.get().state().equals("ACTIVE")
        || !maySignIn(found.get())) {
      events.add(
          AccessEvents.Kind.SIGN_IN_FAILED, found.map(Found::username).orElse(null), remoteAddress);
      throw SignInRefused.wrongAddressOrPassword();
    }
    Found account = found.get();
    String token = newToken();
    String code = newCode();
    Optional<Instant> refusedUntil =
        transaction.execute(status -> {
          limits.notWrong(counted);
          if (!account.demo()) {
            Optional<Instant> until =
                limits.tooManyWrongCodes(account.id()).or(() -> limits.countCodeSent(account.id()));
            if (until.isPresent()) {
              return until;
            }
          }
          pending.save(sha256(token), account.id(), account.authVersion(), hashOf(token, code));
          send(account.email(), account.demo(), code);
          return Optional.empty();
        });
    refusedUntil.ifPresent(until -> {
      throw limits.refused(until);
    });
    return new Started(token, answer(account.email(), account.demo(), code));
  }

  /**
   * The code step. Returns the account, as it was when the password was right, to exactly one
   * request.
   */
  Account submit(String token, String code, String remoteAddress) {
    byte[] tokenHash = sha256(token);
    PendingSignIns.Tried tried = pending.countTry(tokenHash).orElseThrow(() -> whyNoTry(tokenHash));
    boolean demo =
        Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT demo FROM app_user WHERE id = ?", Boolean.class, tried.accountId()));
    AttemptCounts.Count counted = demo ? null : limits.countCode(tried.accountId());
    Submitted result =
        transaction.execute(status -> {
          // Disabling and a new password change this row, so they happen before or after.
          Locked locked = lock(tried.accountId());
          Optional<Account> now = unchanged(tried.accountId(), tried.authVersion());
          if (now.isEmpty()) {
            return new Submitted(null, false, locked.username());
          }
          if (pending.use(tokenHash, hashOf(token, code), tried.authVersion())) {
            return new Submitted(now.get(), false, locked.username());
          }
          // The row is still there, so the code was compared and is wrong.
          return new Submitted(null, pending.find(tokenHash).isPresent(), locked.username());
        });
    if (result.wrong()) {
      events.add(AccessEvents.Kind.SIGN_IN_FAILED, result.username(), remoteAddress);
      throw tried.tries() >= PendingSignIns.MOST_TRIES
          ? SignInRefused.noTriesLeft()
          : SignInRefused.wrongCode();
    }
    if (counted != null) {
      limits.notAWrongCode(counted);
    }
    if (result.account() == null) {
      throw SignInRefused.over();
    }
    return result.account();
  }

  /** A new code for the same pending sign-in. */
  CodeSent resend(String token) {
    byte[] tokenHash = sha256(token);
    PendingSignIns.Waiting waiting = pending.find(tokenHash).orElseThrow(SignInRefused::over);
    String code = newCode();
    Resent result =
        transaction.execute(status -> {
          // The account first and then the pending row, in the same order as the code step.
          Locked locked = lock(waiting.accountId());
          if (unchanged(waiting.accountId(), waiting.authVersion()).isEmpty()) {
            return new Resent(null, SignInRefused.over());
          }
          if (!locked.demo()) {
            Optional<Instant> until = limits.tooManyWrongCodes(waiting.accountId());
            if (until.isPresent()) {
              return new Resent(null, limits.refused(until.get()));
            }
          }
          if (!pending.replaceCode(tokenHash, hashOf(token, code))) {
            return new Resent(null, whyNoNewCode(tokenHash));
          }
          if (!locked.demo()) {
            Optional<Instant> until = limits.countCodeSent(waiting.accountId());
            if (until.isPresent()) {
              // No code leaves, so the old one stays.
              status.setRollbackOnly();
              return new Resent(null, limits.refused(until.get()));
            }
          }
          send(locked.email(), locked.demo(), code);
          return new Resent(answer(locked.email(), locked.demo(), code), null);
        });
    if (result.refused() != null) {
      throw result.refused();
    }
    return result.answer();
  }

  private SignInRefused whyNoTry(byte[] tokenHash) {
    return pending
            .find(tokenHash)
            .filter(row -> row.tries() >= PendingSignIns.MOST_TRIES)
            .isPresent()
        ? SignInRefused.noTriesLeft()
        : SignInRefused.over();
  }

  private SignInRefused whyNoNewCode(byte[] tokenHash) {
    Optional<PendingSignIns.Waiting> row = pending.find(tokenHash);
    if (row.isEmpty()) {
      return SignInRefused.over();
    }
    if (row.get().tries() >= PendingSignIns.MOST_TRIES) {
      return SignInRefused.noTriesLeft();
    }
    // After the last code there is nothing to wait for but the end of this sign-in.
    return limits.refused(
        row.get().codesSent() >= PendingSignIns.MOST_CODES
            ? row.get().expiresAt()
            : row.get().lastSentAt().plus(PendingSignIns.RESEND_WAIT));
  }

  private Optional<Found> findByAddress(String email) {
    return jdbc
        .query(
            // The database compares, with the same lower() as the counter of this address.
            "SELECT id, username, auth_version, password_hash, email, demo, state FROM app_user"
                + " WHERE lower(email) = lower(?)",
            (row, n) ->
                new Found(
                    row.getLong(1),
                    row.getString(2),
                    row.getInt(3),
                    row.getString(4),
                    row.getString(5),
                    row.getBoolean(6),
                    row.getString(7)),
            email)
        .stream()
        .findFirst();
  }

  /** A demo account only in demo mode, and a person only where the code can reach them. */
  private boolean maySignIn(Found account) {
    return account.demo() ? mode.demo() : mail.isSetUp();
  }

  /** Needs a transaction. */
  private Locked lock(long accountId) {
    return jdbc.queryForObject(
        "SELECT username, email, demo FROM app_user WHERE id = ? FOR NO KEY UPDATE",
        (row, n) -> new Locked(row.getString(1), row.getString(2), row.getBoolean(3)),
        accountId);
  }

  /** The account, if it can still sign in and has the version that the password step saw. */
  private Optional<Account> unchanged(long accountId, int authVersion) {
    return accounts.findById(accountId).filter(account -> account.authVersion() == authVersion);
  }

  /** Nothing is sent to a demo account: nobody owns its address. */
  private void send(String email, boolean demo, String code) {
    if (!demo) {
      mail.send(
          email,
          "Your VatMatch code",
          """
          Your code to sign in to VatMatch is %s

          It works once, within %d minutes.

          Do not give the code to anyone.

          If you did not try to sign in, somebody else may know your password. Nobody can sign in
          with it without this code. Tell your administrator.
          """
              .formatted(code, PendingSignIns.LIFE.toMinutes()));
    }
  }

  private static CodeSent answer(String email, boolean demo, String code) {
    int at = email.lastIndexOf('@');
    String masked =
        email.substring(0, email.offsetByCodePoints(0, 1)) + "***" + email.substring(at);
    return new CodeSent(
        masked, Math.toIntExact(PendingSignIns.RESEND_WAIT.toSeconds()), demo ? code : null);
  }

  private String newToken() {
    byte[] bytes = new byte[TOKEN_BYTES];
    random.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private String newCode() {
    return String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
  }

  /** The cookie value is part of it, so the saved hash alone is no way to try out all codes. */
  private static byte[] hashOf(String token, String code) {
    return sha256(token + code);
  }

  private static byte[] sha256(String text) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("Every Java has SHA-256.", e);
    }
  }
}
