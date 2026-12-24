package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.util.Optional;

/** The amount rule of "2. Compare two numbers" in docs/design.md. */
final class Amounts {

  private static final BigDecimal TOLERANCE = new BigDecimal("1.00");

  private Amounts() {}

  /**
   * True when something is left on the invoice (both amounts left above zero) and net and VAT are
   * each within Rs 1.00 of what is left. Exactly Rs 1.00 away still agrees.
   */
  static boolean agree(BigDecimal net, BigDecimal vat, BigDecimal netLeft, BigDecimal vatLeft) {
    return somethingLeft(netLeft, vatLeft) && near(net, netLeft) && near(vat, vatLeft);
  }

  /**
   * Which amounts are more than Rs 1.00 away from what is left. If nothing is left it is always
   * BOTH. Empty when the amounts agree.
   */
  static Optional<Difference> difference(
      BigDecimal net, BigDecimal vat, BigDecimal netLeft, BigDecimal vatLeft) {
    if (!somethingLeft(netLeft, vatLeft)) {
      return Optional.of(Difference.BOTH);
    }
    boolean netFar = !near(net, netLeft);
    boolean vatFar = !near(vat, vatLeft);
    if (netFar && vatFar) {
      return Optional.of(Difference.BOTH);
    }
    if (netFar) {
      return Optional.of(Difference.NET);
    }
    return vatFar ? Optional.of(Difference.VAT) : Optional.empty();
  }

  private static boolean somethingLeft(BigDecimal netLeft, BigDecimal vatLeft) {
    return netLeft.signum() > 0 && vatLeft.signum() > 0;
  }

  private static boolean near(BigDecimal amount, BigDecimal left) {
    return amount.subtract(left).abs().compareTo(TOLERANCE) <= 0;
  }
}
