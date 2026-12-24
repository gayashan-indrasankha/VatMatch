package lk.vatmatch.review;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/months/{month}/records and /record-ids (R11). */
@RestController
class RecordController {

  private static final Set<String> RESULTS =
      Set.of("MATCHED", "AMOUNT_DIFFERS", "POSSIBLE_DUPLICATE", "NOT_REPORTED", "UNCLEAR");
  private static final Set<String> DIFFERENCES = Set.of("NET", "VAT", "BOTH");

  /**
   * The only text that reaches ORDER BY. A value from the request picks a key here, and anything
   * that is not a key is refused, so no request can put its own text into the statement.
   */
  private static final Map<String, String> ORDER =
      Map.of(
          "recordRef", "p.record_ref COLLATE \"C\"",
          "-recordRef", "p.record_ref COLLATE \"C\" DESC",
          "vat", "p.vat, p.record_ref COLLATE \"C\"",
          "-vat", "p.vat DESC, p.record_ref COLLATE \"C\"",
          "invoiceDate", "p.invoice_date, p.record_ref COLLATE \"C\"",
          "-invoiceDate", "p.invoice_date DESC, p.record_ref COLLATE \"C\"");

  static final String FROM =
      " FROM purchase p JOIN supplier s ON s.tin = p.supplier_tin"
          + " JOIN match_result m ON m.purchase_id = p.id"
          + " LEFT JOIN supplier_invoice i ON i.id = m.invoice_id"
          + " LEFT JOIN approval_item ai ON ai.purchase_id = p.id";

  record Row(
      long id,
      String recordRef,
      String supplierTin,
      String supplierName,
      String invoiceNumber,
      LocalDate invoiceDate,
      String net,
      String vat,
      String vatToClaim,
      Result result,
      Reason reason,
      Difference difference,
      String message,
      String matchedNumber,
      boolean approved,
      int changedInRun,
      Decision latestDecision) {}

  record Page(
      int page, int size, long total, int run, String vat, String vatToClaim, List<Row> items) {}

  record ApprovableIds(int run, long total, List<Long> recordIds, String vatToClaim) {}

  /** A WHERE clause made of fixed pieces, and the values that go with its question marks. */
  private record Where(String sql, List<Object> values) {}

  /** The columns of one row of the table, and of the Record screen. */
  static final String ROW_COLUMNS =
      "p.id, p.record_ref, p.supplier_tin, s.name AS supplier_name, p.invoice_number,"
          + " p.invoice_date, p.net, p.vat, m.result, m.reason, m.differs, m.net_left,"
          + " m.vat_left, i.number AS matched_number, i.net AS invoice_net,"
          + " i.vat AS invoice_vat, ai.vat AS approved_vat,"
          + " ai.purchase_id IS NOT NULL AS approved, m.changed_in_run,"
          + " (SELECT p2.record_ref FROM match_result m2 JOIN purchase p2"
          + "   ON p2.id = m2.purchase_id WHERE m2.invoice_id = m.invoice_id"
          + "   AND m2.result = 'MATCHED' AND m2.purchase_id <> p.id LIMIT 1) AS other_record,"
          + " (SELECT n.decision FROM review_note n WHERE n.record_ref = p.record_ref"
          + "   ORDER BY n.id DESC LIMIT 1) AS latest_decision";

  static Row row(ResultSet rs, int rowNumber) throws SQLException {
    String reason = rs.getString("reason");
    String differs = rs.getString("differs");
    BigDecimal net = rs.getBigDecimal("net");
    BigDecimal vat = rs.getBigDecimal("vat");
    String matched = rs.getString("matched_number");
    Messages.Invoice invoice =
        matched == null
            ? null
            : new Messages.Invoice(
                matched,
                rs.getBigDecimal("net_left"),
                rs.getBigDecimal("vat_left"),
                rs.getBigDecimal("invoice_net"),
                rs.getBigDecimal("invoice_vat"));
    String latest = rs.getString("latest_decision");
    boolean isMatched = "MATCHED".equals(rs.getString("result"));
    BigDecimal saved = rs.getBigDecimal("approved_vat");
    return new Row(
        rs.getLong("id"),
        rs.getString("record_ref"),
        rs.getString("supplier_tin"),
        rs.getString("supplier_name"),
        rs.getString("invoice_number"),
        rs.getObject("invoice_date", LocalDate.class),
        Amounts.text(net),
        Amounts.text(vat),
        isMatched ? Amounts.text(saved != null ? saved : rs.getBigDecimal("vat_left")) : null,
        Result.valueOf(rs.getString("result")),
        Reason.valueOf(reason),
        differs == null ? null : Difference.valueOf(differs),
        Messages.of(reason, differs, net, vat, invoice, rs.getString("other_record")),
        matched,
        rs.getBoolean("approved"),
        rs.getInt("changed_in_run"),
        latest == null ? null : Decision.valueOf(latest));
  }

  private final JdbcTemplate jdbc;

