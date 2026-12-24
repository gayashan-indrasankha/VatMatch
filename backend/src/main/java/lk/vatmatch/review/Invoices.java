package lk.vatmatch.review;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The Invoice and CreditNote of docs/api.yaml, read for a list of invoice ids in two statements.
 */
final class Invoices {

  private Invoices() {}

  record CreditNote(
      String supplierTin,
      String supplierName,
      String number,
      String invoiceNumber,
      LocalDate issueDate,
      String net,
      String vat) {}

  record Invoice(
      long id,
      String supplierTin,
      String supplierName,
      String number,
      LocalDate issueDate,
      String net,
      String vat,
      String netLeft,
      String vatLeft,
      List<CreditNote> creditNotes) {}

  /** The invoices in the order of the ids. Two statements, however many ids there are. */
  static List<Invoice> byIds(JdbcTemplate jdbc, List<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    Long[] wanted = ids.toArray(new Long[0]);
    Map<Long, Invoice> found = new HashMap<>();
    jdbc.query(
        "SELECT b.invoice_id, b.supplier_tin, s.name, b.number, b.issue_date, b.net, b.vat,"
            + " b.net_left, b.vat_left FROM invoice_balance b"
            + " JOIN supplier s ON s.tin = b.supplier_tin WHERE b.invoice_id = ANY (?)",
        rs -> {
          found.put(
              rs.getLong("invoice_id"),
              new Invoice(
                  rs.getLong("invoice_id"),
                  rs.getString("supplier_tin"),
                  rs.getString("name"),
                  rs.getString("number"),
                  rs.getObject("issue_date", LocalDate.class),
                  Amounts.text(rs.getBigDecimal("net")),
                  Amounts.text(rs.getBigDecimal("vat")),
                  Amounts.text(rs.getBigDecimal("net_left")),
                  Amounts.text(rs.getBigDecimal("vat_left")),
                  new ArrayList<>()));
        },
        (Object) wanted);
    jdbc.query(
        "SELECT i.id AS invoice_id, c.supplier_tin, s.name, c.number, c.invoice_number,"
            + " c.issue_date, c.net, c.vat FROM supplier_invoice i"
            + " JOIN credit_note c ON c.supplier_tin = i.supplier_tin"
            + " AND c.invoice_number = i.number JOIN supplier s ON s.tin = c.supplier_tin"
            + " WHERE i.id = ANY (?) ORDER BY c.issue_date, c.number COLLATE \"C\"",
        rs -> {
          BigDecimal net = rs.getBigDecimal("net");
          BigDecimal vat = rs.getBigDecimal("vat");
          found
              .get(rs.getLong("invoice_id"))
              .creditNotes()
              .add(
                  new CreditNote(
                      rs.getString("supplier_tin"),
                      rs.getString("name"),
                      rs.getString("number"),
                      rs.getString("invoice_number"),
                      rs.getObject("issue_date", LocalDate.class),
                      Amounts.text(net),
                      Amounts.text(vat)));
        },
        (Object) wanted);
    List<Invoice> inOrder = new ArrayList<>();
    for (Long id : ids) {
      inOrder.add(found.get(id));
    }
    return inOrder;
  }
}
