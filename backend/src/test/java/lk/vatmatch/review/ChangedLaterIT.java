package lk.vatmatch.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

/**
 * R16: approved records whose invoice changed afterwards. "Changed" is VM-14's rule: the approved
 * net or VAT differs from what invoice_balance says is left.
 */
@SpringBootTest(properties = "vatmatch.demo=false")
@AutoConfigureMockMvc
@Import(StatementLog.class)
@Tag("R16")
class ChangedLaterIT extends ReviewTestBase {

  @Autowired StatementLog log;

  private static final String PATH = "/api/approvals/changed-later";

  private List<String> refs(JsonNode page) {
    List<String> refs = new ArrayList<>();
    page.get("items").forEach(item -> refs.add(item.get("recordRef").asString()));
    return refs;
  }

  /** An approved record of the given month whose invoice has had no credit note. */
  private void approvedAndUnchanged(
      long id, String month, String ref, long invoiceId, long approvalId) {
    data.invoice(invoiceId, ReviewData.SUPPLIER_A, "X-" + id, "100.00", "18.00", 2);
    data.purchase(id, ref, month, ReviewData.SUPPLIER_A, "X-" + id, "100.00", "18.00");
    data.result(id, "MATCHED", "SAME_NUMBER", null, invoiceId, "100.00", "18.00", 1);
    data.approve(approvalId, id, invoiceId, "100.00", "18.00");
  }

  @Test
  void listsTheApprovedRecordWhoseInvoiceGotACreditNoteAndNotTheOneThatDidNot() throws Exception {
    data.october();

    JsonNode page = read(asApprover(PATH));

    assertThat(page.get("total").asInt()).isEqualTo(1);
    JsonNode item = page.get("items").get(0);
    assertThat(item.get("recordId").asInt()).isEqualTo(2);
    assertThat(item.get("recordRef").asString()).isEqualTo("PV-2");
    assertThat(item.get("month").asString()).isEqualTo("2026-10");
    assertThat(item.get("supplierName").asString()).isEqualTo("Alpha Traders");
    assertThat(item.get("invoiceNumber").asString()).isEqualTo("INV-2");
    assertThat(item.get("approvedNet").asString()).isEqualTo("2000.00");
    assertThat(item.get("approvedVat").asString()).isEqualTo("360.00");
    assertThat(item.get("netLeft").asString()).isEqualTo("1800.00");
    assertThat(item.get("vatLeft").asString()).isEqualTo("324.00");
    assertThat(item.get("approvedAt").asString()).isNotEmpty();
  }

  @Test
  void leavesTheApprovalAndTheResultAsTheyWereWhenACreditNoteArrivesLater() throws Exception {
    data.october();
    approvedAndUnchanged(40, "2026-10", "PV-40", 40, 40);
    List<Map<String, Object>> approvals =
        jdbc.queryForList("SELECT * FROM approval_item ORDER BY 1");
    List<Map<String, Object>> results = jdbc.queryForList("SELECT * FROM match_result ORDER BY 1");
    assertThat(refs(read(asApprover(PATH)))).containsExactly("PV-2");

    data.creditNote(41, ReviewData.SUPPLIER_A, "CN-41", "X-40", "10.00", "1.80");

    assertThat(refs(read(asApprover(PATH)))).containsExactlyInAnyOrder("PV-2", "PV-40");
    assertThat(jdbc.queryForList("SELECT * FROM approval_item ORDER BY 1"))
        .containsAll(approvals)
        .hasSameSizeAs(approvals);
    assertThat(jdbc.queryForList("SELECT * FROM match_result ORDER BY 1")).isEqualTo(results);
  }

