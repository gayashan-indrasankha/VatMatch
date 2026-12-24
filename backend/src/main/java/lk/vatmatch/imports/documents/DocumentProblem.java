package lk.vatmatch.imports.documents;

/** One file that was rejected alone. The file name is only shown, and has no control characters. */
public record DocumentProblem(String fileName, String problem) {

  public DocumentProblem {
    // The file name comes from a stranger, and PostgreSQL text cannot hold U+0000.
    fileName = fileName.replaceAll("\\p{Cntrl}", "?");
    problem = problem.replaceAll("\\p{Cntrl}", "?");
    if (fileName.length() > 200) {
      fileName = fileName.substring(0, 200);
    }
  }
}
