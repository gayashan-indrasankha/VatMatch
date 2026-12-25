package lk.vatmatch.demo.generator;

/** One kind of case for each record, in the order of the table in docs/quality.md. */
public enum CaseKind {
  SAME_NUMBER(RightAnswer.MATCH),
  WRITTEN_DIFFERENTLY(RightAnswer.MATCH),
  SHORTENED(RightAnswer.MATCH),
  ONE_SLIP(RightAnswer.MATCH),
  TWO_SLIPS_OR_UNRELATED(RightAnswer.PERSON_DECIDES),
  WRONG_AMOUNT(RightAnswer.AMOUNT_DIFFERS),
  CREDIT_NOTE_NOT_DEDUCTED(RightAnswer.AMOUNT_DIFFERS),
  ENTERED_TWICE(RightAnswer.ONE_MATCH_ONE_DUPLICATE),
  WRONG_SUPPLIER(RightAnswer.NO_MATCH),
  NOT_REPORTED(RightAnswer.NOT_REPORTED);

  private final RightAnswer answer;

  CaseKind(RightAnswer answer) {
    this.answer = answer;
  }

  public RightAnswer answer() {
    return answer;
  }
}
