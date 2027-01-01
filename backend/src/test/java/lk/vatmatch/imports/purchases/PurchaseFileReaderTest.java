package lk.vatmatch.imports.purchases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@Tag("R1")
class PurchaseFileReaderTest {

  private static final String HEADER =
      "record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount\n";
  private static final String GOOD = "PV-1,999100001,Sample Ltd,INV-1,2026-10-05,10000.00,1800.00";

  private final PurchaseFileReader reader = new PurchaseFileReader();

  private PurchaseFile read(String body) {
    return reader.read(HEADER + body);
  }

  /** Replaces one cell of the good row. */
  private static String with(int column, String value) {
    String[] cells = GOOD.split(",", -1);
    cells[column] = value.contains(",") ? "\"" + value + "\"" : value;
    return String.join(",", cells);
  }

  @Test
  void readsAGoodRowWithTwoDecimals() {
    var file = read("PV-1,999100001,Sample Ltd,INV-1,2026-10-05,10000,1800.5");

    assertThat(file.problems()).isEmpty();
    var row = file.rows().get(0);
    assertThat(row.line()).isEqualTo(2);
    assertThat(row.net()).isEqualTo(new BigDecimal("10000.00"));
    assertThat(row.vat()).isEqualTo(new BigDecimal("1800.50"));
    assertThat(row.invoiceDate()).isEqualTo(LocalDate.of(2026, 10, 5));
  }

