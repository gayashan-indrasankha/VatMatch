package lk.vatmatch.imports;

import java.util.Locale;
import lk.vatmatch.imports.purchases.FileRefusedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * How much the public demo may hold in all (T21). Only demo mode has limits, so visitors cannot
 * fill the database. Without demo mode nothing here refuses anything. The checks run inside the
 * import's transaction after it took the company lock, so two uploads cannot both pass on the same
 * count.
 */
@Component
public class UploadLimits {

  private final JdbcTemplate jdbc;
  private final long records;
  private final long documents;
  private final long problems;

  UploadLimits(
      JdbcTemplate jdbc,
      @Value("${vatmatch.demo:false}") String demo,
      @Value("${vatmatch.limit.records:50000}") long records,
      @Value("${vatmatch.limit.documents:50000}") long documents,
      @Value("${vatmatch.limit.problems:50000}") long problems) {
    this.jdbc = jdbc;
    // Read as ConditionalOnDemo reads it (ConditionalOnProperty ignores case): only "true" is demo
    // mode, not "on", "yes" or "1".
    boolean limited = "true".equalsIgnoreCase(demo);
    this.records = limited ? records : Long.MAX_VALUE;
    this.documents = limited ? documents : Long.MAX_VALUE;
    this.problems = limited ? problems : Long.MAX_VALUE;
  }

  /** Refuses the whole upload when the saved purchase records would go above the limit. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void checkPurchases(int removed, int added) {
    if (records == Long.MAX_VALUE) {
      return;
    }
    long after = count("SELECT count(*) FROM purchase") - removed + added;
    if (after > records) {
      throw new FileRefusedException(
          0,
          "The demo keeps at most "
              + number(records)
              + " purchase records, and this upload would make it "
              + number(after)
              + ". Reset the demo, or upload a smaller file.");
    }
  }

  /** Refuses the whole upload when the saved supplier documents would go above the limit. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void checkDocuments(int added) {
    if (documents == Long.MAX_VALUE) {
      return;
    }
    long after =
        count("SELECT (SELECT count(*) FROM supplier_invoice) + (SELECT count(*) FROM credit_note)")
            + added;
    if (after > documents) {
      throw new FileRefusedException(
          0,
          "The demo keeps at most "
              + number(documents)
              + " supplier documents, and this upload would make it "
              + number(after)
              + ". Reset the demo, or upload fewer files.");
    }
  }

  /**
   * Refuses the whole upload when the saved uploads and their rejected rows would go above the
   * limit. A file of broken rows adds nothing else that the other limits count.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void checkUploads(int rejected) {
    if (problems == Long.MAX_VALUE) {
      return;
    }
    long after =
        count("SELECT (SELECT count(*) FROM file_import) + (SELECT count(*) FROM import_problem)")
            + 1
            + rejected;
    if (after > problems) {
      throw new FileRefusedException(
          0,
          "The demo keeps at most "
              + number(problems)
              + " uploads and rejected rows, and this upload would make it "
              + number(after)
              + ". Reset the demo, or fix the file first.");
    }
  }

  private long count(String sql) {
    Long n = jdbc.queryForObject(sql, Long.class);
    return n == null ? 0 : n;
  }

  private static String number(long n) {
    return String.format(Locale.ROOT, "%,d", n);
  }
}
