package lk.vatmatch.review;

import java.math.BigDecimal;

/**
 * The sentences of "5. Say why" in docs/design.md. The server writes them, so every screen agrees.
 */
final class Messages {

  private Messages() {}

  /** What the invoice behind the result looks like, or null when there is none. */
  record Invoice(
      String number, BigDecimal netLeft, BigDecimal vatLeft, BigDecimal net, BigDecimal vat) {}

  static String of(
      String reason,
      String differs,
      BigDecimal net,
      BigDecimal vat,
      Invoice invoice,
      String otherRecord) {
    return switch (reason) {
      case "SAME_NUMBER" -> "The number and amounts are the same.";
      case "SHORT_NUMBER" ->
          "Your number is a short form of " + invoice.number() + ", and the amounts agree.";
      case "MISTYPED_NUMBER" ->
          "Your number is one slip away from "
              + invoice.number()
              + ", the only invoice with this amount.";
      case "AMOUNTS_DIFFER" -> amountsDiffer(differs, net, vat, invoice);
      case "CREDIT_NOTE_NOT_DEDUCTED" ->
          "A credit note took "
              + Amounts.rupees(invoice.net().subtract(invoice.netLeft()))
              + " net and "
              + Amounts.rupees(invoice.vat().subtract(invoice.vatLeft()))
              + " VAT off this invoice. Your record has the full amount.";
      case "INVOICE_ALREADY_USED" ->
          (otherRecord == null ? "Another record" : otherRecord) + " already uses this invoice.";
      case "SEVERAL_INVOICES_FIT" -> "More than one invoice fits this record.";
      case "SEVERAL_RECORDS_FIT" -> "More than one of your records could be this invoice.";
      case "NUMBER_AND_AMOUNT_DISAGREE" ->
          "The number points to one invoice and the amount to another.";
      case "OTHER_SUPPLIER_FITS" -> "Another supplier has an invoice with this number and amount.";
      case "ONLY_AMOUNT_FITS" -> "An invoice has this amount, but its number is different.";
      case "NOTHING_FOUND" -> "No invoice fits. Check your record first, then ask the supplier.";
      default -> throw new IllegalStateException("Unknown reason " + reason);
    };
  }

  private static String amountsDiffer(String differs, BigDecimal net, BigDecimal vat, Invoice i) {
    String start = "The number fits, but the supplier says ";
    return switch (differs) {
      case "NET" ->
          start + Amounts.rupees(i.netLeft()) + " net and you say " + Amounts.rupees(net) + " net.";
      case "VAT" ->
          start + Amounts.rupees(i.vatLeft()) + " VAT and you say " + Amounts.rupees(vat) + " VAT.";
      default ->
          start
              + Amounts.rupees(i.netLeft())
              + " net and "
              + Amounts.rupees(i.vatLeft())
              + " VAT, and you say "
              + Amounts.rupees(net)
              + " net and "
              + Amounts.rupees(vat)
              + " VAT.";
    };
  }
}
