package lk.vatmatch.review;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T9: a spreadsheet must not run anything that a supplier wrote into a name or a number. */
@Tag("T9")
class SupplierListCsvTest {

  @ParameterizedTest
  @ValueSource(strings = {"=1+1", "+1", "-1", "@SUM(A1)", "\t=1", "\r=1", "\n=1"})
  void putsAQuoteInFrontOfACellThatStartsWithADangerousCharacter(String value) {
    assertThat(SupplierCsv.cell(value)).isEqualTo("\"'" + value + "\"");
  }

  @Test
  void leavesACellAloneWhenTheDangerIsNotAtTheStart() {
    assertThat(SupplierCsv.cell("Alpha = Traders")).isEqualTo("\"Alpha = Traders\"");
    assertThat(SupplierCsv.cell("A-1+2@3")).isEqualTo("\"A-1+2@3\"");
    assertThat(SupplierCsv.cell("1800.00")).isEqualTo("\"1800.00\"");
  }

  @Test
  void quotesEveryCellAndDoublesAQuoteInside() {
    assertThat(SupplierCsv.cell("")).isEqualTo("\"\"");
    assertThat(SupplierCsv.cell(null)).isEqualTo("\"\"");
    assertThat(SupplierCsv.cell("say \"hi\", then go\nnow"))
        .isEqualTo("\"say \"\"hi\"\", then go\nnow\"");
    // The quote that is doubled is not taken for the start of a formula.
    assertThat(SupplierCsv.cell("\"=1\"")).isEqualTo("\"\"\"=1\"\"\"");
  }

  @Test
  void keepsASemicolonInsideTheQuotesWithoutChangingIt() {
    assertThat(SupplierCsv.cell("Alpha; Beta")).isEqualTo("\"Alpha; Beta\"");

    var list =
        List.of(
            new SupplierListController.SupplierToAsk(
                "999100002", "Alpha; Beta Traders", List.of(entry("PV-1", "INV;1", "100.00"))));
    String line = new String(SupplierCsv.write(list), StandardCharsets.UTF_8).split("\r\n")[1];

    assertThat(line).contains("\"Alpha; Beta Traders\"").contains("\"INV;1\"");
  }

  private static SupplierListController.Entry entry(String ref, String number, String net) {
    return new SupplierListController.Entry(
        ref,
        number,
        LocalDate.of(2026, 10, 4),
        net,
        "18.00",
        SupplierListController.Kind.AMOUNT_DIFFERS,
        "=cmd|' /C calc'!A0",
        "@" + number,
        "-" + net,
        "+1.00");
  }

  @Test
  void makesFormulasHarmlessInNamesAndInNumbersOfTheWholeFile() {
    var list =
        List.of(
            new SupplierListController.SupplierToAsk(
                "999100002",
                "=HYPERLINK(\"http://example.invalid\")",
                List.of(entry("-PV-1", "+INV-1", "-100.00"))));

    String file = new String(SupplierCsv.write(list), StandardCharsets.UTF_8);
    String[] lines = file.split("\r\n");

    assertThat(lines).hasSize(2);
    assertThat(lines[0]).startsWith("\"Supplier TIN\",\"Supplier\"");
    assertThat(lines[1])
        .isEqualTo(
            "\"999100002\",\"'=HYPERLINK(\"\"http://example.invalid\"\")\",\"'-PV-1\","
                + "\"'+INV-1\",\"2026-10-04\",\"'-100.00\",\"18.00\",\"AMOUNT_DIFFERS\","
                + "\"'@+INV-1\",\"'--100.00\",\"'+1.00\",\"'=cmd|' /C calc'!A0\"");
    // No cell of the file may start with a dangerous character, apart from the quote itself.
    for (String cell : lines[1].substring(1, lines[1].length() - 1).split("\",\"")) {
      assertThat(cell).doesNotStartWith("=").doesNotStartWith("+").doesNotStartWith("@");
    }
  }

  @Test
  void writesOnlyTheHeaderForAnEmptyList() {
    assertThat(new String(SupplierCsv.write(List.of()), StandardCharsets.UTF_8).split("\r\n"))
        .hasSize(1);
  }
}
