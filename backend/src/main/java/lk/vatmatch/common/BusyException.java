package lk.vatmatch.common;

/** Another import, approval or reset is running, or too many uploads are. The answer is 503. */
public class BusyException extends RuntimeException {

  private final int retryAfterSeconds;

  public BusyException(int retryAfterSeconds) {
    super("Another import, approval or reset is still running.");
    this.retryAfterSeconds = retryAfterSeconds;
  }

  public int retryAfterSeconds() {
    return retryAfterSeconds;
  }
}
