package lk.vatmatch.evaluation;

import java.util.List;
import lk.vatmatch.matching.Result;

/**
 * What one method says about one record.
 *
 * @param invoiceId the invoice that the record is matched to or named with, or -1 for none
 * @param suggested the invoices that a person is shown, only for Unclear
 */
record Verdict(Result result, long invoiceId, List<Long> suggested) {

  static Verdict matched(long invoiceId) {
    return new Verdict(Result.MATCHED, invoiceId, List.of());
  }

  /** For the three simple methods, "nothing found" is the same as the result Not reported. */
  static Verdict nothing() {
    return new Verdict(Result.NOT_REPORTED, -1, List.of());
  }
}
