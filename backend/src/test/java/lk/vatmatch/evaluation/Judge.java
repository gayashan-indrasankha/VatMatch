package lk.vatmatch.evaluation;

import java.util.HashMap;
import java.util.Map;
import lk.vatmatch.demo.generator.CaseKind;
import lk.vatmatch.demo.generator.InvoiceKey;
import lk.vatmatch.demo.generator.RecordAnswer;
import lk.vatmatch.demo.generator.RightAnswer;
import lk.vatmatch.matching.Result;

/** Compares what a method said with the right answers, as in "What is measured". */
final class Judge {

  private Judge() {}

  static Counts judge(MonthData data, Map<Long, Verdict> verdicts) {
    Counts c = new Counts();
    Map<String, Verdict> byRef = new HashMap<>();
    data.idByRef().forEach((ref, id) -> byRef.put(ref, verdicts.get(id)));
    for (var record : data.records()) {
      RecordAnswer answer = data.answers().get(record.id());
      Verdict verdict = verdicts.get(record.id());
      CaseKind kind = answer.kind();
      c.records++;
      c.results[verdict.result().ordinal()]++;
      c.byCase[kind.ordinal()][verdict.result().ordinal()]++;

      boolean named = isTheRightInvoice(data, answer, verdict.invoiceId());
      boolean matched = verdict.result() == Result.MATCHED;
      boolean rightMatch = matched && named && mayBeMatched(answer.answer());
      if (matched) {
        c.automatic++;
        if (rightMatch) {
          c.correct++;
        } else {
          c.wrong++;
          c.wrongByCase[kind.ordinal()]++;
          if (verdict.reason() != null) {
            c.wrongByReason[verdict.reason().ordinal()]++;
          }
        }
      }
      if (answer.answer() == RightAnswer.MATCH) {
        c.matchRecords++;
        if (rightMatch) {
          c.matchFound++;
        }
      }
      if (answer.answer() == RightAnswer.PERSON_DECIDES) {
        c.hardRecords++;
        if (matched) {
          if (rightMatch) {
            c.hardMatchedRight++;
          } else {
            c.hardMatchedWrong++;
          }
        } else if (verdict.result() == Result.UNCLEAR) {
          if (verdict.suggested().stream().anyMatch(id -> isTheRightInvoice(data, answer, id))) {
            c.hardSuggestedRight++;
          } else {
            c.hardUnclearWithoutIt++;
          }
        } else {
          c.hardOther++;
        }
      }
      // Each pair is looked at once, from its record with the smaller reference.
      if (answer.partnerRef() != null && record.recordRef().compareTo(answer.partnerRef()) < 0) {
        c.pairs++;
        Verdict other = byRef.get(answer.partnerRef());
        boolean oneMatched = matched ^ (other.result() == Result.MATCHED);
        boolean otherIsRight = other.result() == Result.MATCHED && named(data, answer, other);
        boolean thisIsRight = rightMatch;
        boolean otherDuplicate = other.result() == Result.POSSIBLE_DUPLICATE;
        boolean thisDuplicate = verdict.result() == Result.POSSIBLE_DUPLICATE;
        if (oneMatched && ((thisIsRight && otherDuplicate) || (otherIsRight && thisDuplicate))) {
          c.pairsOneMatchedOneDuplicate++;
        }
      }
    }
    return c;
  }

  private static boolean named(MonthData data, RecordAnswer answer, Verdict verdict) {
    return isTheRightInvoice(data, answer, verdict.invoiceId());
  }

  /** The two records of a pair, and the generator's right answers, are about one invoice. */
  private static boolean isTheRightInvoice(MonthData data, RecordAnswer answer, long invoiceId) {
    if (answer.supplierTin() == null || invoiceId < 0) {
      return false;
    }
    return new InvoiceKey(answer.supplierTin(), answer.invoiceNumber())
        .equals(data.keys().get(invoiceId));
  }

  /** A match to the named invoice is right for these answers, and wrong for the others. */
  private static boolean mayBeMatched(RightAnswer answer) {
    return answer == RightAnswer.MATCH
        || answer == RightAnswer.PERSON_DECIDES
        || answer == RightAnswer.ONE_MATCH_ONE_DUPLICATE;
  }
}
