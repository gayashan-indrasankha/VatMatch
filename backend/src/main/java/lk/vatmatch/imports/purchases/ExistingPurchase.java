package lk.vatmatch.imports.purchases;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

/** A purchase record that is already saved, as far as an upload needs to know it. */
public record ExistingPurchase(
    String recordRef,
    YearMonth claimMonth,
    boolean approved,
    String supplierTin,
    String invoiceNumber,
    LocalDate invoiceDate,
    BigDecimal net,
    BigDecimal vat) {}
