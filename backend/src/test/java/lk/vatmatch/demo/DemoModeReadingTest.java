package lk.vatmatch.demo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Only the value "true" switches the demo on. "on", "yes" and "1" do not. */
@Tag("R19")
class DemoModeReadingTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(Samples.class);

  @Test
  void createsTheDemoBeansOnlyForTrue() {
    runner
        .withPropertyValues("vatmatch.demo=true")
        .run(c -> assertThat(c).hasSingleBean(Samples.class));
    for (String reading : new String[] {"on", "yes", "1", "false"}) {
      runner
          .withPropertyValues("vatmatch.demo=" + reading)
          .run(c -> assertThat(c).as(reading).doesNotHaveBean(Samples.class));
    }
    runner.run(c -> assertThat(c).doesNotHaveBean(Samples.class));
  }
}
