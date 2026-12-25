package lk.vatmatch.imports.documents;

import java.sql.Array;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The SQL of a supplier document upload. Up to 5,000 rows are written with one statement for each
 * table, never one by one. Values travel as text arrays and are cast in the statement.
 */
@Component
class DocumentWriter {

  private final JdbcTemplate jdbc;

  DocumentWriter(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The saved documents that have the same supplier, type and number as one of these. */
  @Transactional(propagation = Propagation.MANDATORY)
  List<ExistingDocument> existing(List<SupplierDocument> documents) {
    if (documents.isEmpty()) {
      return List.of();
    }
    return jdbc.query(
        con -> {
          var ps =
              con.prepareStatement(
                  """
                  SELECT 'INVOICE', i.supplier_tin, i.number, i.issue_date, i.net, i.vat, NULL
                  FROM supplier_invoice i
                  JOIN unnest(?::text[], ?::text[]) AS k(t, n)
                    ON i.supplier_tin = k.t AND i.number = k.n
                  UNION ALL
                  SELECT 'CREDIT_NOTE', c.supplier_tin, c.number, c.issue_date, c.net, c.vat,
                         c.invoice_number
                  FROM credit_note c
                  JOIN unnest(?::text[], ?::text[]) AS k(t, n)
                    ON c.supplier_tin = k.t AND c.number = k.n
                  """);
          Array tins = text(con, documents, SupplierDocument::supplierTin);
          Array numbers = text(con, documents, SupplierDocument::number);
          ps.setArray(1, tins);
          ps.setArray(2, numbers);
          ps.setArray(3, tins);
          ps.setArray(4, numbers);
          return ps;
        },
        (rs, n) ->
            new ExistingDocument(
                rs.getString(2),
                DocumentType.valueOf(rs.getString(1)),
                rs.getString(3),
                rs.getObject(4, LocalDate.class),
                rs.getBigDecimal(5),
                rs.getBigDecimal(6),
                rs.getString(7)));
  }

  /** The latest upload decides which name is shown. */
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
  void addInvoices(long importId, List<SupplierDocument> invoices) {
    if (invoices.isEmpty()) {
      return;
    }
    jdbc.update(
        """
        INSERT INTO supplier_invoice (id, supplier_tin, number, issue_date, net, vat, import_id)
        SELECT nextval('supplier_invoice_seq'), x.t, x.n, x.d::date, x.a::numeric, x.v::numeric, ?
        FROM unnest(?::text[], ?::text[], ?::text[], ?::text[], ?::text[]) AS x(t, n, d, a, v)
        """,
        ps -> {
          ps.setLong(1, importId);
          setColumns(ps, 2, invoices);
        });
  }

  @Transactional(propagation = Propagation.MANDATORY)
  void addCreditNotes(long importId, List<SupplierDocument> creditNotes) {
    if (creditNotes.isEmpty()) {
      return;
    }
    jdbc.update(
        """
        INSERT INTO credit_note (id, supplier_tin, number, invoice_number, issue_date, net, vat,
                                 import_id)
        SELECT nextval('credit_note_seq'), x.t, x.n, x.i, x.d::date, x.a::numeric, x.v::numeric, ?
        FROM unnest(?::text[], ?::text[], ?::text[], ?::text[], ?::text[], ?::text[])
             AS x(t, n, d, a, v, i)
        """,
        ps -> {
          ps.setLong(1, importId);
          setColumns(ps, 2, creditNotes);
          ps.setArray(
              7, text(ps.getConnection(), creditNotes, SupplierDocument::creditedInvoiceNumber));
        });
  }

  private static void setColumns(
      java.sql.PreparedStatement ps, int first, List<SupplierDocument> documents)
      throws java.sql.SQLException {
    Connection con = ps.getConnection();
    ps.setArray(first, text(con, documents, SupplierDocument::supplierTin));
    ps.setArray(first + 1, text(con, documents, SupplierDocument::number));
    ps.setArray(first + 2, text(con, documents, d -> d.issueDate().toString()));
    ps.setArray(first + 3, text(con, documents, d -> d.net().toPlainString()));
    ps.setArray(first + 4, text(con, documents, d -> d.vat().toPlainString()));
  }

  private static <T> Array text(Connection con, List<T> items, Function<T, String> value)
      throws java.sql.SQLException {
    return con.createArrayOf("text", items.stream().map(value).toArray());
  }
}
