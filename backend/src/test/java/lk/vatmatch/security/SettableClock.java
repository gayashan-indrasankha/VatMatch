package lk.vatmatch.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/** A clock that stands still until the test moves it. */
final class SettableClock extends Clock {

  private volatile Instant now;

  SettableClock() {
    standAtTheStartOfThisHour();
  }

  /**
   * One minute after the last full hour, where a window of 15 minutes and one of an hour have just
   * begun. It is not later than the real time by more than a minute, so a session, whose beginning
   * is the real time, is not too old by this clock.
   */
  void standAtTheStartOfThisHour() {
    now = Instant.now().truncatedTo(ChronoUnit.HOURS).plus(Duration.ofMinutes(1));
  }

  void move(Duration by) {
    now = now.plus(by);
  }

  @Override
  public Instant instant() {
    return now;
  }

  @Override
  public ZoneId getZone() {
    return ZoneOffset.UTC;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return this;
  }
}
