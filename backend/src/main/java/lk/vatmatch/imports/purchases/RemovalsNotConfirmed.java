package lk.vatmatch.imports.purchases;

import java.util.List;

/**
 * The file would remove records and the preparer has not confirmed how many. This is a question and
 * not a refusal, so it writes no history event. Nothing was saved.
 */
public class RemovalsNotConfirmed extends RuntimeException {

  private final int removals;
  private final List<String> examples;

  RemovalsNotConfirmed(int removals, List<String> examples) {
    super("The file would remove " + removals + " records.");
    this.removals = removals;
    this.examples = examples;
  }

  public int removals() {
    return removals;
  }

  /** The first 20 record references that would go. */
  public List<String> examples() {
    return examples;
  }
}
