package lk.vatmatch.demo;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

/**
 * Step 4 of docs/design.md "When the application starts". It runs after the company and the
 * accounts exist (those are made when all beans are ready) and before the web server opens, whose
 * own phase is 1024 below the default. A failure stops the application.
 */
@Component
@ConditionalOnDemo
class DemoStart implements SmartLifecycle {

  private static final Logger log = LoggerFactory.getLogger(DemoStart.class);

  private final DemoReset reset;
  private boolean running;

  DemoStart(DemoReset reset) {
    this.reset = reset;
  }

  @Override
  public void start() {
    if (reset.atStartIfOld()) {
      log.info("The demo was reset at start, because the last reset was missing or too old.");
    }
    running = true;
  }

  @Override
  public void stop() {
    running = false;
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  @Override
  public int getPhase() {
    return DEFAULT_PHASE - 4096;
  }

  /** The clock that the age of the last reset is read from. */
  @Configuration
  @ConditionalOnDemo
  static class Time {
    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
      return Clock.systemUTC();
    }
  }
}
