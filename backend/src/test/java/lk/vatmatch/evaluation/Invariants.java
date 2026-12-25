package lk.vatmatch.evaluation;

import java.util.ArrayList;
import java.util.List;

/** The "Always true" checks of VatMatch's rules, counted in months. */
final class Invariants {

  long months;
  long recordsWithoutOneResult;
  long invoicesUsedTwice;
  long monthsWithAnotherAnswerInAnotherOrder;
  long monthsWhereApprovingHalfChangedAnother;
  final List<String> examples = new ArrayList<>();

  void add(Invariants o) {
    months += o.months;
    recordsWithoutOneResult += o.recordsWithoutOneResult;
    invoicesUsedTwice += o.invoicesUsedTwice;
    monthsWithAnotherAnswerInAnotherOrder += o.monthsWithAnotherAnswerInAnotherOrder;
    monthsWhereApprovingHalfChangedAnother += o.monthsWhereApprovingHalfChangedAnother;
    for (String example : o.examples) {
      if (examples.size() < 5) {
        examples.add(example);
      }
    }
  }

  boolean allHold() {
    return recordsWithoutOneResult == 0
        && invoicesUsedTwice == 0
        && monthsWithAnotherAnswerInAnotherOrder == 0
        && monthsWhereApprovingHalfChangedAnother == 0;
  }
}
