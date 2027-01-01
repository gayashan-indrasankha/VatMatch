package lk.vatmatch.common;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The one clock of the application. Code asks it for the time, so that a test can set the time. */
@Configuration
class TimeSource {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
