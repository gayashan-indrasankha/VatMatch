package lk.vatmatch.imports.purchases;

/**
 * A rejected row. The record reference is what the file said, or empty when it said nothing, so the
 * plan can keep an existing record whose row was rejected.
 */
public record RowProblem(int line, String recordRef, String problem) {

  public RowProblem {
    // The reason may repeat what the file said, and PostgreSQL text cannot hold U+0000.
    problem = problem.replaceAll("\\p{Cntrl}", "?");
  }

  public String place() {
    return "line " + line;
  }
}
