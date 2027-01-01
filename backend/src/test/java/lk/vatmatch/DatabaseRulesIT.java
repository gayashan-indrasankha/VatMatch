package lk.vatmatch;

import static lk.vatmatch.support.MatchedMonth.approveDirectly;
import static lk.vatmatch.support.MatchedMonth.count;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import lk.vatmatch.support.MatchedMonth;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * C14 of docs/quality.md, from the list in docs/design.md "Database": direct SQL tries to break
 * each guarantee, and PostgreSQL has to refuse it. Each statement runs in its own transaction, so a
 * constraint that is checked only at commit is checked as well. The test also asks for the state
 * after the refusal, so a refusal for another reason would not pass unseen.
 *
 * <p>The properties are those of the other integration tests, so that the Spring context and its
 * pool of connections are shared.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "vatmatch.demo=false")
@Tag("C14")
class DatabaseRulesIT extends DatabaseTestBase {

  private static final String UNIQUE = "23505";
  private static final String FOREIGN_KEY = "23503";
  private static final String CHECK = "23514";
  private static final String RAISED_BY_TRIGGER = "P0001";

  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void freshData() {
    MatchedMonth.empty(jdbc);
    MatchedMonth.seed(jdbc, 3);
  }

  // ---- matching ----

  @Test
  @Tag("R13")
  void refusesAnInvoiceThatIsMatchedToTwoRecords() {
    refuses(
        "UPDATE match_result SET invoice_id = 1001, net_left = 101, vat_left = 18.50"
            + " WHERE purchase_id = 1002",
        UNIQUE,
        "one_match_per_invoice");

    assertThat(
            jdbc.queryForObject(
                "SELECT invoice_id FROM match_result WHERE purchase_id = 1002", Long.class))
        .isEqualTo(1002L);
  }

  @Test
  @Tag("R13")
  void refusesAResultThatSaysMatchedWhenNothingIsLeftOnTheInvoice() {
    refuses("UPDATE match_result SET net_left = 0 WHERE purchase_id = 1001", CHECK, "match_result");
    refuses(
        "UPDATE match_result SET vat_left = -1 WHERE purchase_id = 1001", CHECK, "match_result");
    refuses(
        "UPDATE match_result SET net_left = 0.00, vat_left = 0.00 WHERE purchase_id = 1001",
        CHECK,
        "match_result");

    assertThat(
            jdbc.queryForObject(
                "SELECT net_left FROM match_result WHERE purchase_id = 1001",
                java.math.BigDecimal.class))
        .isEqualByComparingTo("101");
  }

  // ---- approving ----

  @Test
  @Tag("R13")
  @Tag("T16")
  void refusesToApproveARecordTwice() {
    approveDirectly(jdbc, 1001);

    refuses(
        "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
            + " SELECT purchase_id, invoice_id, (SELECT max(id) FROM approval), net_left, vat_left"
            + " FROM match_result WHERE purchase_id = 1001",
        UNIQUE,
        "approval_item_pkey");

    assertThat(count(jdbc, "approval_item")).isEqualTo(1);
  }

  @Test
  @Tag("R13")
  void refusesToClaimOneInvoiceForTwoRecords() {
    approveDirectly(jdbc, 1001);

    // Record 1002 with the invoice of record 1001: either the pair is not a matched pair, or the
    // invoice is claimed already. In both cases the database refuses.
    String state =
        stateOf(
            "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
                + " VALUES (1002, 1001, (SELECT max(id) FROM approval), 101, 18.50)");

    assertThat(state).isIn(UNIQUE, FOREIGN_KEY);
    assertThat(count(jdbc, "approval_item")).isEqualTo(1);
  }

  @Test
  @Tag("R13")
  void refusesToApproveARecordThatIsNotMatched() {
    jdbc.update(
        "UPDATE match_result SET result = 'NOT_REPORTED', reason = 'NOTHING_FOUND',"
            + " invoice_id = NULL, net_left = NULL, vat_left = NULL WHERE purchase_id = 1002");
    insertApproval();

    refuses(
        "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
            + " VALUES (1002, 1002, (SELECT max(id) FROM approval), 102, 19.50)",
        FOREIGN_KEY,
        "approval_item");
    refuses(
        "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
            + " VALUES (1002, NULL, (SELECT max(id) FROM approval), 102, 19.50)",
        "23502",
        "invoice_id");

    assertThat(count(jdbc, "approval_item")).isZero();
  }

