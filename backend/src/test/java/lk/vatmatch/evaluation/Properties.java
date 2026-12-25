package lk.vatmatch.evaluation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.MatchOutcome;
import lk.vatmatch.matching.Matcher;
import lk.vatmatch.matching.PurchaseLine;
import lk.vatmatch.matching.Result;

/** The "Always true" row of "What is measured": four things that hold for every month. */
final class Properties {

  private Properties() {}

  static Invariants check(long seed, MonthData data) {
    Invariants found = new Invariants();
    found.months = 1;
    List<MatchOutcome> outcomes = Matcher.match(data.records(), data.invoices()).outcomes();

    // One result for each record
    Set<Long> seen = new HashSet<>();
    for (MatchOutcome o : outcomes) {
      seen.add(o.purchaseId());
    }
    found.recordsWithoutOneResult =
        Math.abs((long) data.records().size() - outcomes.size())
            + Math.abs((long) data.records().size() - seen.size());

    // No invoice is used twice
    Set<Long> used = new HashSet<>();
    for (MatchOutcome o : outcomes) {
      if (o.result() == Result.MATCHED && !used.add(o.invoiceId())) {
        found.invoicesUsedTwice++;
      }
    }

    // The same answer in any order
    Map<Long, String> expected = signatures(outcomes);
    List<PurchaseLine> shuffledRecords = new ArrayList<>(data.records());
    List<InvoiceLine> shuffledInvoices = new ArrayList<>(data.invoices());
    Random random = new Random(seed);
    Collections.shuffle(shuffledRecords, random);
    Collections.shuffle(shuffledInvoices, random);
    Map<Long, String> inAnotherOrder =
        signatures(Matcher.match(shuffledRecords, shuffledInvoices).outcomes());
    if (!inAnotherOrder.equals(expected)) {
      found.monthsWithAnotherAnswerInAnotherOrder = 1;
      found.examples.add("seed " + seed + ": another answer in another order");
    }

    // Approving half of the matched records changes no other result
    List<MatchOutcome> matched =
        outcomes.stream().filter(o -> o.result() == Result.MATCHED).toList();
    Set<Long> approvedRecords = new HashSet<>();
    Set<Long> approvedInvoices = new HashSet<>();
    for (int i = 0; i < matched.size(); i += 2) {
      approvedRecords.add(matched.get(i).purchaseId());
      approvedInvoices.add(matched.get(i).invoiceId());
    }
    List<PurchaseLine> rest =
        data.records().stream().filter(r -> !approvedRecords.contains(r.id())).toList();
    List<InvoiceLine> afterApproval = new ArrayList<>();
    for (InvoiceLine i : data.invoices()) {
      afterApproval.add(
          new InvoiceLine(
              i.id(),
              i.supplierTin(),
              i.number(),
              i.net(),
              i.vat(),
              i.netLeft(),
              i.vatLeft(),
              approvedInvoices.contains(i.id())));
    }
    Map<Long, String> after = signatures(Matcher.match(rest, afterApproval).outcomes());
    Map<Long, String> before = new HashMap<>(expected);
    before.keySet().removeAll(approvedRecords);
    if (!after.equals(before)) {
      found.monthsWhereApprovingHalfChangedAnother = 1;
      for (Map.Entry<Long, String> e : before.entrySet()) {
        if (!e.getValue().equals(after.get(e.getKey())) && found.examples.size() < 5) {
          found.examples.add(
              "seed "
                  + seed
                  + ": record "
                  + e.getKey()
                  + " was "
                  + e.getValue()
                  + ", then "
                  + after.get(e.getKey()));
        }
      }
    }
    return found;
  }

  /** What an outcome says, so that two outcomes can be compared. */
  private static Map<Long, String> signatures(List<MatchOutcome> outcomes) {
    Map<Long, String> signatures = new HashMap<>();
    for (MatchOutcome o : outcomes) {
      signatures.put(
          o.purchaseId(),
          o.reason()
              + "/"
              + o.difference()
              + "/"
              + o.invoiceId()
              + "/"
              + o.couldBeIds()
              + "/"
              + o.couldBe());
    }
    return signatures;
  }
}
