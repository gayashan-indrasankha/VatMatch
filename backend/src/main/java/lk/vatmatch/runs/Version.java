package lk.vatmatch.runs;

/**
 * The schema RecordVersion of docs/api.yaml: a record with its result at one moment. Money is text
 * with two decimals. It is saved as it is in record_change.before and record_change.after.
 */
record Version(
    String supplierTin,
    String invoiceNumber,
    String invoiceDate,
    String net,
    String vat,
    String result,
    String reason,
    String difference,
    String matchedNumber,
    String netLeft,
    String vatLeft) {

  /** True when the company's own values are the same, whatever the result says. */
  boolean sameValues(Version other) {
    return supplierTin.equals(other.supplierTin)
        && invoiceNumber.equals(other.invoiceNumber)
        && invoiceDate.equals(other.invoiceDate)
        && net.equals(other.net)
        && vat.equals(other.vat);
  }
}
