package lk.vatmatch.common;

import java.util.regex.Pattern;

/**
 * Whether a text has the shape of one email address. Only a mailbox can show that it is real, so
 * this refuses what cannot be right: no "@", spaces, or a list of several addresses.
 */
public final class EmailAddresses {

  /** The longest address that SMTP can carry. */
  private static final int LONGEST = 254;

  private static final Pattern SHAPE = Pattern.compile("[^@\\s,;<>]+@[^@\\s,;<>]+");

  private EmailAddresses() {}

  public static boolean isOne(String text) {
    return text.length() <= LONGEST && SHAPE.matcher(text).matches();
  }
}