  @Test
  @Tag("R13")
  void refusesToApproveARecordWithAnInvoiceThatIsNotItsOwn() {
    insertApproval();

    refuses(
        "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
            + " VALUES (1001, 1002, (SELECT max(id) FROM approval), 102, 19.50)",
        FOREIGN_KEY,
        "approval_item");

    assertThat(count(jdbc, "approval_item")).isZero();
  }

  @Test
  @Tag("R13")
  @Tag("T17")
  void refusesToChangeOrRemoveTheResultOfAnApprovedRecord() {
    approveDirectly(jdbc, 1001);

    refuses(
        "UPDATE match_result SET result = 'AMOUNT_DIFFERS', reason = 'AMOUNTS_DIFFER',"
            + " differs = 'NET' WHERE purchase_id = 1001",
        FOREIGN_KEY,
        "approval_item");
    refuses("DELETE FROM match_result WHERE purchase_id = 1001", FOREIGN_KEY, "approval_item");
    refuses("DELETE FROM purchase WHERE id = 1001", FOREIGN_KEY, "approval_item");
    refuses(
        "UPDATE match_result SET invoice_id = NULL WHERE purchase_id = 1001",
        CHECK,
        "match_result");

    assertThat(
            jdbc.queryForObject(
                "SELECT result FROM match_result WHERE purchase_id = 1001", String.class))
        .isEqualTo("MATCHED");
  }

  @Test
  @Tag("R13")
  @Tag("T17")
  void refusesToChangeTheValuesOfAnApprovedPurchase() {
    approveDirectly(jdbc, 1001);

    refuses(
        "UPDATE purchase SET net = net + 1 WHERE id = 1001",
        RAISED_BY_TRIGGER,
        "purchase record JR-1 is approved");
    refuses(
        "UPDATE purchase SET invoice_number = 'X-1' WHERE id = 1001",
        RAISED_BY_TRIGGER,
        "is approved");

    // A record that is not approved can still change.
    assertThat(jdbc.update("UPDATE purchase SET net = net + 1 WHERE id = 1002")).isEqualTo(1);
  }

  @Test
  @Tag("R15")
  void refusesTwoApprovalsWithTheSameRequestKey() {
    insertApproval();

    refuses(
        "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by)"
            + " SELECT nextval('approval_seq'), request_key, 'other', 5, approved_by FROM approval",
        UNIQUE,
        "request_key");

    assertThat(count(jdbc, "approval")).isEqualTo(1);
  }

  // ---- roles ----

  @Test
  @Tag("T12")
  void refusesAnImportThatAnApproverMade() {
    long approver = userId("approver");

    refuses(
        "INSERT INTO file_import (id, kind, claim_month, file_name, run_number, added, changed,"
            + " removed, repeated, rejected, imported_by) VALUES (900,"
            + " 'PURCHASES', DATE '2027-02-01', 'x.csv', 6, 0, 0, 0, 0, 0, "
            + approver
            + ")",
        FOREIGN_KEY,
        "file_import");
    refuses(
        "INSERT INTO file_import (id, kind, claim_month, file_name, run_number, added, changed,"
            + " removed, repeated, rejected, imported_by, importer_role) VALUES"
            + " (900, 'PURCHASES', DATE '2027-02-01', 'x.csv', 6, 0, 0, 0,"
            + " 0, 0, "
            + approver
            + ", 'APPROVER')",
        CHECK,
        "importer_role");

    assertThat(count(jdbc, "file_import")).isEqualTo(2);
  }

  @Test
  @Tag("T12")
  void refusesAnApprovalThatAPreparerMade() {
    long preparer = userId("preparer");

    refuses(
        "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by)"
            + " VALUES (nextval('approval_seq'), gen_random_uuid(), 'h', 5, "
            + preparer
            + ")",
        FOREIGN_KEY,
        "approval");
    refuses(
        "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by,"
            + " approver_role) VALUES (nextval('approval_seq'), gen_random_uuid(), 'h', 5, "
            + preparer
            + ", 'PREPARER')",
        CHECK,
        "approver_role");

    assertThat(count(jdbc, "approval")).isZero();
  }

  @Test
  @Tag("T12")
  void refusesToGiveTheOtherRoleToSomeoneWhoHasAlreadyActed() {
    approveDirectly(jdbc, 1001);

    // The preparer imported (see the seed) and the approver approved.
    refuses(
        "UPDATE app_user SET role = 'APPROVER' WHERE username = 'preparer'",
        FOREIGN_KEY,
        "app_user");
    refuses(
        "UPDATE app_user SET role = 'PREPARER' WHERE username = 'approver'",
        FOREIGN_KEY,
        "app_user");

    assertThat(
            jdbc.queryForList(
                "SELECT username || ':' || role FROM app_user ORDER BY username", String.class))
        .contains("approver:APPROVER", "preparer:PREPARER");
  }

