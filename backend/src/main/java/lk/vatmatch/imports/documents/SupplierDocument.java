package lk.vatmatch.imports.documents;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * The fields of the contract in "Supplier documents (R3, R4, R5)" in docs/design.md.
 *
 * @param fileName where it came from, for showing only. It is never used as a path
 * @param creditedInvoiceNumber the invoice a credit note reduces, and null for an invoice
 */
public record SupplierDocument(
    String fileName,
    DocumentType type,
    String number,
    LocalDate issueDate,
    String supplierTin,
    String supplierName,
    BigDecimal net,
    BigDecimal vat,
    String creditedInvoiceNumber) {

  public SupplierDocument {
    // The name comes from a stranger, and PostgreSQL text cannot hold U+0000.
    fileName = fileName.replaceAll("\\p{Cntrl}", "?");
    if (fileName.length() > 200) {
      fileName = fileName.substring(0, 200);
    }
  }

  /** What two files must share to be the same document: supplier, type and number. */
  String key() {
    return supplierTin + "|" + type + "|" + number;
  }

  /** What may not differ between two files of the same document. */
  boolean sameContentAs(SupplierDocument other) {
    return issueDate.equals(other.issueDate)
        && net.compareTo(other.net) == 0
        && vat.compareTo(other.vat) == 0
        && java.util.Objects.equals(creditedInvoiceNumber, other.creditedInvoiceNumber);
  }
}
