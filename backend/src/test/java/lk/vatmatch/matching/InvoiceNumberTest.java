package lk.vatmatch.matching;

import static lk.vatmatch.matching.InvoiceNumber.Kind.DIFFERENT;
import static lk.vatmatch.matching.InvoiceNumber.Kind.MISTYPED;
import static lk.vatmatch.matching.InvoiceNumber.Kind.SAME;
import static lk.vatmatch.matching.InvoiceNumber.Kind.SHORT_FORM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.List;
import lk.vatmatch.matching.InvoiceNumber.Kind;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@Tag("R6")
class InvoiceNumberTest {

  private static final String INVOICE = "26OCT_COL_00125";

  private static Kind kind(String typed, String invoice) {
    return InvoiceNumber.tidy(typed).kindAgainst(InvoiceNumber.tidy(invoice));
  }

  private static List<String> groups(String typed) {
    return InvoiceNumber.tidy(typed).groups();
  }

  // Step 1: tidy

  @Test
  void splitsTheDesignExampleIntoGroups() {
    assertThat(groups(INVOICE)).containsExactly("26", "OCT", "COL", "125");
  }

  @Test
  void usesCapitalsAndIgnoresSeparators() {
    assertThat(groups("26oct-col 125")).containsExactly("26", "OCT", "COL", "125");
  }

  @Test
  void splitsWhereLettersMeetDigitsWithoutAnySeparator() {
    assertThat(groups("INV9913")).containsExactly("INV", "9913");
  }

  @Test
  void dropsZerosAtTheStartOfADigitGroupOnly() {
    assertThat(groups("007-X-1050")).containsExactly("7", "X", "1050");
  }

  @Test
  void aGroupOfOnlyZerosBecomesOneZero() {
    assertThat(groups("A-000")).containsExactly("A", "0");
    assertThat(groups("0")).containsExactly("0");
  }

  @Test
  void lettersAndDigitsOutsideTheAsciiRangesOnlySeparate() {
    // e with acute, a Sinhala letter, a full-width digit, the Kelvin sign and sharp s
    assertThat(groups("AéB")).containsExactly("A", "B");
    assertThat(groups("A\u0D9AB")).containsExactly("A", "B");
    assertThat(groups("1\uFF12" + "3")).containsExactly("1", "3");
    assertThat(groups("A\u212AB")).containsExactly("A", "B");
    assertThat(groups("stra\u00DFe")).containsExactly("STRA", "E");
  }

  @Test
  void aNumberWithoutLettersOrDigitsHasNoGroupsAndMatchesNothing() {
    assertThat(groups("--- ")).isEmpty();
    assertThat(groups("")).isEmpty();
    assertThat(kind("---", "---")).isEqualTo(DIFFERENT);
    assertThat(kind("---", INVOICE)).isEqualTo(DIFFERENT);
    assertThat(kind(INVOICE, "---")).isEqualTo(DIFFERENT);
  }

  @Test
  void nameTheLastGroup() {
    assertThat(InvoiceNumber.tidy(INVOICE).lastGroup()).isEqualTo("125");
    assertThat(InvoiceNumber.tidy("-").lastGroup()).isNull();
  }

  // Step 2: the examples of the design table

  @ParameterizedTest
  @CsvSource({"26oct-col-125", "26OCT_COL_00125", "26 OCT COL 125"})
  void sameWhenAllGroupsAreEqual(String typed) {
    assertThat(kind(typed, INVOICE)).isEqualTo(SAME);
  }

  @ParameterizedTest
  @CsvSource({"COL-00125", "125", "26-125", "26OCT125", "OCT_125", "26 COL 125"})
  void shortFormWhenGroupsAreLeftOutInOrderAndTheLastIsEqual(String typed) {
    assertThat(kind(typed, INVOICE)).isEqualTo(SHORT_FORM);
  }

  @Test
  void mistypedWhenOneGroupHasOneSlip() {
    assertThat(kind("26OCT_COL_00152", INVOICE)).isEqualTo(MISTYPED);
  }

  // The numbers of the worked examples in the design

