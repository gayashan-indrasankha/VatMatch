package lk.vatmatch.demo.generator;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One row of the purchase file, with the columns of docs/design.md. */
public record GeneratedRecord(
    String recordRef,
    String supplierTin,
    String supplierName,
    String invoiceNumber,
    LocalDate invoiceDate,
    BigDecimal net,
    BigDecimal vat) {}
