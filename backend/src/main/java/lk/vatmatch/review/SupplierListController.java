package lk.vatmatch.review;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * What each supplier has to check (R12), as JSON and as a CSV download. Both answers are one
 * read-only snapshot and call the same static query, not a method of this class, so each keeps the
 * transaction of its own endpoint.
 */
@RestController
class SupplierListController {

  enum Kind {
    AMOUNT_DIFFERS,
    NOT_REPORTED
  }

  record Entry(
      String recordRef,
      String invoiceNumber,
      LocalDate invoiceDate,
      String net,
      String vat,
      Kind result,
      String message,
      String supplierInvoiceNumber,
      String supplierNet,
      String supplierVat) {}

  record SupplierToAsk(String supplierTin, String supplierName, List<Entry> records) {}

  private final JdbcTemplate jdbc;

  SupplierListController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/months/{month}/supplier-list", produces = "application/json")
  List<SupplierToAsk> list(
      @PathVariable String month, @RequestParam(required = false) String supplier) {
    return read(jdbc, Months.first(month), Months.tin(supplier));
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/months/{month}/supplier-list.csv", produces = "text/csv")
  ResponseEntity<byte[]> download(
      @PathVariable String month, @RequestParam(required = false) String supplier) {
    LocalDate first = Months.first(month);
    String tin = Months.tin(supplier);
    byte[] file = SupplierCsv.write(read(jdbc, first, tin));
    // Both parts of the name were checked above, so the header cannot be bent.
    String name = "supplier-list-" + Months.text(first) + (tin == null ? "" : "-" + tin) + ".csv";
    return ResponseEntity.ok()
        .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(name).build().toString())
        .body(file);
  }

  /**
   * Records that nobody reported or whose amounts differ. A credit note that the company forgot
   * (CREDIT_NOTE_NOT_DEDUCTED) is left out, because the supplier has nothing to check there.
   */
  private static List<SupplierToAsk> read(JdbcTemplate jdbc, LocalDate month, String tin) {
    StringBuilder sql =
        new StringBuilder(
            "SELECT s.tin, s.name, p.record_ref, p.invoice_number, p.invoice_date, p.net, p.vat,"
                + " m.reason, i.number AS supplier_number, m.net_left, m.vat_left"
                + " FROM purchase p JOIN supplier s ON s.tin = p.supplier_tin"
                + " JOIN match_result m ON m.purchase_id = p.id"
                + " LEFT JOIN supplier_invoice i ON i.id = m.invoice_id"
                + " WHERE p.claim_month = ? AND m.reason IN ('AMOUNTS_DIFFER', 'NOTHING_FOUND')");
    List<Object> values = new ArrayList<>();
    values.add(Date.valueOf(month));
    if (tin != null) {
      sql.append(" AND p.supplier_tin = ?");
      values.add(tin);
    }
    sql.append(" ORDER BY s.name COLLATE \"C\", s.tin, p.record_ref COLLATE \"C\", p.id");

    List<SupplierToAsk> list = new ArrayList<>();
    jdbc.query(
        sql.toString(),
        rs -> {
          String supplierTin = rs.getString("tin");
          if (list.isEmpty() || !list.getLast().supplierTin().equals(supplierTin)) {
            list.add(new SupplierToAsk(supplierTin, rs.getString("name"), new ArrayList<>()));
          }
          String reason = rs.getString("reason");
          boolean differs = reason.equals("AMOUNTS_DIFFER");
          var supplierNet = rs.getBigDecimal("net_left");
          var supplierVat = rs.getBigDecimal("vat_left");
          var net = rs.getBigDecimal("net");
          var vat = rs.getBigDecimal("vat");
          list.getLast()
              .records()
              .add(
                  new Entry(
                      rs.getString("record_ref"),
                      rs.getString("invoice_number"),
                      rs.getObject("invoice_date", LocalDate.class),
                      Amounts.text(net),
                      Amounts.text(vat),
                      differs ? Kind.AMOUNT_DIFFERS : Kind.NOT_REPORTED,
                      Messages.forSupplier(reason, supplierNet, supplierVat, net, vat),
                      differs ? rs.getString("supplier_number") : null,
                      differs ? Amounts.text(supplierNet) : null,
                      differs ? Amounts.text(supplierVat) : null));
        },
        values.toArray());
    return list;
  }
}
