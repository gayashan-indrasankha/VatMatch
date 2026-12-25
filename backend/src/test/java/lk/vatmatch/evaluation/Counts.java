package lk.vatmatch.evaluation;

import lk.vatmatch.demo.generator.CaseKind;
import lk.vatmatch.matching.Reason;
import lk.vatmatch.matching.Result;

/** Everything that is counted for one method over some months. Only whole numbers. */
final class Counts {

  long records;
  long automatic;
  long correct;
  long wrong;

  /** Records whose right answer is a match. */
  long matchRecords;

  long matchFound;

  /** Records of the hard case, where a person decides. */
  long hardRecords;

  long hardMatchedRight;
  long hardMatchedWrong;
  long hardSuggestedRight;
  long hardUnclearWithoutIt;
  long hardOther;

  /** Records that were entered twice, in pairs. */
  long pairs;

  long pairsOneMatchedOneDuplicate;

  final long[] results = new long[Result.values().length];
  final long[][] byCase = new long[CaseKind.values().length][Result.values().length];

  /** Wrong matches by the reason of VatMatch's rules. Zero for the simple methods. */
  final long[] wrongByReason = new long[Reason.values().length];

  final long[] wrongByCase = new long[CaseKind.values().length];

  void add(Counts o) {
    records += o.records;
    automatic += o.automatic;
    correct += o.correct;
    wrong += o.wrong;
    matchRecords += o.matchRecords;
    matchFound += o.matchFound;
    hardRecords += o.hardRecords;
    hardMatchedRight += o.hardMatchedRight;
    hardMatchedWrong += o.hardMatchedWrong;
    hardSuggestedRight += o.hardSuggestedRight;
    hardUnclearWithoutIt += o.hardUnclearWithoutIt;
    hardOther += o.hardOther;
    pairs += o.pairs;
    pairsOneMatchedOneDuplicate += o.pairsOneMatchedOneDuplicate;
    for (int r = 0; r < results.length; r++) {
      results[r] += o.results[r];
    }
    for (int r = 0; r < wrongByReason.length; r++) {
      wrongByReason[r] += o.wrongByReason[r];
    }
    for (int k = 0; k < byCase.length; k++) {
      wrongByCase[k] += o.wrongByCase[k];
      for (int r = 0; r < results.length; r++) {
        byCase[k][r] += o.byCase[k][r];
      }
    }
  }

  long count(Result result) {
    return results[result.ordinal()];
  }

  /** Wrong divided by automatic. */
  double wrongRate() {
    return automatic == 0 ? 0 : (double) wrong / automatic;
  }

  /** Of the records whose right answer is a match, the share that got it. */
  double recall() {
    return matchRecords == 0 ? 1 : (double) matchFound / matchRecords;
  }

  /** The same, with the records of the hard case in the denominator. */
  double recallWithHardCase() {
    long all = matchRecords + hardRecords;
    return all == 0 ? 1 : (double) (matchFound + hardMatchedRight) / all;
  }
}
