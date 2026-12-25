package lk.vatmatch.speed;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.demo.generator.RecordAnswer;
import lk.vatmatch.demo.generator.RightAnswer;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.MatchOutcome;
import lk.vatmatch.matching.Matching;
import lk.vatmatch.matching.Result;

/**
 * What the matcher got right and wrong, counted as the evaluation's Judge counts. A match is right
 * only if it names the invoice of the answer and the answer allows a match. A match for a record
 * whose right answer is "amount differs", "not reported" or "no match" is wrong, and so is a match
 * that names another invoice, also for a record of a duplicate pair.
 */
record AnswerTally(int records, int shouldMatch, int matchedRight, int matchedWrong) {

  /** The answers are in the order of the purchase ids 1, 2, 3 and so on. */
  static AnswerTally of(List<RecordAnswer> answers, List<InvoiceLine> invoices, Matching m) {
    Map<Long, InvoiceLine> invoiceById = new HashMap<>();
    invoices.forEach(i -> invoiceById.put(i.id(), i));
    int shouldMatch = 0;
    int matchedRight = 0;
    int matchedWrong = 0;
    for (MatchOutcome o : m.outcomes()) {
      RecordAnswer answer = answers.get((int) o.purchaseId() - 1);
      boolean matched = o.result() == Result.MATCHED;
      InvoiceLine invoice = matched ? invoiceById.get(o.invoiceId()) : null;
      boolean named =
          invoice != null
              && invoice.supplierTin().equals(answer.supplierTin())
              && invoice.number().equals(answer.invoiceNumber());
      boolean rightMatch = matched && named && mayBeMatched(answer.answer());
      if (answer.answer() == RightAnswer.MATCH) {
        shouldMatch++;
        if (rightMatch) {
          matchedRight++;
        }
      }
      if (matched && !rightMatch) {
        matchedWrong++;
      }
    }
    return new AnswerTally(m.outcomes().size(), shouldMatch, matchedRight, matchedWrong);
  }

  private static boolean mayBeMatched(RightAnswer answer) {
    return answer == RightAnswer.MATCH
        || answer == RightAnswer.PERSON_DECIDES
        || answer == RightAnswer.ONE_MATCH_ONE_DUPLICATE;
  }
}
