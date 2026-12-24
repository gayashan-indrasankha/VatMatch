package lk.vatmatch.matching;

import java.util.List;

/**
 * The result of one purchase record. {@code couldBeIds} holds the first 20 invoices an unclear
 * record could be, by number and then supplier TIN. {@code couldBe} counts all of them.
 */
public record MatchOutcome(
    long purchaseId,
    Reason reason,
    Difference difference,
    Long invoiceId,
    List<Long> couldBeIds,
    int couldBe) {

  public MatchOutcome {
    couldBeIds = List.copyOf(couldBeIds);
  }

  public Result result() {
    return reason.result();
  }
}