  @Test
  void theWorkedExamplesOfTheDesign() {
    assertThat(kind("26OCT_COL_00125", "26OCT_COL_00125")).isEqualTo(SAME);
    assertThat(kind("26oct-col-126", "26OCT_COL_00126")).isEqualTo(SAME);
    assertThat(kind("126", "26OCT_KAN_00126")).isEqualTo(SHORT_FORM);
    assertThat(kind("26OCT_COL_00113", "26OCT_COL_00131")).isEqualTo(MISTYPED);
    assertThat(kind("26OCT_COL_00170", "26OCT_COL_00171")).isEqualTo(MISTYPED);
    assertThat(kind("INV 9913", "26OCT_COL_00160")).isEqualTo(DIFFERENT);
    assertThat(kind("26OCT_COL_00200", "26OCT_COL_00190")).isEqualTo(DIFFERENT);
    assertThat(kind("26OCT_GAL_00021", "26OCT_GAL_00011")).isEqualTo(MISTYPED);
    assertThat(kind("A-1", "A-01")).isEqualTo(SAME);
  }

  // Short form, more cases

  @Test
  void shortFormNeedsTheLastGroupToBeEqual() {
    assertThat(kind("26-OCT", INVOICE)).isEqualTo(DIFFERENT);
    assertThat(kind("COL", INVOICE)).isEqualTo(DIFFERENT);
  }

  @Test
  void shortFormNeedsTheSameOrder() {
    assertThat(kind("COL-OCT-125", INVOICE)).isEqualTo(DIFFERENT);
    assertThat(kind("125-125", INVOICE)).isEqualTo(DIFFERENT);
  }

  @Test
  void shortFormIsOnlyOneWay() {
    assertThat(kind(INVOICE, "125")).isEqualTo(DIFFERENT);
    assertThat(kind(INVOICE, "COL-125")).isEqualTo(DIFFERENT);
  }

  @Test
  void shortFormFindsAnOrderedChoiceEvenWhenAGroupRepeats() {
    assertThat(kind("A-B-1", "A-B-A-B-1")).isEqualTo(SHORT_FORM);
    assertThat(kind("B-A-1", "A-B-A-B-1")).isEqualTo(SHORT_FORM);
    assertThat(kind("B-B-B-1", "A-B-A-B-1")).isEqualTo(DIFFERENT);
  }

  @Test
  void aShortFormOfAZeroNumberKeepsTheZero() {
    assertThat(kind("0", "A-000")).isEqualTo(SHORT_FORM);
  }

  // Mistyped, one test for each kind of slip

  @ParameterizedTest
  @CsvSource({
    "123,124", // a character changed
    "123,1243", // extra character in the invoice, so one missing in the record
    "1243,123", // extra character in the record
    "123,213", // two neighbours swapped
    "123,132",
    "12,21",
    "OCT,OCR",
    "OCT,OT",
    "OCT,OCTT",
    "OCT,OTC",
    "1,2",
    "1,12",
    "12,1"
  })
  void oneSlipInAGroupIsMistyped(String typed, String invoice) {
    assertThat(kind("X-" + typed, "X-" + invoice)).isEqualTo(MISTYPED);
    assertThat(kind(typed, invoice)).isEqualTo(MISTYPED);
  }

  @ParameterizedTest
  @CsvSource({
    "123,456", // three changed
    "123,145", // two changed
    "123,321", // not neighbours
    "123,12345", // two extra
    "123,1", // two missing
    "1234,2143" // two swaps
  })
  void moreThanOneSlipInAGroupIsNotMistyped(String typed, String invoice) {
    assertThat(kind("X-" + typed, "X-" + invoice)).isNotEqualTo(MISTYPED);
  }

  @Test
  void twoNeighboursSwappedAtTheEndOfAGroup() {
    assertThat(kind("1243", "1234")).isEqualTo(MISTYPED);
    assertThat(kind("2134", "1234")).isEqualTo(MISTYPED);
  }

  @Test
  void slipsAreOnlyCountedAfterZerosAreDropped() {
    assertThat(kind("00152", "125")).isEqualTo(MISTYPED);
    assertThat(kind("0125", "125")).isEqualTo(SAME);
  }

