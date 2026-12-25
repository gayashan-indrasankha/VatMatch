package lk.vatmatch.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The 95% limit, checked against values that can be worked out by hand or are in tables. */
@Tag("Q6")
class StatsTest {

  @Test
  void givesAboutThreeDividedByNWhenNoMistakeWasSeen() {
    // 1 - 0.05^(1/n), which is the exact value for k = 0
    assertThat(Stats.upperLimit95(0, 1_000))
        .isCloseTo(1 - Math.pow(0.05, 1.0 / 1_000), within(1e-9));
    assertThat(Stats.upperLimit95(0, 1_000)).isCloseTo(3.0 / 1_000, within(1e-4));
    assertThat(Stats.upperLimit95(0, 1)).isCloseTo(0.95, within(1e-9));
  }

  @Test
  void givesTheTableValueForOneMistake() {
    // The one-sided 95% limit for one event is 4.744 divided by n, for large n
    assertThat(Stats.upperLimit95(1, 100_000)).isCloseTo(4.744e-5, within(1e-7));
  }

  @Test
  void staysAboveTheMeasuredRate() {
    assertThat(Stats.upperLimit95(50, 10_000)).isGreaterThan(0.005);
    assertThat(Stats.upperLimit95(50, 10_000)).isLessThan(0.0075);
  }

  @Test
  void worksForTheSizeOfTheFullEvaluationWithoutRunningOutOfRange() {
    double limit = Stats.upperLimit95(20_000, 300_000);
    assertThat(limit).isBetween(20_000.0 / 300_000, 0.07);
  }

  @Test
  void isOneWhenEverythingWasWrong() {
    assertThat(Stats.upperLimit95(10, 10)).isEqualTo(1.0);
  }
}
