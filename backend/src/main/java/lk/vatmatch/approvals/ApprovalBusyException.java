package lk.vatmatch.approvals;

/** Another import, approval or reset holds the company lock for longer than we may wait. */
class ApprovalBusyException extends RuntimeException {

  private final int retryAfterSeconds;

  ApprovalBusyException(int retryAfterSeconds) {
    super("Another import, approval or reset is still running.");
    this.retryAfterSeconds = retryAfterSeconds;
  }

  int retryAfterSeconds() {
    return retryAfterSeconds;
  }
}
