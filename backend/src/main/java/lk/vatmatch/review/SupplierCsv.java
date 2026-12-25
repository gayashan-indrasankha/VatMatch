package lk.vatmatch.review;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The supplier list as a CSV file (R12, T9). A spreadsheet runs a cell that starts with =, +, -, @,
 * a tab or a line break as a formula, so every such cell gets a ' in front, and every cell is put
 * in quotes. The rule is for every cell, because a supplier's name and invoice number come from a
 * file that a stranger wrote, and a negative amount starts with a minus too.
 */
final class SupplierCsv {

  private static final List<String> HEADER =
      List.of(
          "Supplier TIN",
          "Supplier",
          "Record",
          "Our invoice number",
          "Invoice date",
          "Our net",
          "Our VAT",
          "What to check",
          "Your invoice number",
          "Your net",
          "Your VAT",
          "Message");

  private SupplierCsv() {}

  static String cell(String value) {
    String text = value == null ? "" : value;
    if (!text.isEmpty() && "=+-@\t\r\n".indexOf(text.charAt(0)) >= 0) {
      text = "'" + text;
    }
    return '"' + text.replace("\"", "\"\"") + '"';
  }

  private static void line(StringBuilder out, List<String> cells) {
    for (int at = 0; at < cells.size(); at++) {
      if (at > 0) {
        out.append(',');
      }
      out.append(cell(cells.get(at)));
    }
    out.append("\r\n");
  }

  static byte[] write(List<SupplierListController.SupplierToAsk> list) {
    StringBuilder out = new StringBuilder();
    line(out, HEADER);
    for (SupplierListController.SupplierToAsk supplier : list) {
      for (SupplierListController.Entry entry : supplier.records()) {
        line(
            out,
            java.util.Arrays.asList(
                supplier.supplierTin(),
                supplier.supplierName(),
                entry.recordRef(),
                entry.invoiceNumber(),
                entry.invoiceDate().toString(),
                entry.net(),
                entry.vat(),
                entry.result().name(),
                entry.supplierInvoiceNumber(),
                entry.supplierNet(),
                entry.supplierVat(),
                entry.message()));
      }
    }
    return out.toString().getBytes(StandardCharsets.UTF_8);
  }
}
