package lk.vatmatch.runs;

import java.util.Map;

/**
 * The unapproved records with their results, read before an import changes the records. The run
 * compares the new results with it, and writes one record_change row for each record that changed.
 * Only {@link Rematch} looks inside.
 */
public final class Snapshot {

  private final Map<String, Held> byRef;

  Snapshot(Map<String, Held> byRef) {
    this.byRef = byRef;
  }

  Map<String, Held> byRef() {
    return byRef;
  }

  /** One record as it was: its id, its version, and its saved result, if it had one. */
  record Held(long purchaseId, Version version, ResultRow result) {}
}
