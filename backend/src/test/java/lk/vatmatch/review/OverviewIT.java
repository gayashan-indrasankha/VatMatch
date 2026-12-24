package lk.vatmatch.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

/** R10: the Month screen's numbers are the same as the lists behind them. */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Import(StatementLog.class)
@Tag("R10")
class OverviewIT extends ReviewTestBase {

  @org.springframework.beans.factory.annotation.Autowired StatementLog log;

  private JsonNode overview() throws Exception {
    return read(asPreparer("/api/months/2026-10/overview").andExpect(status().isOk()));
  }

  @Test
  void countsEachResultAsTheListBehindItDoes() throws Exception {
    data.october();
    JsonNode overview = overview();

    assertThat(overview.get("results")).hasSize(5);
    for (JsonNode line : overview.get("results")) {
      String result = line.get("result").asString();
      JsonNode list = records("?result=" + result + "&approved=false&size=200");
      assertThat(line.get("records").asLong()).as(result).isEqualTo(list.get("total").asLong());
      assertThat(line.get("vat").asString()).as(result).isEqualTo(list.get("vat").asString());
    }
  }

  @Test
  void showsWhatWaitsForApprovalAsTheSelectAllListDoes() throws Exception {
    data.october();
    JsonNode waiting = overview().get("waitingForApproval");
    JsonNode ids = read(asApprover("/api/months/2026-10/record-ids"));

    assertThat(waiting.get("records").asLong()).isEqualTo(ids.get("total").asLong()).isEqualTo(2);
    assertThat(waiting.get("vat").asString()).isEqualTo(ids.get("vatToClaim").asString());
    // Rs 179.50 and Rs 180.20 are the supplier's VAT. The company typed Rs 180.00 and Rs 179.80.
    assertThat(waiting.get("vat").asString()).isEqualTo("359.70");
  }

  @Test
  void showsWhatIsApprovedWithTheAmountsThatWereSaved() throws Exception {
    data.october();
    JsonNode approved = overview().get("approved");
    JsonNode list = records("?approved=true");

    assertThat(approved.get("records").asLong()).isEqualTo(list.get("total").asLong()).isEqualTo(2);
    // PV-8 has Rs 72.40 as the company's VAT and Rs 72.00 saved.
    assertThat(approved.get("vat").asString()).isEqualTo("432.00");
    assertThat(list.get("vatToClaim").asString()).isEqualTo("432.00");
  }

  @Test
  void addsUpTheMismatchesFromTheFourResultsThatAreNotMatched() throws Exception {
    data.october();
    JsonNode overview = overview();
    List<String> mismatches =
        List.of("AMOUNT_DIFFERS", "POSSIBLE_DUPLICATE", "NOT_REPORTED", "UNCLEAR");
    long count = 0;
    BigDecimal vat = BigDecimal.ZERO;
    for (JsonNode line : overview.get("results")) {
      if (mismatches.contains(line.get("result").asString())) {
        count += line.get("records").asLong();
        vat = vat.add(new BigDecimal(line.get("vat").asString()));
      }
    }

    assertThat(overview.get("mismatches").get("records").asLong()).isEqualTo(count).isEqualTo(4);
    assertThat(overview.get("mismatches").get("vat").asString()).isEqualTo(vat.toPlainString());
  }

  @Test
  void countsTheKindsOfAmountDifferenceAsTheFilterDoes() throws Exception {
    data.october();
    JsonNode kinds = overview().get("amountDiffers");

    for (String kind : List.of("NET", "VAT", "BOTH")) {
      JsonNode list = records("?result=AMOUNT_DIFFERS&difference=" + kind + "&approved=false");
      assertThat(kinds.get(kind.toLowerCase()).asLong())
          .as(kind)
          .isEqualTo(list.get("total").asLong());
    }
    assertThat(kinds.get("vat").asLong()).isEqualTo(1);
  }

  @Test
  void pointsOutOnlyTheApprovedRecordWhoseInvoiceChangedLater() throws Exception {
    data.october();

    // PV-2 has a credit note after its approval. PV-8 is approved too, and nothing changed.
    assertThat(overview().get("changedLater").asLong()).isEqualTo(1);
  }

  @Test
  void countsInvoicesAndCreditNotesThatBelongToNoMonth() throws Exception {
    data.october();
    JsonNode overview = overview();

    assertThat(overview.get("unrecordedInvoices").get("invoices").asLong()).isEqualTo(2);
    assertThat(overview.get("unrecordedInvoices").get("vat").asString()).isEqualTo("158.40");
    assertThat(overview.get("waitingCreditNotes").asLong()).isEqualTo(1);
  }

  @Test
  void showsTheLatestPurchaseUploadOfTheMonthAndTheLatestSupplierUpload() throws Exception {
    data.october();
    JsonNode uploads = overview().get("latestUploads");

    assertThat(uploads).hasSize(2);
    assertThat(uploads.get(0).get("kind").asString()).isEqualTo("PURCHASES");
    assertThat(uploads.get(0).get("month").asString()).isEqualTo("2026-10");
    assertThat(uploads.get(0).get("importedBy").asString()).isEqualTo("preparer");
    assertThat(uploads.get(1).get("kind").asString()).isEqualTo("SUPPLIER_DOCUMENTS");
  }

  @Test
  void answersAMonthWithoutRecordsWithZerosAndAllFiveResults() throws Exception {
    data.suppliers();
    JsonNode overview = overview();

    assertThat(overview.get("results")).hasSize(5);
    assertThat(overview.get("waitingForApproval").get("vat").asString()).isEqualTo("0.00");
    assertThat(overview.get("latestUploads")).isEmpty();
  }

  @Test
  @Tag("T10")
  void refusesAMonthThatIsNotAMonth() throws Exception {
    asPreparer("/api/months/2026-13/overview").andExpect(status().isBadRequest());
    asPreparer("/api/months/abc/overview").andExpect(status().isBadRequest());
  }

  @Test
  void listsTheMonthsNewestFirstAndTheSuppliersByName() throws Exception {
    data.october();

    JsonNode months = read(asPreparer("/api/months"));
    assertThat(months.get(0).get("month").asString()).isEqualTo("2026-11");
    assertThat(months.get(1).get("month").asString()).isEqualTo("2026-10");
    assertThat(months.get(1).get("records").asLong()).isEqualTo(8);

    JsonNode suppliers = read(asPreparer("/api/months/2026-10/suppliers"));
    assertThat(suppliers.get(0).get("supplierName").asString()).isEqualTo("Alpha Traders");
    assertThat(suppliers.get(0).get("records").asLong()).isEqualTo(5);
    assertThat(suppliers.get(1).get("supplierName").asString()).isEqualTo("beta Supplies");
  }

  @Test
  void readsTheRunNumberBeforeAnyRow() throws Exception {
    data.october();
    log.clear();

    JsonNode overview = overview();

    assertThat(overview.get("run").asInt()).isEqualTo(3);
    assertThat(log.statements().get(0)).contains("current_run");
    assertThat(new ArrayList<>(log.statements()).subList(1, log.statements().size()))
        .noneMatch(s -> s.contains("current_run"));
  }
}