  @Test
  void twoSlipsInTwoDifferentGroupsAreNotMistyped() {
    assertThat(kind("26OCT_COL_00152", "26OCT_CLO_00125")).isEqualTo(DIFFERENT);
    assertThat(kind("27OCT_COL_00152", INVOICE)).isEqualTo(DIFFERENT);
  }

  @Test
  void mistypedNeedsTheSameNumberOfGroups() {
    assertThat(kind("COL_00152", INVOICE)).isEqualTo(DIFFERENT);
    assertThat(kind("26OCT_COL_00152_1", INVOICE)).isEqualTo(DIFFERENT);
    // one slip that would merge two groups into one is a different count of groups
    assertThat(kind("A-1", "A1X")).isEqualTo(DIFFERENT);
  }

  @Test
  void aSingleLetterSlipInTheLettersIsMistyped() {
    assertThat(kind("26OCT_COK_00125", INVOICE)).isEqualTo(MISTYPED);
  }

  @Test
  void isOneSlipIsFalseForEqualTexts() {
    assertThat(InvoiceNumber.isOneSlip("12", "12")).isFalse();
    assertThat(InvoiceNumber.isOneSlip("", "")).isFalse();
  }

  @ParameterizedTest
  @CsvSource({"123,24", "123,14", "123,34", "24,123", "ABC,XB", "12,3", "1,23"})
  void groupsOfDifferentLengthWithMoreThanOneDifferenceAreNoSlip(String a, String b) {
    assertThat(InvoiceNumber.isOneSlip(a, b)).isFalse();
  }

  @Test
  void theCheckForEachKindAnswersFalseForEqualNumbers() {
    InvoiceNumber number = InvoiceNumber.tidy(INVOICE);
    assertThat(number.isShortFormOf(InvoiceNumber.tidy(INVOICE))).isFalse();
    assertThat(number.isOneSlipFrom(InvoiceNumber.tidy(INVOICE))).isFalse();
  }

  @Test
  void charactersNextToTheAsciiRangesAreSeparators() {
    // before and after 0-9, A-Z and a-z in the character table: / : @ [ ` {
    assertThat(groups("1/2:3")).containsExactly("1", "2", "3");
    assertThat(groups("A@B[C`D{E")).containsExactly("A", "B", "C", "D", "E");
    assertThat(groups("0-9-A-Z-a-z")).containsExactly("0", "9", "A", "Z", "A", "Z");
    assertThat(groups("az")).containsExactly("AZ");
  }

  // Speed: linear in the length

  /**
   * The limit is about ten times what the linear code needs on a slow computer. Work that grows
   * with the square of the length would need minutes for these sizes.
   */
  private static final Duration LIMIT = Duration.ofSeconds(2);

  @Test
  void aVeryLongGroupWithOneSlipIsComparedInTimeThatGrowsWithItsLength() {
    String digits = "1".repeat(1_000_000);
    assertTimeoutPreemptively(
        LIMIT,
        () -> {
          InvoiceNumber a = InvoiceNumber.tidy("A-" + digits + "2");
          InvoiceNumber b = InvoiceNumber.tidy("A-" + digits + "3");
          assertThat(a.kindAgainst(b)).isEqualTo(MISTYPED);
          InvoiceNumber shorter = InvoiceNumber.tidy("A-" + digits);
          InvoiceNumber longer = InvoiceNumber.tidy("A-" + digits + "1");
          assertThat(shorter.kindAgainst(longer)).isEqualTo(MISTYPED);
        });
  }

  @Test
  void aShortFormAndASameNumberWithManyGroupsAreComparedInTimeThatGrowsWithTheirLength() {
    // 100,000 groups in the invoice, and 50,000 in the record
    String invoiceText = "A1".repeat(50_000);
    String recordText = "A1".repeat(25_000);
    String otherText = "B1".repeat(25_000);
    assertTimeoutPreemptively(
        LIMIT,
        () -> {
          InvoiceNumber invoice = InvoiceNumber.tidy(invoiceText);
          assertThat(InvoiceNumber.tidy(recordText).kindAgainst(invoice)).isEqualTo(SHORT_FORM);
          assertThat(InvoiceNumber.tidy(otherText).kindAgainst(invoice)).isEqualTo(DIFFERENT);
          assertThat(invoice.kindAgainst(invoice)).isEqualTo(SAME);
        });
  }
}
