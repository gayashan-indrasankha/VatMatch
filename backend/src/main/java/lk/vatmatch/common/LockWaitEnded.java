package lk.vatmatch.common;

/** A wait for the company lock ended. The answer is 503 with Retry-After, as for an import. */
public class LockWaitEnded extends RuntimeException {

  public LockWaitEnded() {
    super("Another import, approval or reset is still running.", null, false, false);
  }
}
