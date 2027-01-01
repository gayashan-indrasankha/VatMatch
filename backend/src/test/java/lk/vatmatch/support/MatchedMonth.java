package lk.vatmatch.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Made-up data written straight to the tables: January 2027 with matched records 1001 and up, each
 * with its own supplier invoice. Nothing rolls back, so a constraint is checked at a real commit.
 */
public final class MatchedMonth {

  public static final String TIN = "999100001";
  public static final String SECOND_APPROVER = "approver2";

  private MatchedMonth() {}

  /** Empties every table that a test writes to, and sets the run counter to 5. */
  public static void empty(JdbcTemplate jdbc) {
    repairLeftovers(jdbc);
    jdbc.execute(
        "TRUNCATE audit_event, approval_item, approval, review_note, record_change,"
            + " unrecorded_invoice, match_candidate, match_result, purchase, credit_note,"
            + " supplier_invoice, import_problem, file_import, supplier CASCADE");
    jdbc.update("UPDATE company SET current_run = 5");
    useTheFirstApproverAgain(jdbc);
    // The sign-ins of the second approver point at the account that is removed here.
    jdbc.update("DELETE FROM access_event");
    jdbc.update("DELETE FROM app_user WHERE username = ?", SECOND_APPROVER);
  }

  /**
   * From now on, the name "approver" belongs to another user with the role of an approver, who has
   * the same password. The application lets only two names sign in, so this is how a second
   * approver signs in. A session of the first one no longer counts after it, because a session
   * keeps the account and its name has changed.
   */
  public static void giveTheNameApproverToAnotherUser(JdbcTemplate jdbc) {
    jdbc.update(
        "INSERT INTO app_user (username, password_hash, display_name, role)"
            + " SELECT ?, password_hash, 'Second Approver', 'APPROVER' FROM app_user"
            + " WHERE username = 'approver'",
        SECOND_APPROVER);
    swapNames(jdbc);
  }

  private static void useTheFirstApproverAgain(JdbcTemplate jdbc) {
    // The second approver was created later, so it has the higher id.
    Boolean swapped =
        jdbc.queryForObject(
            "SELECT (SELECT id FROM app_user WHERE username = 'approver')"
                + " > (SELECT id FROM app_user WHERE username = ?)",
            Boolean.class,
            SECOND_APPROVER);
    if (Boolean.TRUE.equals(swapped)) {
      swapNames(jdbc);
    }
  }

  private static void swapNames(JdbcTemplate jdbc) {
    // One statement, so one transaction: a failure cannot leave a half-done swap.
    jdbc.execute(
        "DO $$ BEGIN"
            + " UPDATE app_user SET username = 'swap_tmp' WHERE username = 'approver';"
            + " UPDATE app_user SET username = 'approver' WHERE username = '"
            + SECOND_APPROVER
            + "';"
            + " UPDATE app_user SET username = '"
            + SECOND_APPROVER
            + "' WHERE username = 'swap_tmp';"
            + " END $$");
  }

  /** Repairs what a test that stopped halfway could leave behind. */
  private static void repairLeftovers(JdbcTemplate jdbc) {
    jdbc.execute("DROP TRIGGER IF EXISTS test_refuse_item ON approval_item");
    jdbc.execute("DROP FUNCTION IF EXISTS test_refuse_item()");
    jdbc.update(
        "UPDATE app_user SET username = 'approver' WHERE username = 'swap_tmp'"
            + " AND NOT EXISTS (SELECT 1 FROM app_user WHERE username = 'approver')");
    jdbc.update(
        "UPDATE app_user SET username = 'approver' WHERE username = ?"
            + " AND NOT EXISTS (SELECT 1 FROM app_user WHERE username = 'approver')",
        SECOND_APPROVER);
  }

  /**
   * The invoice of record g says net 100 + g and VAT 17.50 + g. The company typed other amounts,
   * and every typed amount is higher, by 0.40 to 1.00 for the VAT, so the typed total never equals
   * the supplier's and the difference cannot cancel out. So the saved total can only be right if it
   * comes from the supplier's side.
   */
  public static void seed(JdbcTemplate jdbc, int records) {
    jdbc.update("INSERT INTO supplier (tin, name) VALUES (?, 'Alpha Traders')", TIN);
    jdbc.update(
        "INSERT INTO file_import (id, kind, file_name, run_number, added, changed, removed,"
            + " repeated, rejected, imported_by) VALUES (1, 'SUPPLIER_DOCUMENTS', 'd.zip', 2, 0, 0,"
            + " 0, 0, 0, (SELECT id FROM app_user WHERE username = 'preparer'))");
    jdbc.update(
        "INSERT INTO file_import (id, kind, claim_month, file_name, run_number, added, changed,"
            + " removed, repeated, rejected, imported_by) VALUES (2, 'PURCHASES', DATE"
            + " '2027-01-01', 'p.csv', 3, 0, 0, 0, 0, 0, (SELECT id FROM app_user WHERE username ="
            + " 'preparer'))");
    jdbc.update(
        "INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)"
            + " SELECT 1000 + g, ?, 'J-' || g, DATE '2027-01-03', 100 + g, 17.50 + g, 1"
            + " FROM generate_series(1, ?) g",
        TIN,
        records);
    jdbc.update(
        "INSERT INTO purchase (id, record_ref, claim_month, supplier_tin, invoice_number,"
            + " invoice_date, net, vat, import_id) SELECT 1000 + g, 'JR-' || g, DATE"
            + " '2027-01-01', ?, 'J-' || g, DATE '2027-01-02', 100 + g + 0.25 + (g % 3) * 0.25,"
            + " 17.50 + g + 0.40 + (g % 3) * 0.30, 2 FROM generate_series(1, ?) g",
        TIN, records);
    jdbc.update(
        "INSERT INTO match_result (purchase_id, result, reason, invoice_id, net_left, vat_left,"
            + " changed_in_run) SELECT 1000 + g, 'MATCHED', 'SAME_NUMBER', 1000 + g, 100 + g,"
            + " 17.50 + g, 2 FROM generate_series(1, ?) g",
        records);
  }

  /** What an approver's earlier approval of one record leaves behind. */
  public static void approveDirectly(JdbcTemplate jdbc, long purchaseId) {
    jdbc.update(
        "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by)"
            + " VALUES (nextval('approval_seq'), gen_random_uuid(), 'h', 5,"
            + " (SELECT id FROM app_user WHERE username = 'approver'))");
    jdbc.update(
        "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
            + " SELECT purchase_id, invoice_id, (SELECT max(id) FROM approval), net_left, vat_left"
            + " FROM match_result WHERE purchase_id = ?",
        purchaseId);
  }

  public static long count(JdbcTemplate jdbc, String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }
}
