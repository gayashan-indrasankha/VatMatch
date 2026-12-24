package lk.vatmatch.matching;

/** One row of the table in "5. Say why" in docs/design.md. */
public enum Reason {
  SAME_NUMBER(Result.MATCHED),
  SHORT_NUMBER(Result.MATCHED),
  MISTYPED_NUMBER(Result.MATCHED),
  AMOUNTS_DIFFER(Result.AMOUNT_DIFFERS),
  CREDIT_NOTE_NOT_DEDUCTED(Result.AMOUNT_DIFFERS),
  INVOICE_ALREADY_USED(Result.POSSIBLE_DUPLICATE),
  SEVERAL_INVOICES_FIT(Result.UNCLEAR),
  SEVERAL_RECORDS_FIT(Result.UNCLEAR),
  NUMBER_AND_AMOUNT_DISAGREE(Result.UNCLEAR),
  OTHER_SUPPLIER_FITS(Result.UNCLEAR),
  ONLY_AMOUNT_FITS(Result.UNCLEAR),
  NOTHING_FOUND(Result.NOT_REPORTED);

  private final Result result;

  Reason(Result result) {
    this.result = result;
  }

  public Result result() {
    return result;
  }
}
