package lk.vatmatch.review;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Money leaves the server as text with two decimals (docs/api.yaml, Money). */
final class Amounts {

  private Amounts() {}

  static String text(BigDecimal value) {
    return value == null ? null : value.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
  }

  /** For sentences: "Rs 15,000.00". Locale.ROOT, so the computer's language changes nothing. */
  static String rupees(BigDecimal value) {
    return String.format(Locale.ROOT, "Rs %,.2f", value);
  }
}
