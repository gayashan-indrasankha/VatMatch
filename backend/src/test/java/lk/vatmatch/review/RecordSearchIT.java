package lk.vatmatch.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

/** R11 and T10: the table is filtered, searched, sorted and paged, and text is never SQL. */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Import(StatementLog.class)
@Tag("R11")
class RecordSearchIT extends ReviewTestBase {

  @Autowired StatementLog log;

  private List<String> refs(JsonNode page) {
    List<String> refs = new ArrayList<>();
    page.get("items").forEach(row -> refs.add(row.get("recordRef").asString()));
    return refs;
  }

  @Test
  @Tag("T10")
  void findsNothingAndBreaksNothingWhenTheSearchIsSql() throws Exception {
    data.october();
    for (String attack :
        List.of(
            "'; DROP TABLE purchase; --",
            "' OR '1'='1",
            "PV-1' OR 1=1 --",
            "\\'; SELECT pg_sleep(5); --",
            "%",
            "_")) {
      JsonNode page = search(attack);
      assertThat(page.get("total").asLong()).as(attack).isZero();
      assertThat(page.get("items")).as(attack).isEmpty();
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM purchase", Long.class)).isEqualTo(9);
  }

  @Test
  @Tag("T10")
  void takesAPercentSignInTheSearchAsACharacterAndNotAWildcard() throws Exception {
    data.october();
    data.purchase(20, "PV-100%", "2026-10", ReviewData.SUPPLIER_A, "X-8", "10.00", "1.80");
    data.notReported(20, 3);

    assertThat(refs(search("100%"))).containsExactly("PV-100%");
    assertThat(refs(search("PV-_"))).isEmpty();
  }

  @Test
  void searchesTheRecordReferenceAndTheInvoiceNumberWithoutCapitals() throws Exception {
    data.october();

    assertThat(refs(records("?search=pv-3"))).containsExactly("PV-3");
    assertThat(refs(records("?search=inv-1&sort=recordRef"))).containsExactly("PV-1", "PV-6");
  }

  @Test
  @Tag("T10")
  void picksTheSortFromAFixedListAndRefusesAnythingElse() throws Exception {
    data.october();
    for (String attack :
        List.of(
            "vat;DROP TABLE purchase",
            "p.vat",
            "vat desc",
            "-vat, (SELECT pg_sleep(5))",
            "recordref")) {
      asPreparer("/api/months/2026-10/records", "sort", attack).andExpect(status().isBadRequest());
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM purchase", Long.class)).isEqualTo(9);
  }

  @Test
  void sortsByEachKeyAndBreaksTiesByRecordReference() throws Exception {
    data.october();

    assertThat(refs(records("?sort=recordRef")))
        .containsExactly("PV-1", "PV-2", "PV-3", "PV-4", "PV-5", "PV-6", "PV-8", "PV-9");
    assertThat(refs(records("?sort=-recordRef")))
        .containsExactly("PV-9", "PV-8", "PV-6", "PV-5", "PV-4", "PV-3", "PV-2", "PV-1");
    // PV-1 and PV-6 have the same VAT, so the reference decides.
    assertThat(refs(records("?sort=-vat")))
        .containsExactly("PV-2", "PV-1", "PV-6", "PV-9", "PV-5", "PV-3", "PV-8", "PV-4");
    assertThat(refs(records("?sort=vat")))
        .containsExactly("PV-4", "PV-8", "PV-3", "PV-5", "PV-9", "PV-1", "PV-6", "PV-2");
    assertThat(refs(records("?sort=invoiceDate"))).hasSize(8);
    assertThat(refs(records("?sort=-invoiceDate"))).hasSize(8);
    assertThat(refs(records(""))).isEqualTo(refs(records("?sort=-vat")));
  }

  @Test
  void filtersByResultSupplierDifferenceAndApproval() throws Exception {
    data.october();

    assertThat(refs(records("?result=UNCLEAR&result=NOT_REPORTED&sort=recordRef")))
        .containsExactly("PV-4", "PV-5");
    assertThat(refs(records("?supplier=" + ReviewData.SUPPLIER_B + "&sort=recordRef")))
        .containsExactly("PV-3", "PV-4", "PV-5");
    assertThat(refs(records("?result=AMOUNT_DIFFERS&difference=VAT"))).containsExactly("PV-3");
    assertThat(refs(records("?result=AMOUNT_DIFFERS&difference=NET"))).isEmpty();
    assertThat(refs(records("?approved=true"))).containsExactly("PV-2", "PV-8");
    assertThat(refs(records("?result=MATCHED&approved=false"))).containsExactly("PV-1", "PV-9");
  }

  @Test
  void refusesValuesThatAreNotInTheContract() throws Exception {
    data.october();
    for (String query :
        List.of(
            "?result=SQL",
            "?difference=VAT",
            "?result=MATCHED&difference=VAT",
            "?result=AMOUNT_DIFFERS&difference=x",
            "?supplier=12345678",
            "?page=-1",
            "?size=0",
            "?size=201",
            "?approved=maybe",
            "?sort=",
            "?page=",
            "?size=",
            "?page=x",
            "?size=99999999999",
            "?search=" + "a".repeat(41))) {
      asPreparer("/api/months/2026-10/records" + query).andExpect(status().isBadRequest());
    }
    asPreparer("/api/months/2026-1/records").andExpect(status().isBadRequest());
    asPreparer("/api/months/2026-10/records", "supplier", "9991' OR '1'='1")
        .andExpect(status().isBadRequest());
  }

  @Test
  @Tag("T10")
  void refusesASearchWithANulCharacterInsteadOfFailing() throws Exception {
    data.october();

    asPreparer("/api/months/2026-10/records", "search", "PV\u0000")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    asApprover("/api/months/2026-10/record-ids", "search", "PV\u0000")
        .andExpect(status().isBadRequest());
  }

  @Test
  void pagesTheRecordsAndSaysHowManyThereAre() throws Exception {
    data.october();

    JsonNode first = records("?sort=recordRef&size=4");
    JsonNode second = records("?sort=recordRef&size=4&page=1");

    assertThat(first.get("total").asLong()).isEqualTo(8);
    assertThat(refs(first)).containsExactly("PV-1", "PV-2", "PV-3", "PV-4");
    assertThat(refs(second)).containsExactly("PV-5", "PV-6", "PV-8", "PV-9");
    assertThat(second.get("page").asInt()).isEqualTo(1);
  }

  @Test
  void writesTheReasonInWordsAndGivesTheVatToClaimOfMatchedRecordsOnly() throws Exception {
    data.october();
    JsonNode page = records("?sort=recordRef");

    JsonNode pv1 = page.get("items").get(0);
    assertThat(pv1.get("message").asString()).isEqualTo("The number and amounts are the same.");
    // The supplier's VAT after credit notes, and not the Rs 180.00 that the company typed.
    assertThat(pv1.get("vat").asString()).isEqualTo("180.00");
    assertThat(pv1.get("vatToClaim").asString()).isEqualTo("179.50");
    assertThat(pv1.get("matchedNumber").asString()).isEqualTo("INV-1");

    JsonNode pv3 = page.get("items").get(2);
    assertThat(pv3.get("message").asString())
        .isEqualTo(
            "The number fits, but the supplier says Rs 90.00 VAT and you say Rs 100.00 VAT.");
    assertThat(pv3.get("difference").asString()).isEqualTo("VAT");
    assertThat(pv3.get("vatToClaim").isNull()).isTrue();

    JsonNode pv4 = page.get("items").get(3);
    assertThat(pv4.get("matchedNumber").isNull()).isTrue();
    assertThat(pv4.get("latestDecision").isNull()).isTrue();

    assertThat(page.get("items").get(5).get("message").asString())
        .isEqualTo("PV-1 already uses this invoice.");
    assertThat(page.get("vat").asString()).isEqualTo("1270.20");
    // 179.50 + 360.00 (saved) + 72.00 (saved) + 180.20
    assertThat(page.get("vatToClaim").asString()).isEqualTo("791.70");
  }

  @Test
  void showsTheLatestDecisionOfTheNotes() throws Exception {
    data.october();
    for (String decision : List.of("ASKED_SUPPLIER", "NO_ACTION")) {
      jdbc.update(
          "INSERT INTO review_note (record_ref, decision, on_run, written_by) VALUES ('PV-4', ?, 3,"
              + " (SELECT id FROM app_user WHERE username = 'preparer'))",
          decision);
    }

    assertThat(records("?search=PV-4").get("items").get(0).get("latestDecision").asString())
        .isEqualTo("NO_ACTION");
  }

  @Test
  void readsTheRunNumberBeforeTheRows() throws Exception {
    data.october();
    log.clear();

    JsonNode page = records("");

    assertThat(page.get("run").asInt()).isEqualTo(3);
    assertThat(log.statements().get(0)).contains("current_run");
  }

  @Test
  void needsNoMoreStatementsForAPageOf50ThanForAPageOf1() throws Exception {
    data.october();
    data.suppliers2027(60);

    log.clear();
    JsonNode one = read(asPreparer("/api/months/2027-01/records?size=1"));
    int forOne = log.statements().size();
    log.clear();
    JsonNode fifty = read(asPreparer("/api/months/2027-01/records?size=50"));
    int forFifty = log.statements().size();

    assertThat(one.get("items")).hasSize(1);
    assertThat(fifty.get("items")).hasSize(50);
    assertThat(forFifty).isEqualTo(forOne);
  }

  @Test
  void givesTheApproverTheIdsAnApprovalWouldAcceptAndTheirVatToClaim() throws Exception {
    data.october();
    data.suppliers2027(30);

    JsonNode ids = read(asApprover("/api/months/2027-01/record-ids"));

    List<Long> expected =
        jdbc.queryForList(
            "SELECT m.purchase_id FROM match_result m JOIN purchase p ON p.id = m.purchase_id"
                + " WHERE p.claim_month = DATE '2027-01-01' AND m.result = 'MATCHED'"
                + " AND m.changed_in_run <= 3 AND NOT EXISTS (SELECT 1 FROM approval_item a"
                + " WHERE a.purchase_id = m.purchase_id) ORDER BY m.vat_left DESC, m.purchase_id",
            Long.class);
    List<Long> actual = new ArrayList<>();
    ids.get("recordIds").forEach(id -> actual.add(id.asLong()));
    assertThat(actual).containsExactlyElementsOf(expected).isNotEmpty();
    assertThat(ids.get("total").asLong()).isEqualTo(expected.size());
    assertThat(ids.get("run").asInt()).isEqualTo(3);
    BigDecimal saved =
        jdbc.queryForObject(
            "SELECT sum(vat_left) FROM match_result WHERE purchase_id = ANY (?)",
            BigDecimal.class,
            (Object) expected.toArray(new Long[0]));
    assertThat(ids.get("vatToClaim").asString()).isEqualTo(saved.toPlainString());
  }

  @Test
  void leavesOutApprovedMismatchedAndOtherMonthRecordsFromSelectAll() throws Exception {
    data.october();

    JsonNode ids = read(asApprover("/api/months/2026-10/record-ids"));

    // PV-9 has the larger VAT to claim (180.20), PV-1 the larger VAT of the company's (180.00).
    assertThat(ids.get("recordIds")).hasSize(2);
    assertThat(ids.get("recordIds").get(0).asLong()).isEqualTo(9);
    assertThat(ids.get("recordIds").get(1).asLong()).isEqualTo(1);
    assertThat(ids.get("vatToClaim").asString()).isEqualTo("359.70");
    JsonNode none =
        read(asApprover("/api/months/2026-10/record-ids?supplier=" + ReviewData.SUPPLIER_B));
    assertThat(none.get("total").asLong()).isZero();
    assertThat(none.get("vatToClaim").asString()).isEqualTo("0.00");
  }

  @Test
  void stopsAt5000IdsAndStillSaysHowManyThereAre() throws Exception {
    data.october();
    data.suppliers2027(7600);

    JsonNode ids = read(asApprover("/api/months/2027-01/record-ids"));

    assertThat(ids.get("recordIds")).hasSize(5000);
    assertThat(ids.get("total").asLong()).isGreaterThan(5000);
  }

  @Test
  void keepsSelectAllForTheApproverOnly() throws Exception {
    data.october();

    asPreparer("/api/months/2026-10/record-ids").andExpect(status().isForbidden());
  }

  @Test
  void readsTheRunNumberBeforeTheIdsToo() throws Exception {
    data.october();
    log.clear();

    asApprover("/api/months/2026-10/record-ids").andExpect(status().isOk());

    assertThat(log.statements().get(0)).contains("current_run");
  }
}
