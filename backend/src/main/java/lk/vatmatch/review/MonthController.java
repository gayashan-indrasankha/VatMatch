package lk.vatmatch.review;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/months, /overview and /suppliers: what the Month screen shows (R10). */
@RestController
class MonthController {

  private static final List<String> RESULTS =
      List.of("MATCHED", "AMOUNT_DIFFERS", "POSSIBLE_DUPLICATE", "NOT_REPORTED", "UNCLEAR");

  record MonthSummary(String month, long records) {}

  record SupplierSummary(String supplierTin, String supplierName, long records) {}

  record CountAndVat(long records, String vat) {}

  record ResultLine(Result result, long records, String vat) {}

  record AmountDiffers(long net, long vat, long both) {}

  record Unrecorded(long invoices, String vat) {}

  record Upload(
      long id,
      UploadKind kind,
      String month,
      String fileName,
      int run,
      int added,
      int changed,
      int removed,
      int repeated,
      int rejected,
      int outsideMonth,
      String importedBy,
      OffsetDateTime importedAt) {}

  record Overview(
      String month,
      int run,
      CountAndVat waitingForApproval,
      CountAndVat approved,
      CountAndVat mismatches,
      List<ResultLine> results,
      AmountDiffers amountDiffers,
      long changedLater,
      Unrecorded unrecordedInvoices,
      long waitingCreditNotes,
      List<Upload> latestUploads) {}

  private final JdbcTemplate jdbc;

  MonthController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Transactional(readOnly = true)
  @GetMapping(value = "/api/months", produces = "application/json")
  List<MonthSummary> months() {
    return jdbc.query(
        "SELECT claim_month, count(*) AS records FROM purchase GROUP BY claim_month"
            + " ORDER BY claim_month DESC",
        (rs, row) ->
            new MonthSummary(
                Months.text(rs.getObject("claim_month", LocalDate.class)), rs.getLong("records")));
  }

  @Transactional(readOnly = true)
  @GetMapping(value = "/api/months/{month}/suppliers", produces = "application/json")
  List<SupplierSummary> suppliers(@PathVariable String month) {
    LocalDate first = Months.first(month);
    return jdbc.query(
        "SELECT s.tin, s.name, count(*) AS records FROM purchase p"
            + " JOIN supplier s ON s.tin = p.supplier_tin WHERE p.claim_month = ?"
            + " GROUP BY s.tin, s.name ORDER BY s.name COLLATE \"C\", s.tin",
        (rs, row) ->
            new SupplierSummary(rs.getString("tin"), rs.getString("name"), rs.getLong("records")),
        Date.valueOf(first));
  }

