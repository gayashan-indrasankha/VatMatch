package lk.vatmatch.speed;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import lk.vatmatch.demo.generator.CaseKind;
import lk.vatmatch.demo.generator.RecordAnswer;
import lk.vatmatch.demo.generator.RightAnswer;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.MatchOutcome;
import lk.vatmatch.matching.Matching;
import lk.vatmatch.matching.Reason;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Q3")
class AnswerTallyTest {

  private static final InvoiceLine INVOICE =
      new InvoiceLine(
          1,
          "999100001",
          "INV-1",
          new BigDecimal("100.00"),
          new BigDecimal("18.00"),
          new BigDecimal("100.00"),
          new BigDecimal("18.00"),
          false);

  private static AnswerTally tally(RightAnswer answer, String number) {
    RecordAnswer right =
        new RecordAnswer("PV-1", CaseKind.values()[0], answer, "999100001", number, null);
    MatchOutcome matched = new MatchOutcome(1, Reason.SAME_NUMBER, null, 1L, List.of(), 0);
    return AnswerTally.of(
        List.of(right), List.of(INVOICE), new Matching(List.of(matched), List.of()));
  }

  @Test
  void countsAMatchToTheNamedInvoiceAsRightWhenTheAnswerIsAMatch() {
    assertThat(tally(RightAnswer.MATCH, "INV-1")).isEqualTo(new AnswerTally(1, 1, 1, 0));
  }

  @Test
  void countsAMatchToTheNamedInvoiceAsWrongWhenTheRightAnswerIsAmountDiffers() {
    assertThat(tally(RightAnswer.AMOUNT_DIFFERS, "INV-1").matchedWrong()).isEqualTo(1);
  }

  @Test
  void countsAMatchAsWrongWhenTheRightAnswerIsNotReported() {
    assertThat(tally(RightAnswer.NOT_REPORTED, "INV-1").matchedWrong()).isEqualTo(1);
  }

  @Test
  void countsAMatchToAnotherInvoiceAsWrong() {
    assertThat(tally(RightAnswer.MATCH, "INV-2").matchedWrong()).isEqualTo(1);
  }
}
