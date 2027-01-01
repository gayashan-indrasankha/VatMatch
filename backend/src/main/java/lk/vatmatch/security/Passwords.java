package lk.vatmatch.security;

import java.nio.charset.StandardCharsets;

/** What both ways to sign in check about a typed password before anything else. */
final class Passwords {

  /** BCrypt reads no more than this, so a longer password is refused and not cut. */
  private static final int MOST_BYTES = 72;

  private Passwords() {}

  static boolean fitBcrypt(String password) {
    return password.getBytes(StandardCharsets.UTF_8).length <= MOST_BYTES;
  }
}
