package lk.vatmatch.matching;

import java.util.List;

/**
 * Matches every unapproved purchase record with the supplier invoices (R6 to R9). The answer
 * depends only on the content of the records and invoices, never on their order or their ids.
 */
public final class Matcher {

  private Matcher() {}

  public static Matching match(List<PurchaseLine> records, List<InvoiceLine> invoices) {
    MatchState state = new MatchState(records, new InvoiceIndex(invoices));
    new ThreeRounds(state).run();
    new LeftoverCheck(state).run();
    return new Matching(state.outcomes(), NotInYourRecords.find(state));
  }
}