  @Test
  void usesTheSameRuleAsTheOverviewAndTheRecordScreen() throws Exception {
    data.october();
    // Only the net differs, and only the VAT differs, and a credit note took everything.
    data.invoice(50, ReviewData.SUPPLIER_A, "N-50", "100.00", "18.00", 2);
    data.purchase(50, "PV-50", "2026-10", ReviewData.SUPPLIER_A, "N-50", "100.00", "18.00");
    data.result(50, "MATCHED", "SAME_NUMBER", null, 50, "100.00", "18.00", 1);
    data.approve(50, 50, 50, "101.00", "18.00");
    data.invoice(51, ReviewData.SUPPLIER_A, "V-51", "100.00", "18.00", 2);
    data.purchase(51, "PV-51", "2026-10", ReviewData.SUPPLIER_A, "V-51", "100.00", "18.00");
    data.result(51, "MATCHED", "SAME_NUMBER", null, 51, "100.00", "18.00", 1);
    data.approve(51, 51, 51, "100.00", "17.99");
    data.invoice(52, ReviewData.SUPPLIER_A, "Z-52", "100.00", "18.00", 2);
    data.purchase(52, "PV-52", "2026-10", ReviewData.SUPPLIER_A, "Z-52", "100.00", "18.00");
    data.result(52, "MATCHED", "SAME_NUMBER", null, 52, "100.00", "18.00", 1);
    data.approve(52, 52, 52, "100.00", "18.00");
    data.creditNote(52, ReviewData.SUPPLIER_A, "CN-52", "Z-52", "100.00", "18.00");

    JsonNode page = read(asApprover(PATH));

    assertThat(refs(page)).containsExactlyInAnyOrder("PV-2", "PV-50", "PV-51", "PV-52");
    assertThat(read(asApprover("/api/months/2026-10/overview")).get("changedLater").asInt())
        .isEqualTo(4);
    for (String id : List.of("2", "50", "51", "52")) {
      assertThat(
              read(asApprover("/api/records/" + id))
                  .get("approval")
                  .get("changedLater")
                  .asBoolean())
          .isTrue();
    }
    assertThat(read(asApprover("/api/records/8")).get("approval").get("changedLater").asBoolean())
        .isFalse();
    for (JsonNode item : page.get("items")) {
      if (item.get("recordRef").asString().equals("PV-52")) {
        assertThat(item.get("netLeft").asString()).isEqualTo("0.00");
        assertThat(item.get("vatLeft").asString()).isEqualTo("0.00");
      }
    }
  }

  @Test
  void showsTheSavedAmountsAndTheInvoiceNowAndNeverWhatTheCompanyTyped() throws Exception {
    data.october();
    // The company typed 2001.00 and 361.00, the approval saved 2000.00 and 360.00, and a credit
    // note left 1800.00 and 324.00 on the invoice.
    data.invoice(95, ReviewData.SUPPLIER_A, "S-95", "2000.00", "360.00", 2);
    data.purchase(95, "PV-95", "2026-10", ReviewData.SUPPLIER_A, "S-95", "2001.00", "361.00");
    data.result(95, "MATCHED", "SAME_NUMBER", null, 95, "2000.00", "360.00", 1);
    data.approve(95, 95, 95, "2000.00", "360.00");
    data.creditNote(95, ReviewData.SUPPLIER_A, "CN-95", "S-95", "200.00", "36.00");

    JsonNode item = null;
    for (JsonNode candidate : read(asApprover(PATH)).get("items")) {
      if (candidate.get("recordRef").asString().equals("PV-95")) {
        item = candidate;
      }
    }

    assertThat(item).isNotNull();
    assertThat(item.get("approvedVat").asString()).isEqualTo("360.00");
    assertThat(item.get("approvedNet").asString()).isEqualTo("2000.00");
    assertThat(item.get("vatLeft").asString()).isEqualTo("324.00");
    assertThat(item.get("netLeft").asString()).isEqualTo("1800.00");
  }

  @Test
  void canBeLimitedToOneMonthAndListsAllMonthsWithoutOne() throws Exception {
    data.october();
    approvedAndUnchanged(60, "2026-11", "PV-60", 60, 60);
    data.creditNote(60, ReviewData.SUPPLIER_A, "CN-60", "X-60", "10.00", "1.80");
    approvedAndUnchanged(61, "2026-12", "PV-61", 61, 61);

    assertThat(refs(read(asApprover(PATH)))).containsExactlyInAnyOrder("PV-2", "PV-60");
    assertThat(refs(read(asApprover(PATH, "month", "2026-10")))).containsExactly("PV-2");
    JsonNode november = read(asApprover(PATH, "month", "2026-11"));
    assertThat(refs(november)).containsExactly("PV-60");
    assertThat(november.get("items").get(0).get("month").asString()).isEqualTo("2026-11");
    assertThat(read(asApprover(PATH, "month", "2026-12")).get("total").asInt()).isZero();
    assertThat(read(asApprover(PATH, "month", "2026-09")).get("items")).isEmpty();
  }

