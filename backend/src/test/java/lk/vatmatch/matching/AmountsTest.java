package lk.vatmatch.matching;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("R6")
class AmountsTest {

  private static BigDecimal d(String s) {
    return new BigDecimal(s);
  }

  private static boolean agree(String net, String vat, String netLeft, String vatLeft) {
    return Amounts.agree(d(net), d(vat), d(netLeft), d(vatLeft));
  }

  @Test
  void agreeWhenEqual() {
    assertThat(agree("10000.00", "1800.00", "10000.00", "1800.00")).isTrue();
  }

  @Test
  void agreeWithinOneRupeeEitherWay() {
    // PV-1002 of the worked examples
    assertThat(agree("25000.40", "4500.07", "25000.00", "4500.00")).isTrue();
    assertThat(agree("24999.60", "4499.93", "25000.00", "4500.00")).isTrue();
  }

  @Test
  void exactlyOneRupeeAwayStillAgrees() {
    assertThat(agree("101.00", "11.00", "100.00", "10.00")).isTrue();
    assertThat(agree("99.00", "9.00", "100.00", "10.00")).isTrue();
  }

  @Test
  void oneCentMoreThanOneRupeeDoesNotAgree() {
    assertThat(agree("101.01", "10.00", "100.00", "10.00")).isFalse();
    assertThat(agree("98.99", "10.00", "100.00", "10.00")).isFalse();
    assertThat(agree("100.00", "11.01", "100.00", "10.00")).isFalse();
    assertThat(agree("100.00", "8.99", "100.00", "10.00")).isFalse();
  }

  @Test
  void bothAmountsMustBeNear() {
    assertThat(agree("100.00", "50.00", "100.00", "10.00")).isFalse();
    assertThat(agree("500.00", "10.00", "100.00", "10.00")).isFalse();
  }

  @Test
  void theScaleOfTheNumbersDoesNotMatter() {
    assertThat(agree("100", "10.0", "100.00", "10.000")).isTrue();
  }

  @Test
  void neverAgreeWhenNothingIsLeft() {
    // credit notes used up the whole of Rs 0.90, and a record of Rs 0.90 has its number
    assertThat(agree("0.90", "0.90", "0.00", "0.00")).isFalse();
    assertThat(agree("0.00", "0.00", "0.00", "0.00")).isFalse();
  }

  @Test
  void neverAgreeWhenOnlyOneAmountIsLeft() {
    assertThat(agree("100.00", "0.50", "100.00", "0.00")).isFalse();
    assertThat(agree("0.50", "10.00", "0.00", "10.00")).isFalse();
  }

  @Test
  void neverAgreeWhenAnAmountLeftIsBelowZero() {
    assertThat(agree("0.00", "0.00", "-0.50", "-0.50")).isFalse();
    assertThat(agree("-0.50", "10.00", "-0.50", "10.00")).isFalse();
    assertThat(agree("100.00", "-0.50", "100.00", "-0.50")).isFalse();
  }

  @Test
  void agreeWithAFewCentsLeft() {
    assertThat(agree("0.50", "0.01", "0.50", "0.01")).isTrue();
  }

  // Difference

  private static String difference(String net, String vat, String netLeft, String vatLeft) {
    return Amounts.difference(d(net), d(vat), d(netLeft), d(vatLeft))
        .map(Enum::name)
        .orElse("none");
  }

  @Test
  void differenceNamesTheAmountsThatAreMoreThanOneRupeeAway() {
    assertThat(difference("16500.00", "2970.00", "15000.00", "2700.00")).isEqualTo("BOTH");
    assertThat(difference("16500.00", "2700.00", "15000.00", "2700.00")).isEqualTo("NET");
    assertThat(difference("15000.00", "2970.00", "15000.00", "2700.00")).isEqualTo("VAT");
  }

  @Test
  void differenceIsEmptyWhenTheAmountsAgree() {
    assertThat(difference("15000.50", "2700.00", "15000.00", "2700.00")).isEqualTo("none");
    assertThat(difference("101.00", "11.00", "100.00", "10.00")).isEqualTo("none");
  }

  @Test
  void differenceIsOnlyTheAmountThatIsFarOff() {
    assertThat(difference("101.01", "10.00", "100.00", "10.00")).isEqualTo("NET");
    assertThat(difference("100.00", "11.01", "100.00", "10.00")).isEqualTo("VAT");
  }

  @Test
  void differenceIsBothWhenNothingIsLeftEvenForTinyRecords() {
    assertThat(difference("0.90", "0.90", "0.00", "0.00")).isEqualTo("BOTH");
    assertThat(difference("0.00", "0.00", "0.00", "0.00")).isEqualTo("BOTH");
    assertThat(difference("100.00", "0.00", "100.00", "0.00")).isEqualTo("BOTH");
  }
}
