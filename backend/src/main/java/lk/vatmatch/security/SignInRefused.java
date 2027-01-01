package lk.vatmatch.security;

import java.time.Duration;
import java.time.Instant;
import lk.vatmatch.common.Problems;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

/**
 * A sign-in that is refused, as the problem that docs/api.yaml promises. The common handler of
 * errors sends it as it is. Nothing of the request is in it.
 */
final class SignInRefused extends ErrorResponseException {

  private SignInRefused(HttpStatus status, String code, String detail) {
    super(status, Problems.of(status, code, detail), null);
  }

  /** 429. The header says how many seconds are left, rounded up. */
  static SignInRefused tooMany(Instant now, Instant until) {
    var refused =
        new SignInRefused(
            HttpStatus.TOO_MANY_REQUESTS,
            "TOO_MANY_ATTEMPTS",
            "There were too many attempts. Wait and try again later.");
    long seconds = Math.max(1, Duration.between(now, until).plusNanos(999_999_999).toSeconds());
    refused.getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
    return refused;
  }

  /** One answer for every reason why the first step fails. */
  static SignInRefused wrongAddressOrPassword() {
    return new SignInRefused(
        HttpStatus.UNAUTHORIZED, "NOT_SIGNED_IN", "The email address or the password is wrong.");
  }

  static SignInRefused wrongCode() {
    return new SignInRefused(HttpStatus.UNAUTHORIZED, "WRONG_CODE", "The code is wrong.");
  }

  /** No pending sign-in: expired, used, or the account changed. */
  static SignInRefused over() {
    return new SignInRefused(
        HttpStatus.UNAUTHORIZED,
        "SIGN_IN_OVER",
        "This sign-in has ended. Enter your email address and password again.");
  }

  static SignInRefused noTriesLeft() {
    return new SignInRefused(
        HttpStatus.UNAUTHORIZED,
        "NO_TRIES_LEFT",
        "There were too many wrong codes. Enter your email address and password again.");
  }

  static SignInRefused notValid() {
    return new SignInRefused(
        HttpStatus.BAD_REQUEST, "INVALID_REQUEST", Problems.sentenceFor(HttpStatus.BAD_REQUEST));
  }
}
