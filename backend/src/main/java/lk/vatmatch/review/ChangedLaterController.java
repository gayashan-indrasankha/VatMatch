package lk.vatmatch.review;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.sql.Date;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/approvals/changed-later (R16). A record is listed when its approved net or VAT differs
 * from what is left on the invoice now, which is the rule of the overview and of the record screen.
 * Nothing is written: a credit note after an approval leaves the approval as it was.
 */
@RestController
class ChangedLaterController {

  record ChangedLater(
      long recordId,
      String recordRef,
      String month,
      String supplierName,
      String invoiceNumber,
      String approvedNet,
      String approvedVat,
      String netLeft,
      String vatLeft,
      OffsetDateTime approvedAt) {}

  private final JdbcTemplate jdbc;

  ChangedLaterController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/approvals/changed-later", produces = "application/json")
  ListController.Paged<ChangedLater> changedLater(
      @RequestParam(name = "month", required = false) String month,
      @Parameter(schema = @Schema(type = "integer", minimum = "0", defaultValue = "0"))
          @RequestParam(name = "page", required = false)
          String pageNumber,
      @Parameter(
              schema =
                  @Schema(type = "integer", minimum = "1", maximum = "200", defaultValue = "50"))
          @RequestParam(name = "size", required = false)
          String pageSize) {
    Date first = month == null ? null : Date.valueOf(Months.first(month));
    int page = Months.page(pageNumber);
    int size = Months.size(pageSize);

    String from =
        " FROM approval_item ai JOIN approval a ON a.id = ai.approval_id"
            + " JOIN purchase p ON p.id = ai.purchase_id JOIN supplier s ON s.tin = p.supplier_tin"
            + " JOIN invoice_balance b ON b.invoice_id = ai.invoice_id"
            + " WHERE (ai.net <> b.net_left OR ai.vat <> b.vat_left)";
    List<Object> values = new ArrayList<>();
    if (first != null) {
      from += " AND p.claim_month = ?";
      values.add(first);
    }
    long total = jdbc.queryForObject("SELECT count(*)" + from, Long.class, values.toArray());
    values.add(size);
    values.add((long) page * size);
    List<ChangedLater> items =
        jdbc.query(
            "SELECT p.id, p.record_ref, p.claim_month, s.name, p.invoice_number, ai.net, ai.vat,"
                + " b.net_left, b.vat_left, a.approved_at"
                + from
                + " ORDER BY a.approved_at DESC, p.id LIMIT ? OFFSET ?",
            (rs, n) ->
                new ChangedLater(
                    rs.getLong("id"),
                    rs.getString("record_ref"),
                    Months.text(rs.getObject("claim_month", java.time.LocalDate.class)),
                    rs.getString("name"),
                    rs.getString("invoice_number"),
                    Amounts.text(rs.getBigDecimal("net")),
                    Amounts.text(rs.getBigDecimal("vat")),
                    Amounts.text(rs.getBigDecimal("net_left")),
                    Amounts.text(rs.getBigDecimal("vat_left")),
                    rs.getObject("approved_at", OffsetDateTime.class)),
            values.toArray());
    return new ListController.Paged<>(page, size, total, items);
  }
}