  @ParameterizedTest(name = "{0} = [{1}] is good")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          0 | 12345678901234567890123456789012345678 90
          1 | 123456789
          2 | S
          3 | 0
          3 | a
          3 | ---7---
          4 | 2024-02-29
          5 | 9999999999999.99
          5 | 0.01
          6 | 0.01
          """)
  void acceptsTheEdgeOfEachRule(int column, String value) {
    var file = read(with(column, value.replace(" ", "")));

    assertThat(file.problems()).isEmpty();
  }

  @ParameterizedTest(name = "{0} = [{1}] is rejected with: {2}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          0 | 12345678901234567890123456789012345678901 | record_ref must be
          0 |  | record_ref must be
          1 | 12345678 | supplier_tin must be 9 digits
          1 | 1234567890 | supplier_tin must be 9 digits
          1 | 12345678a | supplier_tin must be 9 digits
          2 |  | supplier_name must be
          3 |  | invoice_number must be
          3 | --- | invoice_number must be
          3 | é | invoice_number must be
          4 | 2026-02-30 | invoice_date must be a real date
          4 | 05/10/2026 | invoice_date must be a real date
          4 | 2026-1-5 | invoice_date must be a real date
          5 | 0 | net_amount must be above zero
          5 | -5.00 | net_amount must be above zero
          5 | 1,000.00 | net_amount must be above zero
          5 | 1.001 | net_amount must be above zero
          5 | 10000000000000.00 | net_amount must be above zero
          5 | abc | net_amount must be above zero
          6 | 0.00 | vat_amount must be above zero
          6 | 12.345 | vat_amount must be above zero
          """)
  void rejectsOnlyTheBadRowWithItsReason(int column, String value, String reason) {
    var file = read(with(column, value == null ? "" : value) + "\n" + "PV-2" + GOOD.substring(4));

    assertThat(file.rows()).extracting(PurchaseRow::line).containsExactly(3);
    assertThat(file.problems()).hasSize(1);
    assertThat(file.problems().get(0).line()).isEqualTo(2);
    assertThat(file.problems().get(0).problem()).contains(reason);
  }

  @Test
  void rejectsTooLongNamesAndNumbers() {
    var longName = "x".repeat(201);
    var longNumber = "1".repeat(41);

    var file = read(with(2, longName) + "\n" + with(3, longNumber).replace("PV-1", "PV-2"));

    assertThat(file.rows()).isEmpty();
    assertThat(file.problems())
        .extracting(RowProblem::problem)
        .anyMatch(p -> p.contains("supplier_name"))
        .anyMatch(p -> p.contains("invoice_number"));
  }

  @Test
  void listsEveryProblemOfOneRow() {
    var file = read("PV-1,12,,INV,x,0,0");

    assertThat(file.problems()).hasSize(1);
    assertThat(file.problems().get(0).problem())
        .contains("supplier_tin", "supplier_name", "invoice_date", "net_amount", "vat_amount");
  }

  @Test
  void rejectsARowWithTheWrongNumberOfColumns() {
    var file = read("PV-1,999100001,Sample Ltd\n" + GOOD.replace("PV-1", "PV-2"));

    assertThat(file.problems().get(0).problem()).contains("3 columns");
    assertThat(file.rows()).hasSize(1);
  }

  @Test
  void ignoresSpacesEmptyLinesAndTheBom() {
    var text =
        "\uFEFF"
            + HEADER
            + "\n  \n PV-1 , 999100001 , Sample Ltd ,INV-1, 2026-10-05 ,10.00, 1.80\r\n\r\n";

    var file = reader.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));

    assertThat(file.problems()).isEmpty();
    assertThat(file.rows()).hasSize(1);
    assertThat(file.rows().get(0).recordRef()).isEqualTo("PV-1");
    assertThat(file.rows().get(0).line()).isEqualTo(4);
    assertThat(file.rowCount()).isEqualTo(1);
  }

  @Test
  void readsQuotedCellsWithCommasAndQuotes() {
    var file = read("PV-1,999100001,\"Lanka, \"\"Best\"\" Ltd\",INV-1,2026-10-05,10.00,1.80");

    assertThat(file.rows().get(0).supplierName()).isEqualTo("Lanka, \"Best\" Ltd");
  }

  @Test
  void rejectsTheRowWhenTextFollowsAClosingQuote() {
    var file =
        read(
            "PV-1,999100001,\"Sample\"x,INV-1,2026-10-05,10.00,1.80\n"
                + GOOD.replace("PV-1", "PV-2"));

    assertThat(file.problems()).hasSize(1);
    assertThat(file.rows()).hasSize(1);
  }

  @Test
  void rejectsEveryRowThatSharesARecordRef() {
    var file =
        read(GOOD + "\n" + GOOD.replace("INV-1", "INV-2") + "\n" + GOOD.replace("PV-1", "PV-9"));

    assertThat(file.rows()).extracting(PurchaseRow::recordRef).containsExactly("PV-9");
    assertThat(file.problems()).extracting(RowProblem::line).containsExactly(2, 3);
    assertThat(file.problems().get(0).problem()).contains("also on line 3");
  }

  @Test
  @Tag("T21")
  void namesOnlyFewOtherLinesWhenManyRowsShareARecordRef() {
    // 10,000 rows with one record_ref used to give 10,000 sentences that each list 9,999 lines.
    var body = new StringBuilder();
    for (int i = 0; i < PurchaseFileReader.MAX_ROWS; i++) {
      body.append(GOOD).append('\n');
    }

    var file = read(body.toString());

    assertThat(file.problems()).hasSize(PurchaseFileReader.MAX_ROWS);
    long total = file.problems().stream().mapToLong(p -> p.problem().length()).sum();
    assertThat(total).isLessThan(2_000_000L);
    assertThat(file.problems().get(0).problem())
        .contains("also on line 3, 4, 5, 6, 7 and 9,994 more");
    assertThat(file.problems().get(9_999).problem()).contains("also on line 2");
  }

  @Test
  void keepsTheReasonOfABadRowThatAlsoRepeatsARecordRef() {
    var file = read(GOOD + "\n" + with(1, "12"));

    assertThat(file.rows()).isEmpty();
    assertThat(file.problems().get(1).problem()).contains("supplier_tin", "also on line 2");
  }

  @Test
  void refusesAWrongHeader() {
    assertThatThrownBy(() -> reader.read("record_ref,supplier_tin\n" + GOOD))
        .isInstanceOf(FileRefusedException.class)
        .hasMessageContaining("first line");
    assertThatThrownBy(() -> reader.read("")).isInstanceOf(FileRefusedException.class);
    assertThatThrownBy(() ->
            reader.read(
                "Record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount\n"))
        .isInstanceOf(FileRefusedException.class);
  }

  @Test
  void refusesTextThatIsNotUtf8AndNamesTheLine() {
    byte[] bytes = (HEADER + GOOD + "\n").getBytes(StandardCharsets.UTF_8);
    byte[] bad = (HEADER + GOOD + "\nPV-2,999100001,Caf").getBytes(StandardCharsets.UTF_8);
    byte[] all = java.util.Arrays.copyOf(bad, bad.length + 3);
    all[bad.length] = (byte) 0xE9; // Latin-1 e acute, not valid UTF-8 here
    all[bad.length + 1] = ',';
    all[bad.length + 2] = 'x';

    assertThat(bytes).isNotEmpty();
    assertThatThrownBy(() -> reader.read(new ByteArrayInputStream(all)))
        .isInstanceOfSatisfying(
            FileRefusedException.class,
            e -> {
              assertThat(e.line()).isEqualTo(3);
              assertThat(e.getMessage()).contains("UTF-8", "line 3");
            });
  }

  @Test
  void refusesMoreThanTenThousandRowsAtTheFirstOneOver() {
    String rows =
        IntStream.rangeClosed(1, 10_001)
            .mapToObj(i -> "PV-" + i + GOOD.substring(GOOD.indexOf(',')))
            .collect(Collectors.joining("\n"));

    assertThatThrownBy(() -> read(rows))
        .isInstanceOfSatisfying(
            FileRefusedException.class, e -> assertThat(e.line()).isEqualTo(10_002));
  }

  @Test
  void acceptsExactlyTenThousandRows() {
    String rows =
        IntStream.rangeClosed(1, 10_000)
            .mapToObj(i -> "PV-" + i + GOOD.substring(GOOD.indexOf(',')))
            .collect(Collectors.joining("\n"));

    assertThat(read(rows).rows()).hasSize(10_000);
  }

  @Test
  void refusesAQuoteThatIsNotClosedInItsOwnLineAndNamesTheLine() {
    assertThatThrownBy(() ->
            read(
                GOOD
                    + "\nPV-2,999100001,\"Sample Ltd,INV-2,2026-10-05,1.00,1.00\n"
                    + GOOD.replace("PV-1", "PV-3")))
        .isInstanceOfSatisfying(
            FileRefusedException.class,
            e -> {
              assertThat(e.line()).isEqualTo(3);
              assertThat(e.getMessage()).contains("line 3");
            });
  }

  @Test
  void rejectsOnlyTheRowWhenALineIsFarTooLongAndGoesOn() {
    var file = read("PV-1,999100001," + "x".repeat(5_000) + "\n" + GOOD.replace("PV-1", "PV-2"));

    assertThat(file.rows()).extracting(PurchaseRow::recordRef).containsExactly("PV-2");
    assertThat(file.problems()).hasSize(1);
    assertThat(file.problems().get(0).line()).isEqualTo(2);
    assertThat(file.problems().get(0).problem())
        .isEqualTo("This line is longer than 2000 characters");
    assertThat(file.rowCount()).isEqualTo(2);
  }

  @Test
  void aRejectedRowStillSaysWhichRecordRefItHad() {
    var file =
        read(
            "PV-1,999100001,\"Sample\"x,INV-1,2026-10-05,10.00,1.80\n"
                + "PV-2,999100001,"
                + "x".repeat(5_000));

    assertThat(file.problems()).extracting(RowProblem::recordRef).containsExactly("PV-1", "PV-2");
  }

  @Test
  void refusesALongQuotedCellThatRunsOverSeveralLines() {
    var text =
        "PV-1,999100001,\""
            + "x".repeat(3_000)
            + "\n"
            + GOOD.replace("PV-1", "PV-7")
            + "\n"
            + "y".repeat(3_000)
            + "\",INV,2026-10-05,1.00,1.00";

    assertThatThrownBy(() -> read(text))
        .isInstanceOfSatisfying(FileRefusedException.class, e -> assertThat(e.line()).isEqualTo(2));
  }

  @Test
  void looksAtEveryByteOfALineThatIsLongerThanWhatIsKept() {
    var text =
        "PV-1,999100001,\""
            + "é".repeat(9_000)
            + "\n"
            + GOOD.replace("PV-1", "PV-7")
            + "\n"
            + "y".repeat(9_000)
            + "\",INV,2026-10-05,1.00,1.00";

    assertThatThrownBy(() -> read(text))
        .isInstanceOfSatisfying(FileRefusedException.class, e -> assertThat(e.line()).isEqualTo(2));
  }

  @Test
  void refusesAQuoteThatOpensInTheEndOfALineThatIsLongerThanWhatIsKept() {
    var text = "PV-1,999100001," + "é".repeat(9_000) + ",\"open\n" + GOOD.replace("PV-1", "PV-7");

    assertThatThrownBy(() -> read(text))
        .isInstanceOfSatisfying(FileRefusedException.class, e -> assertThat(e.line()).isEqualTo(2));
  }

  @Test
  void refusesTextThatIsNotUtf8AfterTheKeptBytesOfALongLine() {
    byte[] start =
        (HEADER + GOOD + "\nPV-2,999100001," + "x".repeat(9_000)).getBytes(StandardCharsets.UTF_8);
    byte[] all = java.util.Arrays.copyOf(start, start.length + 3);
    all[start.length] = (byte) 0xE9; // not valid UTF-8 here
    all[start.length + 1] = ',';
    all[start.length + 2] = 'x';

    assertThatThrownBy(() -> reader.read(new ByteArrayInputStream(all)))
        .isInstanceOfSatisfying(FileRefusedException.class, e -> assertThat(e.line()).isEqualTo(3));
  }

  @Test
  void aCharacterCutByTheKeptBytesIsNotAnError() {
    // The 8,000 kept bytes end in the middle of a two-byte character.
    var file = read("PV-1,999100001,x" + "é".repeat(9_000) + "\n" + GOOD.replace("PV-1", "PV-2"));

    assertThat(file.problems()).extracting(RowProblem::line).containsExactly(2);
    assertThat(file.rows()).extracting(PurchaseRow::recordRef).containsExactly("PV-2");
  }

  @Test
  void aQuotedRecordRefWithSpacesIsReadWithoutThem() {
    var file = read("\" PV-1 \"" + GOOD.substring(4));

    assertThat(file.problems()).isEmpty();
    assertThat(file.rows().get(0).recordRef()).isEqualTo("PV-1");
  }

  @Test
  void aRecordRefAfterAnEmSpaceIsReadWithoutIt() {
    var file = read("\u2003PV-1" + GOOD.substring(4));

    assertThat(file.problems()).isEmpty();
    assertThat(file.rows().get(0).recordRef()).isEqualTo("PV-1");
  }

  @Test
  void rejectsBothRowsWhenTheSameRecordRefIsWrittenTwoWays() {
    var file = read(GOOD + "\n\"PV-1 \"" + GOOD.substring(4).replace("INV-1", "INV-2"));

    assertThat(file.rows()).isEmpty();
    assertThat(file.problems()).extracting(RowProblem::line).containsExactly(2, 3);
  }

  @Test
  void aRejectedRowWithASpacedQuotedRecordRefStillCountsForDuplicates() {
    var file = read("\" PV-1 \",12" + "\n" + GOOD);

    assertThat(file.rows()).isEmpty();
    assertThat(file.problems()).extracting(RowProblem::line).containsExactly(2, 3);
  }

  @Test
  void showsAControlCharacterOfARecordRefAsAQuestionMarkInTheReason() {
    var file = read(with(0, "PV\u00001") + "\n" + with(0, "PV\u00001").replace("INV-1", "INV-2"));

    assertThat(file.problems()).hasSize(2);
    assertThat(file.problems())
        .extracting(RowProblem::problem)
        .allSatisfy(p -> assertThat(p).contains("PV?1").doesNotContain("\u0000"));
  }

  @Test
  void aRowCsvDidNotReadKeepsTheSameRefAsOneItDid() {
    var file = read("\u2003PV-1,999100001,Sam\"s,INV-1,2026-10-05,10.00,1.80\n" + GOOD);

    assertThat(file.rows()).isEmpty();
    assertThat(file.problems()).extracting(RowProblem::recordRef).containsExactly("PV-1", "PV-1");
  }

  @Test
  void aQuotedRefWithAnEmSpaceIsTheSameOnRowsCsvReadAndOnesItDidNot() {
    var file =
        read(
            "\"\u2003PV-1\",999100001,S,INV-1,2026-10-05,10.00,1.80\n"
                + "\"\u2003PV-1\",999100001,Sam\"s,INV-2,2026-10-05,10.00,1.80");

    assertThat(file.rows()).isEmpty();
    assertThat(file.problems()).extracting(RowProblem::line).containsExactly(2, 3);
    assertThat(file.problems()).extracting(RowProblem::recordRef).containsOnly("\u2003PV-1");
  }

  @Test
  void aRefWithAControlCharacterIsTrimmedLikeCommonsCsvDoes() {
    var file = read("PV-1\u0001,999100001,S,INV-1,2026-10-05,10.00,1.80");

    assertThat(file.problems()).hasSize(1);
    assertThat(file.problems().get(0).recordRef()).isEqualTo("PV-1");
  }

  @Test
  void aQuoteAfterAnEmSpaceOpensAValueAndIsNotStray() {
    var file = read("\u2003\"PV-1\"" + GOOD.substring(4));

    assertThat(file.problems()).isEmpty();
    assertThat(file.rows().get(0).recordRef()).isEqualTo("PV-1");
  }

  @Test
  void anEmSpaceAfterAClosingQuoteIsNotStray() {
    var file = read("\"PV-1\"\u2003" + GOOD.substring(4));

    assertThat(file.problems()).isEmpty();
    assertThat(file.rows().get(0).recordRef()).isEqualTo("PV-1");
  }

  @Test
  void theRefOfARowCsvDidNotReadIsReadByCsvFromItsFirstCell() {
    var file = read("\u2003\"PV-1\",999100001,Sam\"s,INV-1,2026-10-05,10.00,1.80");

    assertThat(file.problems()).hasSize(1);
    assertThat(file.problems().get(0).recordRef()).isEqualTo("PV-1");
  }

  @Test
  void aQuoteInsideAValueRejectsOnlyThatRow() {
    var file =
        read(
            "PV-1,999100001,Sam\"s Ltd,INV-1,2026-10-05,10.00,1.80\n"
                + GOOD.replace("PV-1", "PV-2"));

    assertThat(file.rows()).extracting(PurchaseRow::recordRef).containsExactly("PV-2");
    assertThat(file.problems()).hasSize(1);
    assertThat(file.problems().get(0).problem())
        .isEqualTo("A quote may only stand around a whole value");
    assertThat(file.problems().get(0).recordRef()).isEqualTo("PV-1");
  }

  @Test
  void aControlCharacterRejectsOnlyThatRow() {
    var file = read(with(2, "Sample\u0000Ltd") + "\n" + GOOD.replace("PV-1", "PV-2"));

    assertThat(file.rows()).extracting(PurchaseRow::recordRef).containsExactly("PV-2");
    assertThat(file.problems().get(0).problem()).contains("control character");
  }

  @Test
  void aTabIsASpace() {
    var file = read("\tPV-1\t,999100001,Sample Ltd,INV-1,2026-10-05,10.00,1.80");

    assertThat(file.problems()).isEmpty();
    assertThat(file.rows().get(0).recordRef()).isEqualTo("PV-1");
  }

  @org.junit.jupiter.params.ParameterizedTest(name = "bad byte after {0} is named on line 3")
  @org.junit.jupiter.params.provider.ValueSource(strings = {"\n", "\r", "\r\n"})
  void namesTheLineOfABadByteAtTheStartOfALine(String lineBreak) {
    byte[] start = (HEADER + GOOD + lineBreak).getBytes(StandardCharsets.UTF_8);
    byte[] all = java.util.Arrays.copyOf(start, start.length + 2);
    all[start.length] = (byte) 0xE9;
    all[start.length + 1] = 'x';

    assertThatThrownBy(() -> reader.read(new ByteArrayInputStream(all)))
        .isInstanceOfSatisfying(FileRefusedException.class, e -> assertThat(e.line()).isEqualTo(3));
  }

  @Test
  void aFileWithOnlyTheHeaderHasNoRows() {
    var file = reader.read(HEADER);

    assertThat(file.rowCount()).isZero();
    assertThat(file.rows()).isEmpty();
    assertThat(file.problems()).isEmpty();
  }
}
