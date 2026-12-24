package lk.vatmatch.imports.purchases;

/** The whole file is refused and nothing is saved. The message is meant for the user. */
public class FileRefusedException extends RuntimeException {

  private final int line;

  public FileRefusedException(int line, String message) {
    super(message);
    this.line = line;
  }

  /** The line that caused the refusal, or 0 when no single line is to blame. */
  public int line() {
    return line;
  }
}