  // ---- accounts ----

  @Test
  @Tag("R27")
  @Tag("R23")
  void refusesTwoAccountsWithOneAddressWhateverItsCase() {
    insertAccount("one", "Made.Up@Vatmatch.Example", "INVITED");
    try {
      refuses(
          "INSERT INTO app_user (username, display_name, role, email, state) VALUES ('two', 'Two',"
              + " 'PREPARER', 'made.up@vatmatch.example', 'INVITED')",
          UNIQUE,
          "app_user_email_lower");
    } finally {
      jdbc.update("DELETE FROM app_user WHERE username IN ('one', 'two')");
    }
  }

  @Test
  @Tag("R23")
  void refusesAnActiveAccountWithoutAPasswordAndAnUnknownStateOrRole() {
    insertAccount("one", "one@vatmatch.example", "INVITED");
    try {
      refuses(
          "UPDATE app_user SET state = 'ACTIVE' WHERE username = 'one'",
          CHECK,
          "app_user_password_check");
      refuses(
          "UPDATE app_user SET state = 'GONE' WHERE username = 'one'",
          CHECK,
          "app_user_state_check");
      refuses(
          "UPDATE app_user SET role = 'OWNER' WHERE username = 'one'",
          CHECK,
          "app_user_role_check");
      assertThat(jdbc.update("UPDATE app_user SET state = 'DISABLED' WHERE username = 'one'"))
          .isEqualTo(1);
    } finally {
      jdbc.update("DELETE FROM app_user WHERE username = 'one'");
    }
  }

  // ---- rows that cannot be changed ----

  /** Every table that docs/design.md names as final, with a column that exists. */
  private static final Map<String, String> FINAL_TABLES =
      Map.of(
          "file_import", "file_name",
          "import_problem", "problem",
          "supplier_invoice", "number",
          "credit_note", "number",
          "record_change", "record_ref",
          "review_note", "record_ref",
          "approval", "request_hash",
          "approval_item", "net",
          "audit_event", "actor");

  @ParameterizedTest
  @ValueSource(
      strings = {
        "file_import",
        "import_problem",
        "supplier_invoice",
        "credit_note",
        "record_change",
        "review_note",
        "approval",
        "approval_item",
        "audit_event"
      })
  @Tag("T17")
  @Tag("R18")
  void refusesToChangeOrDeleteARowOfAFinalTable(String table) {
    rowsInEveryFinalTable();
    String column = FINAL_TABLES.get(table);
    long rows = count(jdbc, table);
    assertThat(rows).as("rows in " + table).isPositive();

    refuses(
        "UPDATE " + table + " SET " + column + " = " + column,
        RAISED_BY_TRIGGER,
        "rows in " + table + " cannot be changed or deleted");
    refuses(
        "DELETE FROM " + table,
        RAISED_BY_TRIGGER,
        "rows in " + table + " cannot be changed or deleted");

    assertThat(count(jdbc, table)).isEqualTo(rows);
  }

  @Test
  @Tag("T17")
  @Tag("R18")
  void listsEveryFinalTableOfTheDesign() {
    // design.md: supplier documents, imports with their problems, notes, approvals and history.
    assertThat(FINAL_TABLES.keySet())
        .containsExactlyInAnyOrder(
            "file_import",
            "import_problem",
            "supplier_invoice",
            "credit_note",
            "record_change",
            "review_note",
            "approval",
            "approval_item",
            "audit_event");
    // And the database has a trigger for each of them, so a new final table cannot go unnoticed.
    assertThat(
            jdbc.queryForList(
                "SELECT DISTINCT event_object_table FROM information_schema.triggers"
                    + " WHERE trigger_schema = 'public' AND trigger_name LIKE '%is_final'"
                    + " AND event_object_table <> 'purchase'",
                String.class))
        .containsExactlyInAnyOrderElementsOf(FINAL_TABLES.keySet());
  }

  // ---- money ----

