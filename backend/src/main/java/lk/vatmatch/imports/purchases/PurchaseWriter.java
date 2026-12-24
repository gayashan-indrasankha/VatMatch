package lk.vatmatch.imports.purchases;

import java.sql.Array;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The SQL of an import. Up to 10,000 rows are written with one statement for each kind of change,
 * never one by one. Values travel as text arrays and are cast in the statement, so no driver detail
 * decides how a date or an amount is read.
 */
@Component
class PurchaseWriter {

  private final JdbcTemplate jdbc;

  PurchaseWriter(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  List<ExistingPurchase> existing(YearMonth month, List<String> refs) {
    return jdbc.query(
        con -> {
          var ps =
              con.prepareStatement(
                  """
                  SELECT p.record_ref, p.claim_month, p.supplier_tin, p.invoice_number, p.invoice_date,
                         p.net, p.vat,
                         EXISTS (SELECT 1 FROM approval_item a WHERE a.purchase_id = p.id)
                  FROM purchase p
                  WHERE p.claim_month = ? OR p.record_ref = ANY (?)
                  """);
          ps.setObject(1, month.atDay(1));
          ps.setArray(2, text(con, refs, Function.identity()));
          return ps;
        },
        (rs, n) ->
            new ExistingPurchase(
                rs.getString(1),
                YearMonth.from(rs.getObject(2, LocalDate.class)),
                rs.getBoolean(8),
                rs.getString(3),
                rs.getString(4),
                rs.getObject(5, LocalDate.class),
                rs.getBigDecimal(6),
                rs.getBigDecimal(7)));
  }

  /** The latest upload decides which name is shown, also when nothing else changes. */
  @Transactional(propagation = Propagation.MANDATORY)
  void saveSupplierNames(Map<String, String> names) {
    if (names.isEmpty()) {
      return;
    }
    List<String> tins = List.copyOf(names.keySet());
    jdbc.update(
        """
        INSERT INTO supplier (tin, name)
        SELECT t, n FROM unnest(?::text[], ?::text[]) AS x(t, n)
        ON CONFLICT (tin) DO UPDATE SET name = EXCLUDED.name WHERE supplier.name <> EXCLUDED.name
        """,
        ps -> {
          Connection con = ps.getConnection();
          ps.setArray(1, text(con, tins, t -> t));
          ps.setArray(2, text(con, tins, names::get));
        });
  }

  @Transactional(propagation = Propagation.MANDATORY)
  void add(YearMonth month, long importId, List<PurchaseRow> rows) {
    if (rows.isEmpty()) {
      return;
    }
    jdbc.update(
        """
        INSERT INTO purchase (id, record_ref, claim_month, supplier_tin, invoice_number, invoice_date,
                              net, vat, import_id)
        SELECT nextval('purchase_seq'), x.r, ?, x.t, x.n, x.d::date, x.a::numeric, x.v::numeric, ?
        FROM unnest(?::text[], ?::text[], ?::text[], ?::text[], ?::text[], ?::text[]) AS x(r, t, n, d, a, v)
        """,
        ps -> {
          ps.setObject(1, month.atDay(1));
          ps.setLong(2, importId);
          setColumns(ps, 3, rows);
        });
  }

  @Transactional(propagation = Propagation.MANDATORY)
  void change(long importId, List<PurchaseRow> rows) {
    if (rows.isEmpty()) {
      return;
    }
    jdbc.update(
        """
        UPDATE purchase p
        SET supplier_tin = x.t, invoice_number = x.n, invoice_date = x.d::date,
            net = x.a::numeric, vat = x.v::numeric, import_id = ?
        FROM unnest(?::text[], ?::text[], ?::text[], ?::text[], ?::text[], ?::text[]) AS x(r, t, n, d, a, v)
        WHERE p.record_ref = x.r
        """,
        ps -> {
          ps.setLong(1, importId);
          setColumns(ps, 2, rows);
        });
  }

  /** Their results go with them, by ON DELETE CASCADE. */
  @Transactional(propagation = Propagation.MANDATORY)
  void remove(List<String> refs) {
    if (refs.isEmpty()) {
      return;
    }
    jdbc.update(
        "DELETE FROM purchase WHERE record_ref = ANY (?)",
        ps -> ps.setArray(1, text(ps.getConnection(), refs, Function.identity())));
  }

  private static void setColumns(java.sql.PreparedStatement ps, int first, List<PurchaseRow> rows)
      throws java.sql.SQLException {
    Connection con = ps.getConnection();
    ps.setArray(first, text(con, rows, PurchaseRow::recordRef));
    ps.setArray(first + 1, text(con, rows, PurchaseRow::supplierTin));
    ps.setArray(first + 2, text(con, rows, PurchaseRow::invoiceNumber));
    ps.setArray(first + 3, text(con, rows, r -> r.invoiceDate().toString()));
    ps.setArray(first + 4, text(con, rows, r -> r.net().toPlainString()));
    ps.setArray(first + 5, text(con, rows, r -> r.vat().toPlainString()));
  }

  private static <T> Array text(Connection con, List<T> items, Function<T, String> value)
      throws java.sql.SQLException {
    return con.createArrayOf("text", items.stream().map(value).toArray());
  }
}
