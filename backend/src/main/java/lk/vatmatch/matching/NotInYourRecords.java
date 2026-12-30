package lk.vatmatch.matching;

import java.util.ArrayList;
import java.util.List;
import lk.vatmatch.matching.InvoiceIndex.Known;

/** The last paragraph of "4. Check what is left" in docs/design.md. */
final class NotInYourRecords {

  private NotInYourRecords() {}

  /**
   * Invoices with VAT left to claim that no approved record has and that no result names, neither
   * as its invoice nor as one it could be. In order of number, then supplier TIN.
   */
  static List<Long> find(MatchState state) {
    List<Long> ids = new ArrayList<>();
    for (Known known : state.index().all()) {
      InvoiceLine line = known.line();
      if (line.vatLeft().signum() > 0
          && !line.usedByApprovedRecord()
          && !state.index().isNamed(known)) {
        ids.add(line.id());
      }
    }
    return ids;
  }
}
