package lk.vatmatch.matching;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** One unapproved purchase record, as the matcher needs it. */
public record PurchaseLine(
    long id,
    String recordRef,
    String supplierTin,
    String invoiceNumber,
    LocalDate invoiceDate,
    BigDecimal net,
    BigDecimal vat) {

  public PurchaseLine {
    Objects.requireNonNull(recordRef);
    Objects.requireNonNull(supplierTin);
    Objects.requireNonNull(invoiceNumber);
    Objects.requireNonNull(invoiceDate);
    Objects.requireNonNull(net);
    Objects.requireNonNull(vat);
  }
}
