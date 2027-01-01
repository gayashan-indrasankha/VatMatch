package lk.vatmatch.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import lk.vatmatch.security.AttemptCounts.Count;
import lk.vatmatch.security.AttemptCounts.Kind;
import org.springframework.stereotype.Component;

/**
 * What the table of limits in docs/design.md refuses. Every method counts before the caller does
 * its work.
 *
 * <p>The limits for a network, and for one address from one network, are looked at before the
 * password. The two limits for one account from everywhere are looked at only by a caller that
 * already has the right password, or the cookie of a pending sign-in, so they show nobody whether
 * an address exists, and no stranger can use them to keep a person out.
 */
@Component
class SignInLimits {

  /** The two counts for a wrong password, which a right password takes back. */
  record PasswordAttempt(Count forAddress, Count fromNetwork) {}

  private final AttemptCounts counts;
  private final Limits limits;
  private final Clock clock;

  SignInLimits(AttemptCounts counts, Limits limits, Clock clock) {
    this.counts = counts;
    this.limits = limits;
    this.clock = clock;
  }

  /** Counts a sign-in that is started, right or wrong. This count is never taken back. */
  void countStarted(String network) {
    Count started = counts.add(Kind.SIGN_IN_STARTED, network);
    if (started.attempts() > limits.signInsPerNetwork()) {
      throw refused(started.windowEnd());
    }
  }

  /**
   * Counts a wrong password before it is known to be one, the narrow limit before the wide one. A
   * refused request takes its counts back, because it compares nothing.
   *
   * @param name the typed email address, or the typed username of the old sign-in
   */
  PasswordAttempt countPassword(String name, String network) {
    // A network has no space in it, so two different pairs never give the same text.
    Count forAddress = counts.add(Kind.WRONG_PASSWORD_FOR_ADDRESS, network + " " + name);
    if (forAddress.attempts() > limits.wrongPasswordsPerAddressAndNetwork()) {
      counts.takeBack(forAddress);
      throw refused(forAddress.windowEnd());
    }
    Count fromNetwork = counts.add(Kind.WRONG_PASSWORD_FROM_NETWORK, network);
    var attempt = new PasswordAttempt(forAddress, fromNetwork);
    if (fromNetwork.attempts() > limits.wrongPasswordsPerNetwork()) {
      notWrong(attempt);
      throw refused(fromNetwork.windowEnd());
    }
    return attempt;
  }

  /** Takes back what {@link #countPassword} added: the password was not wrong. */
  void notWrong(PasswordAttempt attempt) {
    counts.takeBack(attempt.forAddress());
    counts.takeBack(attempt.fromNetwork());
  }

  /** Until when no code may be sent, because the account had too many wrong codes. */
  Optional<Instant> tooManyWrongCodes(long accountId) {
    return counts.current(Kind.WRONG_CODE, account(accountId)) >= limits.wrongCodesPerAccount()
        ? Optional.of(counts.currentWindowEnd(Kind.WRONG_CODE))
        : Optional.empty();
  }

  /**
   * Counts a code that is about to be sent. It must run in the transaction that saves the code.
   *
   * @return until when no code may be sent, if this one is one too many
   */
  Optional<Instant> countCodeSent(long accountId) {
    Count sent = counts.add(Kind.CODE_SENT, account(accountId));
    return sent.attempts() > limits.codesPerAccount()
        ? Optional.of(sent.windowEnd())
        : Optional.empty();
  }

  /** Counts a wrong code before it is compared. {@link #notAWrongCode} takes it back. */
  Count countCode(long accountId) {
    Count tried = counts.add(Kind.WRONG_CODE, account(accountId));
    if (tried.attempts() > limits.wrongCodesPerAccount()) {
      counts.takeBack(tried);
      throw refused(tried.windowEnd());
    }
    return tried;
  }

  void notAWrongCode(Count tried) {
    counts.takeBack(tried);
  }

  void deleteCountsThatAreOver() {
    counts.deleteThoseThatAreOver();
  }

  SignInRefused refused(Instant until) {
    return SignInRefused.tooMany(clock.instant(), until);
  }

  private static String account(long accountId) {
    return Long.toString(accountId);
  }
}
