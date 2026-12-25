package lk.vatmatch.evaluation;

import java.util.List;
import java.util.Map;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.PurchaseLine;

/** One way to match records with invoices. All methods get the same two lists. */
interface MatchingMethod {

  String name();

  /** One verdict for every record, by the id of the record. */
  Map<Long, Verdict> run(List<PurchaseLine> records, List<InvoiceLine> invoices);
}
