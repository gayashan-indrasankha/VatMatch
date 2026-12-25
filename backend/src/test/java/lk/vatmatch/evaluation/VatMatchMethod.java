package lk.vatmatch.evaluation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.MatchOutcome;
import lk.vatmatch.matching.Matcher;
import lk.vatmatch.matching.PurchaseLine;

/** The rules of docs/design.md, as the application runs them. */
final class VatMatchMethod implements MatchingMethod {

  @Override
  public String name() {
    return "VatMatch's rules";
  }

  @Override
  public Map<Long, Verdict> run(List<PurchaseLine> records, List<InvoiceLine> invoices) {
    Map<Long, Verdict> verdicts = new HashMap<>();
    for (MatchOutcome o : Matcher.match(records, invoices).outcomes()) {
      verdicts.put(
          o.purchaseId(),
          new Verdict(
              o.result(), o.reason(), o.invoiceId() == null ? -1 : o.invoiceId(), o.couldBeIds()));
    }
    return verdicts;
  }
}
