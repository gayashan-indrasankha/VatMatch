package lk.vatmatch.review;

import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;

/** Made-up rows for the review tests, written straight into the tables the importer would fill. */
final class ReviewData {

  static final String SUPPLIER_A = "999100001";
  static final String SUPPLIER_B = "999100002";

  private final JdbcTemplate jdbc;

  ReviewData(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Empties everything the importer writes. The accounts and the company stay. */
  void clear() {
    jdbc.execute(
        "TRUNCATE audit_event, approval_item, approval, review_note, record_change,"
            + " unrecorded_invoice, match_candidate, match_result, purchase, credit_note,"
            + " supplier_invoice, import_problem, file_import, supplier CASCADE");
    jdbc.update("UPDATE company SET current_run = 0");
  }

  void run(int run) {
    jdbc.update("UPDATE company SET current_run = ?", run);
  }

  void suppliers() {
    jdbc.update("INSERT INTO supplier (tin, name) VALUES (?, 'Alpha Traders')", SUPPLIER_A);
    jdbc.update("INSERT INTO supplier (tin, name) VALUES (?, 'beta Supplies')", SUPPLIER_B);
  }

  void purchaseImport(long id, String month, int run) {
    jdbc.update(
        "INSERT INTO file_import (id, kind, claim_month, file_name, run_number, added, changed,"
            + " removed, repeated, rejected, imported_by)"
            + " VALUES (?, 'PURCHASES', ?::date, 'purchases.csv', ?, 3, 0, 0, 0, 1,"
            + " (SELECT id FROM app_user WHERE username = 'preparer'))",
        id,
        month + "-01",
        run);
  }

  void documentImport(long id, int run) {
    jdbc.update(
        "INSERT INTO file_import (id, kind, file_name, run_number, added, changed, removed,"
            + " repeated, rejected, imported_by)"
            + " VALUES (?, 'SUPPLIER_DOCUMENTS', 'documents.zip', ?, 4, 0, 0, 0, 0,"
            + " (SELECT id FROM app_user WHERE username = 'preparer'))",
        id,
        run);
  }

  void invoice(long id, String tin, String number, String net, String vat, long importId) {
    jdbc.update(
        "INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)"
            + " VALUES (?, ?, ?, DATE '2026-10-05', ?, ?, ?)",
        id,
        tin,
        number,
        new BigDecimal(net),
        new BigDecimal(vat),
        importId);
  }

  void creditNote(long id, String tin, String number, String invoice, String net, String vat) {
    jdbc.update(
        "INSERT INTO credit_note (id, supplier_tin, number, invoice_number, issue_date, net, vat,"
            + " import_id) VALUES (?, ?, ?, ?, DATE '2026-10-20', ?, ?, 1)",
        id,
        tin,
        number,
        invoice,
        new BigDecimal(net),
        new BigDecimal(vat));
  }

  void purchase(
      long id, String ref, String month, String tin, String number, String net, String vat) {
    jdbc.update(
        "INSERT INTO purchase (id, record_ref, claim_month, supplier_tin, invoice_number,"
            + " invoice_date, net, vat, import_id)"
            + " VALUES (?, ?, ?::date, ?, ?, DATE '2026-10-04', ?, ?, 1)",
        id,
        ref,
        month + "-01",
        tin,
        number,
        new BigDecimal(net),
        new BigDecimal(vat));
  }

  /** A result with an invoice: matched, amount differs or possible duplicate. */
  void result(
      long purchaseId,
      String result,
      String reason,
      String differs,
      long invoiceId,
      String netLeft,
      String vatLeft,
      int changedInRun) {
    jdbc.update(
        "INSERT INTO match_result (purchase_id, result, reason, differs, invoice_id, net_left,"
            + " vat_left, changed_in_run) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        purchaseId,
        result,
        reason,
        differs,
        invoiceId,
        new BigDecimal(netLeft),
        new BigDecimal(vatLeft),
        changedInRun);
  }

  void notReported(long purchaseId, int changedInRun) {
    jdbc.update(
        "INSERT INTO match_result (purchase_id, result, reason, changed_in_run)"
            + " VALUES (?, 'NOT_REPORTED', 'NOTHING_FOUND', ?)",
        purchaseId,
        changedInRun);
  }

  void unclear(long purchaseId, int changedInRun) {
    jdbc.update(
        "INSERT INTO match_result (purchase_id, result, reason, could_be, changed_in_run)"
            + " VALUES (?, 'UNCLEAR', 'SEVERAL_INVOICES_FIT', 2, ?)",
        purchaseId,
        changedInRun);
  }

  void candidate(long purchaseId, long invoiceId) {
    jdbc.update(
        "INSERT INTO match_candidate (purchase_id, invoice_id) VALUES (?, ?)",
        purchaseId,
        invoiceId);
  }

  void note(String ref, String decision, String note, int onRun) {
    jdbc.update(
        "INSERT INTO review_note (record_ref, decision, note, on_run, written_by)"
            + " VALUES (?, ?, ?, ?, (SELECT id FROM app_user WHERE username = 'preparer'))",
        ref,
        decision,
        note,
        onRun);
  }

  /** One row of record_change. before and after are the JSON of a RecordVersion. */
  void change(long id, String ref, long importId, String kind, String before, String after) {
    jdbc.update(
        "INSERT INTO record_change (id, record_ref, import_id, kind, before, after)"
            + " VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb)",
        id,
        ref,
        importId,
        kind,
        before,
        after);
  }

  void problem(long id, long importId, String place, String problem) {
    jdbc.update(
        "INSERT INTO import_problem (id, import_id, place, problem) VALUES (?, ?, ?, ?)",
        id,
        importId,
        place,
        problem);
  }

  /** An unclear record that could be the given number of invoices, as the table says. */
  void unclear(long purchaseId, int couldBe, int changedInRun) {
    jdbc.update(
        "INSERT INTO match_result (purchase_id, result, reason, could_be, changed_in_run)"
            + " VALUES (?, 'UNCLEAR', 'SEVERAL_INVOICES_FIT', ?, ?)",
        purchaseId,
        couldBe,
        changedInRun);
  }

  void approve(long approvalId, long purchaseId, long invoiceId, String net, String vat) {
    approve(approvalId, purchaseId, invoiceId, net, vat, null);
  }

  /** approvedAt is an ISO instant such as 2099-01-01T00:00:00Z, or null for the time of now. */
  void approve(
      long approvalId, long purchaseId, long invoiceId, String net, String vat, String approvedAt) {
    jdbc.update(
        "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by, approved_at)"
            + " VALUES (?, gen_random_uuid(), 'h', 1, (SELECT id FROM app_user WHERE"
            + " username = 'approver'), coalesce(?::timestamptz, now()))",
        approvalId,
        approvedAt);
    jdbc.update(
        "INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)"
            + " VALUES (?, ?, ?, ?, ?)",
        purchaseId,
        invoiceId,
        approvalId,
        new BigDecimal(net),
        new BigDecimal(vat));
  }

  void unrecorded(long invoiceId) {
    jdbc.update("INSERT INTO unrecorded_invoice (invoice_id) VALUES (?)", invoiceId);
  }

  /**
   * October 2026 with one record of each kind, and one record of November. Run 3 is the current
   * one.
   */
  void october() {
    suppliers();
    purchaseImport(1, "2026-10", 1);
    documentImport(2, 2);
    run(3);
    // The supplier's VAT after credit notes is Rs 0.50 less than what the company typed for
    // PV-1, and Rs 0.40 more for PV-9, so the two kinds of VAT can never be taken for each other.
    invoice(1, SUPPLIER_A, "INV-1", "1000.00", "179.50", 2);
    invoice(2, SUPPLIER_A, "INV-2", "2000.00", "360.00", 2);
    invoice(3, SUPPLIER_B, "B-3", "500.00", "90.00", 2);
    invoice(4, SUPPLIER_B, "B-4", "800.00", "144.00", 2);
    invoice(5, SUPPLIER_B, "B-5", "100.00", "18.00", 2);
    invoice(6, SUPPLIER_A, "INV-6", "400.00", "72.00", 2);
    invoice(7, SUPPLIER_A, "INV-9", "1000.00", "180.20", 2);

    purchase(1, "PV-1", "2026-10", SUPPLIER_A, "INV-1", "1000.00", "180.00");
    result(1, "MATCHED", "SAME_NUMBER", null, 1, "1000.00", "179.50", 2);
    purchase(2, "PV-2", "2026-10", SUPPLIER_A, "INV-2", "2000.00", "360.00");
    result(2, "MATCHED", "SAME_NUMBER", null, 2, "2000.00", "360.00", 1);
    approve(1, 2, 2, "2000.00", "360.00");
    // A credit note that arrived after the approval.
    creditNote(1, SUPPLIER_A, "CN-1", "INV-2", "200.00", "36.00");
    purchase(3, "PV-3", "2026-10", SUPPLIER_B, "B-3", "500.00", "100.00");
    result(3, "AMOUNT_DIFFERS", "AMOUNTS_DIFFER", "VAT", 3, "500.00", "90.00", 2);
    purchase(4, "PV-4", "2026-10", SUPPLIER_B, "B-9", "300.00", "54.00");
    notReported(4, 3);
    purchase(5, "PV-5", "2026-10", SUPPLIER_B, "B-4", "800.00", "144.00");
    unclear(5, 3);
    purchase(6, "PV-6", "2026-10", SUPPLIER_A, "INV-1", "1000.00", "180.00");
    result(6, "POSSIBLE_DUPLICATE", "INVOICE_ALREADY_USED", null, 1, "1000.00", "179.50", 2);
    purchase(7, "PV-7", "2026-11", SUPPLIER_A, "INV-7", "100.00", "18.00");
    notReported(7, 3);

    // Approved, and its invoice has not changed since: it must not be listed as changed later.
    purchase(8, "PV-8", "2026-10", SUPPLIER_A, "INV-6", "400.00", "72.40");
    result(8, "MATCHED", "SAME_NUMBER", null, 6, "400.00", "72.00", 1);
    approve(2, 8, 6, "400.00", "72.00");
    purchase(9, "PV-9", "2026-10", SUPPLIER_A, "INV-9", "1000.00", "179.80");
    result(9, "MATCHED", "SAME_NUMBER", null, 7, "1000.00", "180.20", 2);

    unrecorded(4);
    unrecorded(5);
    creditNote(2, SUPPLIER_B, "CN-2", "B-404", "10.00", "1.80");
    // Takes Rs 3.60 off B-5, which no record has, so only Rs 14.40 of it is left to claim.
    creditNote(3, SUPPLIER_B, "CN-3", "B-5", "20.00", "3.60");
  }

  /**
   * January 2027 with the given number of records, each with its own invoice. Two of three are
   * matched, with VAT that differs, and the rest are not reported. Made with one statement each.
   */
  void suppliers2027(int records) {
    purchaseImport(10, "2027-01", 3);
    jdbc.update(
        "INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)"
            + " SELECT 1000 + g, ?, 'J-' || g, DATE '2027-01-03', 100 + g, 18 + g, 2"
            + " FROM generate_series(1, ?) g",
        SUPPLIER_A,
        records);
    jdbc.update(
        "INSERT INTO purchase (id, record_ref, claim_month, supplier_tin, invoice_number,"
            + " invoice_date, net, vat, import_id) SELECT 1000 + g, 'JR-' || g, DATE '2027-01-01',"
            + " ?, 'J-' || g, DATE '2027-01-02', 100 + g, 18 + g, 10 FROM generate_series(1, ?) g",
        SUPPLIER_A,
        records);
    jdbc.update(
        "INSERT INTO match_result (purchase_id, result, reason, invoice_id, net_left, vat_left,"
            + " changed_in_run) SELECT 1000 + g, 'MATCHED', 'SAME_NUMBER', 1000 + g, 100 + g,"
            + " 18 + g, 2 FROM generate_series(1, ?) g WHERE g % 3 <> 0",
        records);
    jdbc.update(
        "INSERT INTO match_result (purchase_id, result, reason, changed_in_run)"
            + " SELECT 1000 + g, 'NOT_REPORTED', 'NOTHING_FOUND', 2 FROM generate_series(1, ?) g"
            + " WHERE g % 3 = 0",
        records);
  }
}
