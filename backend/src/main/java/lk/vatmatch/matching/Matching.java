package lk.vatmatch.matching;

import java.util.List;

/**
 * Everything the matcher says about one month. The outcomes are ordered by invoice date and then
 * record reference, the unrecorded invoices by number and then supplier TIN.
 */
public record Matching(List<MatchOutcome> outcomes, List<Long> unrecordedInvoiceIds) {

  public Matching {
    outcomes = List.copyOf(outcomes);
    unrecordedInvoiceIds = List.copyOf(unrecordedInvoiceIds);
  }
}