  @Test
  @Tag("R13")
  void storesEveryAmountAsADecimalNumberWithTwoPlacesAndNeverAsFloatingPoint() {
    List<Map<String, Object>> columns =
        jdbc.queryForList(
            "SELECT table_name, column_name, data_type, numeric_scale FROM"
                + " information_schema.columns WHERE table_schema = 'public' AND table_name IN"
                + " (SELECT table_name FROM information_schema.tables WHERE table_schema ="
                + " 'public' AND table_type = 'BASE TABLE') ORDER BY 1, 2");

    assertThat(columns)
        .as("no column is real, double precision or money")
        .noneMatch(c -> List.of("real", "double precision", "money").contains(c.get("data_type")));
    for (String money :
        List.of(
            "purchase.net",
            "purchase.vat",
            "supplier_invoice.net",
            "supplier_invoice.vat",
            "credit_note.net",
            "credit_note.vat",
            "approval_item.net",
            "approval_item.vat",
            "match_result.net_left",
            "match_result.vat_left")) {
      String[] part = money.split("\\.");
      Map<String, Object> column =
          columns.stream()
              .filter(
                  c -> c.get("table_name").equals(part[0]) && c.get("column_name").equals(part[1]))
              .findFirst()
              .orElseGet(() -> fail("No column " + money));
      assertThat(column.get("data_type")).as(money).isEqualTo("numeric");
      assertThat(column.get("numeric_scale")).as(money).isEqualTo(2);
    }
    // Any other decimal column of the tables must have two places as well.
    assertThat(columns)
        .filteredOn(c -> "numeric".equals(c.get("data_type")))
        .allMatch(c -> Integer.valueOf(2).equals(c.get("numeric_scale")));
  }

  // ---- helpers ----

  /** Runs one statement and expects PostgreSQL to refuse it with this state and text. */
  private void refuses(String sql, String sqlState, String text) {
    String state = stateOf(sql, text);
    if (sqlState != null) {
      assertThat(state).as("SQLSTATE of: " + sql).isEqualTo(sqlState);
    }
  }

  private String stateOf(String sql) {
    return stateOf(sql, null);
  }

  private String stateOf(String sql, String text) {
    try {
      jdbc.update(sql);
    } catch (DataAccessException e) {
      if (e.getRootCause() instanceof SQLException sql1) {
        if (text != null) {
          assertThat(sql1.getMessage()).as("message of: " + sql).contains(text);
        }
        return sql1.getSQLState();
      }
      throw e;
    }
    return fail("PostgreSQL accepted: " + sql);
  }

  private long userId(String name) {
    return jdbc.queryForObject("SELECT id FROM app_user WHERE username = ?", Long.class, name);
  }

  /** An administrator without a password, as an invitation makes one. */
  private void insertAccount(String username, String email, String state) {
    jdbc.update(
        "INSERT INTO app_user (username, display_name, role, email, state)"
            + " VALUES (?, 'Made Up', 'ADMIN', ?, ?)",
        username,
        email,
        state);
  }

  /** An approval with no records yet. */
  private void insertApproval() {
    jdbc.update(
        "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by)"
            + " VALUES (nextval('approval_seq'), gen_random_uuid(), 'h', 5,"
            + " (SELECT id FROM app_user WHERE username = 'approver'))");
  }

  /** The seed has imports. This adds a row to each of the other final tables. */
  private void rowsInEveryFinalTable() {
    if (count(jdbc, "audit_event") > 0) {
      return;
    }
    approveDirectly(jdbc, 1001);
    jdbc.update(
        "INSERT INTO import_problem (id, import_id, place, problem)"
            + " VALUES (nextval('import_problem_seq'), 1, 'line 2', 'made-up problem')");
    jdbc.update(
        "INSERT INTO credit_note (id, supplier_tin, number, invoice_number, issue_date, net, vat,"
            + " import_id) VALUES (nextval('credit_note_seq'), ?, 'CN-1', 'J-1', DATE"
            + " '2027-01-20', 5, 0.90, 1)",
        MatchedMonth.TIN);
    jdbc.update(
        "INSERT INTO record_change (id, record_ref, import_id, kind, before, after)"
            + " VALUES (nextval('record_change_seq'), 'JR-9', 2, 'REMOVED', '{}'::jsonb, NULL)");
    jdbc.update(
        "INSERT INTO review_note (record_ref, decision, on_run, written_by) VALUES ('JR-2',"
            + " 'NO_ACTION', 5, (SELECT id FROM app_user WHERE username = 'preparer'))");
    jdbc.update(
        "INSERT INTO audit_event (actor, action, details) VALUES ('approver', 'APPROVED',"
            + " '{}'::jsonb)");
  }
}
