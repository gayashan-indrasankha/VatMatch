package lk.vatmatch.imports.purchases;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One good row of the file. Amounts have two decimals. */
public record PurchaseRow(
    int line,
    String recordRef,
    String supplierTin,
    String supplierName,
    String invoiceNumber,
    LocalDate invoiceDate,
    BigDecimal net,
    BigDecimal vat) {}