  @Test
  void listsTheNewestApprovalFirstAndPagesWithoutLosingOrRepeatingOne() throws Exception {
    data.october();
    for (int at = 1; at <= 4; at++) {
      long id = 70 + at;
      approvedAndUnchanged(id, "2026-10", "PV-" + id, id, id);
      data.creditNote(id, ReviewData.SUPPLIER_A, "CN-" + id, "X-" + id, "1.00", "0.18");
    }
    // Approvals 71 to 74 were made at the same moment, so the order falls back to the record id.
    List<String> seen = new ArrayList<>();
    for (int page = 0; page < 3; page++) {
      JsonNode answer = read(asApprover(PATH + "?size=2&page=" + page));
      assertThat(answer.get("total").asInt()).isEqualTo(5);
      assertThat(answer.get("page").asInt()).isEqualTo(page);
      assertThat(answer.get("size").asInt()).isEqualTo(2);
      seen.addAll(refs(answer));
    }

    assertThat(seen).hasSize(5).doesNotHaveDuplicates();
    assertThat(seen).containsExactlyInAnyOrder("PV-2", "PV-71", "PV-72", "PV-73", "PV-74");
  }

  @Test
  void ordersByTheTimeOfTheApprovalNewestFirst() throws Exception {
    data.october();
    // The approval of PV-2 is from now. PV-80 is newer and PV-81 is older, and PV-81 has the
    // highest
    // id, so neither the id nor its reverse can give the order.
    data.invoice(80, ReviewData.SUPPLIER_A, "X-80", "100.00", "18.00", 2);
    data.purchase(80, "PV-80", "2026-10", ReviewData.SUPPLIER_A, "X-80", "100.00", "18.00");
    data.result(80, "MATCHED", "SAME_NUMBER", null, 80, "100.00", "18.00", 1);
    data.approve(80, 80, 80, "100.00", "18.00", "2099-01-01T00:00:00Z");
    data.creditNote(80, ReviewData.SUPPLIER_A, "CN-80", "X-80", "1.00", "0.18");
    data.invoice(81, ReviewData.SUPPLIER_A, "X-81", "100.00", "18.00", 2);
    data.purchase(81, "PV-81", "2026-10", ReviewData.SUPPLIER_A, "X-81", "100.00", "18.00");
    data.result(81, "MATCHED", "SAME_NUMBER", null, 81, "100.00", "18.00", 1);
    data.approve(81, 81, 81, "100.00", "18.00", "2000-01-01T00:00:00Z");
    data.creditNote(81, ReviewData.SUPPLIER_A, "CN-81", "X-81", "1.00", "0.18");

    assertThat(refs(read(asApprover(PATH)))).containsExactly("PV-80", "PV-2", "PV-81");
  }

  @Test
  void refusesValuesThatTheContractDoesNotAllow() throws Exception {
    data.october();

    for (String query :
        List.of(
            "?month=",
            "?month=2026-13",
            "?month=2026-1",
            "?month=abc",
            "?month=2026-10%00",
            "?page=",
            "?page=x",
            "?page=-1",
            "?size=",
            "?size=0",
            "?size=201")) {
      asApprover(PATH + query)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }
  }

  @Test
  void bothRolesMayReadItAndOnlyASignedInPerson() throws Exception {
    data.october();

    asApprover(PATH).andExpect(status().isOk());
    asPreparer(PATH).andExpect(status().isOk());
    mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
  }

  @Test
  void showsOneMomentWhenACreditNoteArrivesWhileThePageIsRead() throws Exception {
    data.october();
    approvedAndUnchanged(90, "2026-10", "PV-90", 90, 90);
    log.clear();
    log.beforeNext(
        sql -> sql.startsWith("SELECT p.id, p.record_ref"),
        () ->
            otherConnection(
                "INSERT INTO credit_note (id, supplier_tin, number, invoice_number, issue_date,"
                    + " net, vat, import_id) VALUES (99, '999100001', 'CN-99', 'X-90',"
                    + " DATE '2026-10-22', 10, 1.80, 1)"));

    JsonNode page = read(asApprover(PATH));

    assertThat(page.get("total").asInt()).isEqualTo(1);
    assertThat(page.get("items")).hasSize(1);
  }
}