  RecordController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private static Where where(
      LocalDate month,
      List<String> results,
      String difference,
      Boolean approved,
      String supplier,
      String search) {
    StringBuilder sql = new StringBuilder(" WHERE p.claim_month = ?");
    List<Object> values = new ArrayList<>();
    values.add(Date.valueOf(month));
    if (results != null && !results.isEmpty()) {
      sql.append(" AND m.result = ANY (?)");
      values.add(results.toArray(new String[0]));
    }
    if (difference != null) {
      sql.append(" AND m.differs = ?");
      values.add(difference);
    }
    if (approved != null) {
      sql.append(approved ? " AND ai.purchase_id IS NOT NULL" : " AND ai.purchase_id IS NULL");
    }
    if (supplier != null) {
      sql.append(" AND p.supplier_tin = ?");
      values.add(supplier);
    }
    if (search != null) {
      // strpos has no wildcards, so a % or _ typed by the user is only a character.
      sql.append(
          " AND (strpos(upper(p.record_ref), upper(?)) > 0"
              + " OR strpos(upper(p.invoice_number), upper(?)) > 0)");
      values.add(search);
      values.add(search);
    }
    return new Where(sql.toString(), values);
  }

  /** Three statements however many rows: the run, the totals, and the page itself. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/months/{month}/records", produces = "application/json")
  Page records(
      @PathVariable String month,
      @RequestParam(required = false) List<String> result,
      @RequestParam(required = false) String difference,
      @Parameter(schema = @Schema(type = "boolean")) @RequestParam(required = false)
          String approved,
      @RequestParam(required = false) String supplier,
      @RequestParam(required = false) String search,
      @RequestParam(required = false) String sort,
      @Parameter(schema = @Schema(type = "integer", minimum = "0", defaultValue = "0"))
          @RequestParam(name = "page", required = false)
          String pageNumber,
      @Parameter(
              schema =
                  @Schema(type = "integer", minimum = "1", maximum = "200", defaultValue = "50"))
          @RequestParam(name = "size", required = false)
          String pageSize) {
    LocalDate first = Months.first(month);
    // An empty value is refused, not replaced by the default, as docs/api.yaml has no empty value.
    String order = ORDER.get(sort == null ? "-vat" : sort);
    int page = Months.number(pageNumber, 0);
    int size = Months.number(pageSize, 50);
    if (order == null
        || page < 0
        || size < 1
        || size > 200
        || (result != null && !RESULTS.containsAll(result))
        || (difference != null
            && (!DIFFERENCES.contains(difference)
                || result == null
                || !result.equals(List.of("AMOUNT_DIFFERS"))))) {
      throw Months.bad();
    }
    Where filter =
        where(
            first,
            result,
            difference,
            Months.flag(approved),
            Months.tin(supplier),
            Months.search(search));

    int run = currentRun();

    Object[] totals =
        jdbc.queryForObject(
            "SELECT count(*), coalesce(sum(p.vat), 0),"
                + " coalesce(sum(CASE WHEN m.result = 'MATCHED' THEN coalesce(ai.vat, m.vat_left)"
                + " END), 0)"
                + FROM
                + filter.sql(),
            (rs, row) -> new Object[] {rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3)},
            filter.values().toArray());

    List<Object> values = new ArrayList<>(filter.values());
    values.add(size);
    values.add((long) page * size);
    List<Row> items =
        jdbc.query(
            "SELECT "
                + ROW_COLUMNS
                + FROM
                + filter.sql()
                + " ORDER BY "
                + order
                + " LIMIT ? OFFSET ?",
            RecordController::row,
            values.toArray());

    return new Page(
        page,
        size,
        (Long) totals[0],
        run,
        Amounts.text((BigDecimal) totals[1]),
        Amounts.text((BigDecimal) totals[2]),
        items);
  }

  /**
   * The records an approval of this month would accept: matched, not approved, and not changed
   * after the run that is read first. Largest VAT to claim first, at most 5,000.
   */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/months/{month}/record-ids", produces = "application/json")
  ApprovableIds approvableIds(
      @PathVariable String month,
      @RequestParam(required = false) String supplier,
      @RequestParam(required = false) String search) {
    LocalDate first = Months.first(month);
    Where filter =
        where(first, List.of("MATCHED"), null, false, Months.tin(supplier), Months.search(search));
    int run = currentRun();
    Long total =
        jdbc.queryForObject(
            "SELECT count(*)" + FROM + filter.sql(), Long.class, filter.values().toArray());
    List<Long> ids = new ArrayList<>();
    BigDecimal[] sum = {BigDecimal.ZERO};
    jdbc.query(
        "SELECT p.id, m.vat_left"
            + FROM
            + filter.sql()
            + " AND m.changed_in_run <= ? ORDER BY m.vat_left DESC, p.id LIMIT 5000",
        rs -> {
          ids.add(rs.getLong("id"));
          sum[0] = sum[0].add(rs.getBigDecimal("vat_left"));
        },
        append(filter.values(), run));
    return new ApprovableIds(run, total == null ? 0 : total, ids, Amounts.text(sum[0]));
  }

  private static Object[] append(List<Object> values, Object more) {
    List<Object> all = new ArrayList<>(values);
    all.add(more);
    return all.toArray();
  }

  private int currentRun() {
    return jdbc.queryForObject("SELECT current_run FROM company WHERE id = 1", Integer.class);
  }
}
