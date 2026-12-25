package lk.vatmatch.demo.generator;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One supplier document, an invoice or a credit note.
 *
 * @param creditedNumber the invoice that a credit note reduces, or null for an invoice
 */
public record GeneratedDocument(
    String fileName,
    boolean creditNote,
    String supplierTin,
    String supplierName,
    String number,
    LocalDate issueDate,
    BigDecimal net,
    BigDecimal vat,
    String creditedNumber) {}