  /**
   * One snapshot, so every number comes from the same moment, and the run number is read first, so
   * the screen can only look older than it is, never newer (docs/design.md "Approving").
   */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/months/{month}/overview", produces = "application/json")
  Overview overview(@PathVariable String month) {
    LocalDate first = Months.first(month);
    Date day = Date.valueOf(first);
    int run = jdbc.queryForObject("SELECT current_run FROM company WHERE id = 1", Integer.class);

    long[] count = new long[RESULTS.size()];
    BigDecimal[] vat = new BigDecimal[RESULTS.size()];
    java.util.Arrays.fill(vat, BigDecimal.ZERO);
    BigDecimal[] toClaim = {BigDecimal.ZERO};
    long[] kinds = new long[3];
    jdbc.query(
        "SELECT m.result, m.differs, count(*) AS records, sum(p.vat) AS vat,"
            + " sum(m.vat_left) AS vat_left FROM purchase p"
            + " JOIN match_result m ON m.purchase_id = p.id"
            + " WHERE p.claim_month = ? AND NOT EXISTS"
            + " (SELECT 1 FROM approval_item a WHERE a.purchase_id = p.id)"
            + " GROUP BY m.result, m.differs",
        rs -> {
          int at = RESULTS.indexOf(rs.getString("result"));
          count[at] += rs.getLong("records");
          vat[at] = vat[at].add(rs.getBigDecimal("vat"));
          if (at == 0) {
            toClaim[0] = toClaim[0].add(rs.getBigDecimal("vat_left"));
          }
          String differs = rs.getString("differs");
          if (differs != null) {
            kinds["NET".equals(differs) ? 0 : "VAT".equals(differs) ? 1 : 2] +=
                rs.getLong("records");
          }
        },
        day);

    long mismatchCount = 0;
    BigDecimal mismatchVat = BigDecimal.ZERO;
    List<ResultLine> results = new ArrayList<>();
    for (int at = 0; at < RESULTS.size(); at++) {
      results.add(
          new ResultLine(Result.valueOf(RESULTS.get(at)), count[at], Amounts.text(vat[at])));
      if (at > 0) {
        mismatchCount += count[at];
        mismatchVat = mismatchVat.add(vat[at]);
      }
    }

    CountAndVat approved =
        jdbc.queryForObject(
            "SELECT count(*) AS records, coalesce(sum(a.vat), 0) AS vat FROM approval_item a"
                + " JOIN purchase p ON p.id = a.purchase_id WHERE p.claim_month = ?",
            (rs, row) ->
                new CountAndVat(rs.getLong("records"), Amounts.text(rs.getBigDecimal("vat"))),
            day);

    // The approved amounts no longer equal what is left on the invoice (R16).
    Long changedLater =
        jdbc.queryForObject(
            "SELECT count(*) FROM approval_item a JOIN purchase p ON p.id = a.purchase_id"
                + " JOIN invoice_balance b ON b.invoice_id = a.invoice_id"
                + " WHERE p.claim_month = ? AND (a.net <> b.net_left OR a.vat <> b.vat_left)",
            Long.class,
            day);

    Unrecorded unrecorded =
        jdbc.queryForObject(
            "SELECT count(*) AS invoices, coalesce(sum(b.vat_left), 0) AS vat"
                + " FROM unrecorded_invoice u JOIN invoice_balance b ON b.invoice_id = u.invoice_id",
            (rs, row) ->
                new Unrecorded(rs.getLong("invoices"), Amounts.text(rs.getBigDecimal("vat"))));

    Long waiting =
        jdbc.queryForObject(
            "SELECT count(*) FROM credit_note c WHERE NOT EXISTS (SELECT 1 FROM supplier_invoice i"
                + " WHERE i.supplier_tin = c.supplier_tin AND i.number = c.invoice_number)",
            Long.class);

    List<Upload> uploads = new ArrayList<>();
    uploads.addAll(latest("f.kind = 'PURCHASES' AND f.claim_month = ?", day));
    uploads.addAll(latest("f.kind = 'SUPPLIER_DOCUMENTS'"));

    return new Overview(
        Months.text(first),
        run,
        new CountAndVat(count[0], Amounts.text(toClaim[0])),
        approved,
        new CountAndVat(mismatchCount, Amounts.text(mismatchVat)),
        results,
        new AmountDiffers(kinds[0], kinds[1], kinds[2]),
        changedLater == null ? 0 : changedLater,
        unrecorded,
        waiting == null ? 0 : waiting,
        uploads);
  }

  static final String UPLOAD_COLUMNS =
      "f.id, f.kind, f.claim_month, f.file_name, f.run_number, f.added, f.changed,"
          + " f.removed, f.repeated, f.rejected, f.outside_month, u.username, f.imported_at"
          + " FROM file_import f JOIN app_user u ON u.id = f.imported_by";

  static Upload upload(ResultSet rs, int row) throws SQLException {
    LocalDate claim = rs.getObject("claim_month", LocalDate.class);
    return new Upload(
        rs.getLong("id"),
        UploadKind.valueOf(rs.getString("kind")),
        claim == null ? null : Months.text(claim),
        rs.getString("file_name"),
        rs.getInt("run_number"),
        rs.getInt("added"),
        rs.getInt("changed"),
        rs.getInt("removed"),
        rs.getInt("repeated"),
        rs.getInt("rejected"),
        rs.getInt("outside_month"),
        rs.getString("username"),
        rs.getObject("imported_at", OffsetDateTime.class));
  }

  private List<Upload> latest(String condition, Object... args) {
    return jdbc.query(
        "SELECT " + UPLOAD_COLUMNS + " WHERE " + condition + " ORDER BY f.id DESC LIMIT 1",
        MonthController::upload,
        args);
  }
}
