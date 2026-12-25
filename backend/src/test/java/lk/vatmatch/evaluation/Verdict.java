package lk.vatmatch.evaluation;

import java.util.List;
import lk.vatmatch.matching.Reason;
import lk.vatmatch.matching.Result;

/**
 * What one method says about one record.
 *
 * @param reason why, for the rules of VatMatch. The simple methods give none, so it is null
 * @param invoiceId the invoice that the record is matched to or named with, or -1 for none
 * @param suggested the invoices that a person is shown, only for Unclear
 */
record Verdict(Result result, Reason reason, long invoiceId, List<Long> suggested) {

  static Verdict matched(long invoiceId) {
    return new Verdict(Result.MATCHED, null, invoiceId, List.of());
  }

  /** For the three simple methods, "nothing found" is the same as the result Not reported. */
  static Verdict nothing() {
    return new Verdict(Result.NOT_REPORTED, null, -1, List.of());
  }
}
