package lk.vatmatch.common;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * What the log may hold of an exception (T19). A database error carries the value that broke a rule
 * in its message, such as the "Detail: Key (tin)=(...)" line, so the log gets a copy of the chain
 * that keeps only the class names and the stack frames.
 */
public final class LoggedErrors {

  private LoggedErrors() {}

  public static Throwable withoutMessages(Throwable original) {
    return copy(original, Collections.newSetFromMap(new IdentityHashMap<>()));
  }

  private static Throwable copy(Throwable original, Set<Throwable> seen) {
    // Java refuses only an exception that is its own cause, so two that point at each other can
    // exist. Each one is copied once.
    seen.add(original);
    Throwable cause = original.getCause();
    Throwable copiedCause = cause == null || seen.contains(cause) ? null : copy(cause, seen);
    Throwable copy = new LoggedError(original.getClass().getName(), copiedCause);
    copy.setStackTrace(original.getStackTrace());
    return copy;
  }

  /** Its only text is the class name of the exception that it stands for. */
  private static final class LoggedError extends RuntimeException {
    LoggedError(String kind, Throwable cause) {
      super(kind, cause, false, true);
    }

    @Override
    public String toString() {
      return getMessage();
    }
  }
}
