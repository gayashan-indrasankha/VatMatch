package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.util.Objects;

/** One supplier invoice with the amounts that are left on it after credit notes. */
public record InvoiceLine(
    long id,
    String supplierTin,
    String number,
    BigDecimal net,
    BigDecimal vat,
    BigDecimal netLeft,
    BigDecimal vatLeft,
    boolean usedByApprovedRecord) {

  public InvoiceLine {
    Objects.requireNonNull(supplierTin);
    Objects.requireNonNull(number);
    Objects.requireNonNull(net);
    Objects.requireNonNull(vat);
    Objects.requireNonNull(netLeft);
    Objects.requireNonNull(vatLeft);
  }
}
