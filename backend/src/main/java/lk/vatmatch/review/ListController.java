package lk.vatmatch.review;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The lists that run page by page: past uploads and their problems, invoices that are in none of
 * the records (R7), and credit notes that wait for their invoice (R5). Each answer is one read-only
 * snapshot, so the total and the page agree. Every order ends in the id, so no row is lost or
 * repeated between two pages.
 */
@RestController
class ListController {

  record Paged<T>(int page, int size, long total, List<T> items) {}

  record Problem(String place, String problem) {}

  private final JdbcTemplate jdbc;

  ListController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/imports", produces = "application/json")
  Paged<MonthController.Upload> imports(
      @Parameter(schema = @Schema(type = "integer", minimum = "0", defaultValue = "0"))
          @RequestParam(name = "page", required = false)
          String pageNumber,
      @Parameter(
              schema =
                  @Schema(type = "integer", minimum = "1", maximum = "200", defaultValue = "50"))
          @RequestParam(name = "size", required = false)
          String pageSize) {
    int page = Months.page(pageNumber);
    int size = Months.size(pageSize);
    long total = jdbc.queryForObject("SELECT count(*) FROM file_import", Long.class);
    List<MonthController.Upload> items =
        jdbc.query(
            "SELECT " + MonthController.UPLOAD_COLUMNS + " ORDER BY f.id DESC LIMIT ? OFFSET ?",
            MonthController::upload,
            size,
            (long) page * size);
    return new Paged<>(page, size, total, items);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/imports/{id}/problems", produces = "application/json")
  Paged<Problem> problems(
      @PathVariable long id,
      @Parameter(schema = @Schema(type = "integer", minimum = "0", defaultValue = "0"))
          @RequestParam(name = "page", required = false)
          String pageNumber,
      @Parameter(
              schema =
                  @Schema(type = "integer", minimum = "1", maximum = "200", defaultValue = "50"))
          @RequestParam(name = "size", required = false)
          String pageSize) {
    int page = Months.page(pageNumber);
    int size = Months.size(pageSize);
    if (id < 1) {
      throw Months.bad();
    }
    Boolean exists =
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM file_import WHERE id = ?)", Boolean.class, id);
    if (!Boolean.TRUE.equals(exists)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    long total =
        jdbc.queryForObject(
            "SELECT count(*) FROM import_problem WHERE import_id = ?", Long.class, id);
    List<Problem> items =
        jdbc.query(
            "SELECT place, problem FROM import_problem WHERE import_id = ?"
                + " ORDER BY id LIMIT ? OFFSET ?",
            (rs, n) -> new Problem(rs.getString("place"), rs.getString("problem")),
            id,
            size,
            (long) page * size);
    return new Paged<>(page, size, total, items);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/unrecorded-invoices", produces = "application/json")
  Paged<Invoices.Invoice> unrecordedInvoices(
      @RequestParam(required = false) String supplier,
      @RequestParam(required = false) String search,
      @Parameter(schema = @Schema(type = "integer", minimum = "0", defaultValue = "0"))
          @RequestParam(name = "page", required = false)
          String pageNumber,
      @Parameter(
              schema =
                  @Schema(type = "integer", minimum = "1", maximum = "200", defaultValue = "50"))
          @RequestParam(name = "size", required = false)
          String pageSize) {
    String tin = Months.tin(supplier);
    String text = Months.search(search);
    int page = Months.page(pageNumber);
    int size = Months.size(pageSize);

    StringBuilder from =
        new StringBuilder(
            " FROM unrecorded_invoice u JOIN supplier_invoice i ON i.id = u.invoice_id"
                + " JOIN supplier s ON s.tin = i.supplier_tin WHERE true");
    List<Object> values = new ArrayList<>();
    if (tin != null) {
      from.append(" AND i.supplier_tin = ?");
      values.add(tin);
    }
    if (text != null) {
      // strpos has no wildcards, so a % or _ typed by the user is only a character.
      from.append(" AND strpos(upper(i.number), upper(?)) > 0");
      values.add(text);
    }
    long total = jdbc.queryForObject("SELECT count(*)" + from, Long.class, values.toArray());
    values.add(size);
    values.add((long) page * size);
    List<Long> ids =
        jdbc.queryForList(
            "SELECT i.id"
                + from
                + " ORDER BY s.name COLLATE \"C\", i.number COLLATE \"C\", i.id LIMIT ? OFFSET ?",
            Long.class,
            values.toArray());
    return new Paged<>(page, size, total, Invoices.byIds(jdbc, ids));
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/waiting-credit-notes", produces = "application/json")
  Paged<Invoices.CreditNote> waitingCreditNotes(
      @Parameter(schema = @Schema(type = "integer", minimum = "0", defaultValue = "0"))
          @RequestParam(name = "page", required = false)
          String pageNumber,
      @Parameter(
              schema =
                  @Schema(type = "integer", minimum = "1", maximum = "200", defaultValue = "50"))
          @RequestParam(name = "size", required = false)
          String pageSize) {
    int page = Months.page(pageNumber);
    int size = Months.size(pageSize);
    String waiting =
        " FROM credit_note c JOIN supplier s ON s.tin = c.supplier_tin WHERE NOT EXISTS"
            + " (SELECT 1 FROM supplier_invoice i WHERE i.supplier_tin = c.supplier_tin"
            + " AND i.number = c.invoice_number)";
    long total = jdbc.queryForObject("SELECT count(*)" + waiting, Long.class);
    List<Invoices.CreditNote> items =
        jdbc.query(
            "SELECT c.supplier_tin, s.name, c.number, c.invoice_number, c.issue_date, c.net, c.vat"
                + waiting
                + " ORDER BY s.name COLLATE \"C\", c.number COLLATE \"C\", c.id LIMIT ? OFFSET ?",
            (rs, n) ->
                new Invoices.CreditNote(
                    rs.getString("supplier_tin"),
                    rs.getString("name"),
                    rs.getString("number"),
                    rs.getString("invoice_number"),
                    rs.getObject("issue_date", LocalDate.class),
                    Amounts.text(rs.getBigDecimal("net")),
                    Amounts.text(rs.getBigDecimal("vat"))),
            size,
            (long) page * size);
    return new Paged<>(page, size, total, items);
  }
}
