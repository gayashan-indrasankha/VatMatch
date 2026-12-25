package lk.vatmatch.imports;

import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Without demo mode there are no limits, however the settings are set (T21). */
@Tag("T21")
class UploadLimitsTest {

  @Test
  void refusesNothingAndAsksNothingOfTheDatabaseWithoutDemoMode() {
    // No database: a check that tried to count would fail with a NullPointerException.
    var limits = new UploadLimits(null, false, 1, 1);

    assertThatCode(() -> limits.checkPurchases(0, 1_000_000)).doesNotThrowAnyException();
    assertThatCode(() -> limits.checkDocuments(1_000_000)).doesNotThrowAnyException();
  }
}
