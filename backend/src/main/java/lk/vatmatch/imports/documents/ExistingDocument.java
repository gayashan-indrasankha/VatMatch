package lk.vatmatch.imports.documents;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A supplier document that is already saved, with what two files must share to be the same. */
record ExistingDocument(
    String supplierTin,
    DocumentType type,
    String number,
    LocalDate issueDate,
    BigDecimal net,
    BigDecimal vat,
    String creditedInvoiceNumber) {

  String key() {
    return supplierTin + "|" + type + "|" + number;
  }

  boolean sameContentAs(SupplierDocument document) {
    return issueDate.equals(document.issueDate())
        && net.compareTo(document.net()) == 0
        && vat.compareTo(document.vat()) == 0
        && java.util.Objects.equals(creditedInvoiceNumber, document.creditedInvoiceNumber());
  }
}
