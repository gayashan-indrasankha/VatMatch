package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Short ways to build made-up records and invoices for the matcher tests. */
final class Lines {

  static final String A = "999100001";
  static final String B = "999100002";

  private Lines() {}

  static BigDecimal d(String amount) {
    return new BigDecimal(amount);
  }

  /** The id is the number in the reference, so PV-1004 has the id 1004. */
  static PurchaseLine record(String ref, String tin, String number, String net, String vat) {
    return record(ref, tin, number, "2026-10-05", net, vat);
  }

  static PurchaseLine record(
      String ref, String tin, String number, String date, String net, String vat) {
    long id = Long.parseLong(ref.substring(ref.indexOf('-') + 1));
    return new PurchaseLine(id, ref, tin, number, LocalDate.parse(date), d(net), d(vat));
  }

  /** An invoice with nothing taken off. The id is made from the position in the list. */
  static InvoiceLine invoice(long id, String tin, String number, String net, String vat) {
    return new InvoiceLine(id, tin, number, d(net), d(vat), d(net), d(vat), false);
  }

  static InvoiceLine afterCreditNote(InvoiceLine invoice, String creditNet, String creditVat) {
    return new InvoiceLine(
        invoice.id(),
        invoice.supplierTin(),
        invoice.number(),
        invoice.net(),
        invoice.vat(),
        invoice.netLeft().subtract(d(creditNet)),
        invoice.vatLeft().subtract(d(creditVat)),
        invoice.usedByApprovedRecord());
  }

  static InvoiceLine approved(InvoiceLine invoice) {
    return new InvoiceLine(
        invoice.id(),
        invoice.supplierTin(),
        invoice.number(),
        invoice.net(),
        invoice.vat(),
        invoice.netLeft(),
        invoice.vatLeft(),
        true);
  }

  static Matching match(List<PurchaseLine> records, List<InvoiceLine> invoices) {
    return Matcher.match(records, invoices);
  }

  static MatchOutcome of(Matching matching, long purchaseId) {
    return matching.outcomes().stream()
        .filter(o -> o.purchaseId() == purchaseId)
        .findFirst()
        .orElseThrow();
  }
}
