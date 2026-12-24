package lk.vatmatch.imports.purchases;

/**
 * A rejected row. The record reference is what the file said, or empty when it said nothing, so the
 * plan can keep an existing record whose row was rejected.
 */
public record RowProblem(int line, String recordRef, String problem) {

  public String place() {
    return "line " + line;
  }
}
