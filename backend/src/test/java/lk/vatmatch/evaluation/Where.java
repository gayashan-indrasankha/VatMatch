package lk.vatmatch.evaluation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Where a result was made: the commit, the Java version and the computer. */
final class Where {

  private Where() {}

  static ReportWriter.Origin now() {
    return now(new java.io.File("."));
  }

  /** The origin of a result made in this folder. */
  static ReportWriter.Origin now(java.io.File folder) {
    String commit = git(folder, "rev-parse", "HEAD");
    String dirty = git(folder, "status", "--porcelain");
    return new ReportWriter.Origin(
        dirty.isEmpty() || commit.equals("unknown")
            ? commit
            : commit + " (with changes that are not committed)",
        System.getProperty("java.version") + " " + System.getProperty("java.vendor"),
        System.getProperty("os.name")
            + " "
            + System.getProperty("os.version")
            + ", "
            + System.getProperty("os.arch")
            + ", "
            + Runtime.getRuntime().availableProcessors()
            + " processors, "
            + Runtime.getRuntime().maxMemory() / (1024 * 1024)
            + " MB heap limit");
  }

  private static String git(java.io.File folder, String... arguments) {
    try {
      var command = new java.util.ArrayList<String>();
      command.add("git");
      command.addAll(java.util.List.of(arguments));
      Process process =
          new ProcessBuilder(command).directory(folder).redirectErrorStream(true).start();
      String output =
          new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
      // Outside a git repository git prints an error, which must not end up in the report.
      return process.waitFor() == 0 ? output : "unknown";
    } catch (IOException e) {
      return "unknown";
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return "unknown";
    }
  }
}
