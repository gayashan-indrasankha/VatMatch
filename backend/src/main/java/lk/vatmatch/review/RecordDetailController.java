package lk.vatmatch.review;

import java.time.LocalDate;
import java.time.OffsetDateTime;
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
import tools.jackson.databind.json.JsonMapper;

/** GET /api/records/{id} and /api/record-history: one record, and what is known about it (R22). */
@RestController
class RecordDetailController {

  record Note(
      Decision decision,
      String note,
      String writtenBy,
      OffsetDateTime writtenAt,
      boolean resultChangedSince) {}

  /** A record with its result at one moment, as record_change keeps it as JSON. */
  record Version(
      String supplierTin,
      String invoiceNumber,
      LocalDate invoiceDate,
      String net,
      String vat,
      Result result,
      Reason reason,
      Difference difference,
      String matchedNumber,
      String netLeft,
      String vatLeft) {}

  record Change(
      int run,
      ChangeKind kind,
      Version before,
      Version after,
      String fileName,
      String by,
      OffsetDateTime at) {}

  record Approval(
      String approvedBy, OffsetDateTime approvedAt, String net, String vat, boolean changedLater) {}

  record Detail(
      int run,
      RecordController.Row record,
      Invoices.Invoice invoice,
      List<Invoices.Invoice> couldBe,
      int couldBeCount,
      String usedBy,
      Approval approval,
      List<Note> notes,
      List<Change> changes) {}

  record History(String recordRef, Long recordId, List<Note> notes, List<Change> changes) {}

  /** The first twenty, as docs/api.yaml says. match_candidate keeps no more than that anyway. */
  private static final int COULD_BE_SHOWN = 20;

  private final JdbcTemplate jdbc;
  private final JsonMapper json;

  RecordDetailController(JdbcTemplate jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  /** The run first, then everything else from the same snapshot, so a screen is never newer. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/records/{id}", produces = "application/json")
  Detail record(@PathVariable long id) {
    if (id < 1) {
      throw Months.bad();
    }
    int run = jdbc.queryForObject("SELECT current_run FROM company WHERE id = 1", Integer.class);
    List<RecordController.Row> rows =
        jdbc.query(
            "SELECT " + RecordController.ROW_COLUMNS + RecordController.FROM + " WHERE p.id = ?",
            RecordController::row,
            id);
    if (rows.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    RecordController.Row row = rows.get(0);

    Long invoiceId =
        jdbc.queryForObject(
            "SELECT invoice_id FROM match_result WHERE purchase_id = ?", Long.class, id);
    Invoices.Invoice invoice =
        invoiceId == null ? null : Invoices.byIds(jdbc, List.of(invoiceId)).get(0);

    int couldBeCount =
        jdbc.queryForObject(
            "SELECT could_be FROM match_result WHERE purchase_id = ?", Integer.class, id);
    List<Long> candidates =
        jdbc.queryForList(
            "SELECT c.invoice_id FROM match_candidate c JOIN supplier_invoice i"
                + " ON i.id = c.invoice_id WHERE c.purchase_id = ?"
                + " ORDER BY i.number COLLATE \"C\", i.supplier_tin, i.id LIMIT ?",
            Long.class,
            id,
            COULD_BE_SHOWN);

    String usedBy = null;
    if (row.result() == Result.POSSIBLE_DUPLICATE && invoiceId != null) {
      List<String> users =
          jdbc.queryForList(
              "SELECT p.record_ref FROM match_result m JOIN purchase p ON p.id = m.purchase_id"
                  + " WHERE m.invoice_id = ? AND m.result = 'MATCHED' AND m.purchase_id <> ?",
              String.class,
              invoiceId,
              id);
      usedBy = users.isEmpty() ? null : users.get(0);
    }

    List<Approval> approvals =
        jdbc.query(
            "SELECT u.username, a.approved_at, ai.net, ai.vat,"
                + " (ai.net <> b.net_left OR ai.vat <> b.vat_left) AS changed_later"
                + " FROM approval_item ai JOIN approval a ON a.id = ai.approval_id"
                + " JOIN app_user u ON u.id = a.approved_by"
                + " JOIN invoice_balance b ON b.invoice_id = ai.invoice_id"
                + " WHERE ai.purchase_id = ?",
            (rs, n) ->
                new Approval(
                    rs.getString("username"),
                    rs.getObject("approved_at", OffsetDateTime.class),
                    Amounts.text(rs.getBigDecimal("net")),
                    Amounts.text(rs.getBigDecimal("vat")),
                    rs.getBoolean("changed_later")),
            id);

    return new Detail(
        run,
        row,
        invoice,
        Invoices.byIds(jdbc, candidates),
        couldBeCount,
        usedBy,
        approvals.isEmpty() ? null : approvals.get(0),
        notes(row.recordRef()),
        changes(row.recordRef()));
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  @GetMapping(value = "/api/record-history", produces = "application/json")
  History history(@RequestParam String recordRef) {
    if (recordRef.isEmpty() || recordRef.length() > 40 || recordRef.indexOf('\u0000') >= 0) {
      throw Months.bad();
    }
    List<Long> ids =
        jdbc.queryForList("SELECT id FROM purchase WHERE record_ref = ?", Long.class, recordRef);
    List<Note> notes = notes(recordRef);
    List<Change> changes = changes(recordRef);
    if (ids.isEmpty() && notes.isEmpty() && changes.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    return new History(recordRef, ids.isEmpty() ? null : ids.get(0), notes, changes);
  }

  /**
   * Newest first. A note is out of date (R21) when, at any point after its run, the result was not
   * the one it was written on, or the record was removed, even if it came back later. A new
   * difference, invoice or list of possible invoices with the same result is not a change of the
   * result. The result of the note's run is the "before" of the first change after that run.
   */
  private List<Note> notes(String recordRef) {
    return jdbc.query(
        "SELECT n.decision, n.note, u.username, n.written_at,"
            + " EXISTS (SELECT 1 FROM purchase p WHERE p.record_ref = n.record_ref) AS exists_now,"
            + " (SELECT bool_or(c.kind = 'REMOVED' OR c.after ->> 'result' <> first.result)"
            + "   FROM record_change c JOIN file_import f ON f.id = c.import_id"
            + "   CROSS JOIN LATERAL (SELECT c2.before ->> 'result' AS result"
            + "     FROM record_change c2 JOIN file_import f2 ON f2.id = c2.import_id"
            + "     WHERE c2.record_ref = n.record_ref AND f2.run_number > n.on_run"
            + "     ORDER BY f2.run_number, c2.id LIMIT 1) first"
            + "   WHERE c.record_ref = n.record_ref AND f.run_number > n.on_run) AS changed"
            + " FROM review_note n JOIN app_user u ON u.id = n.written_by"
            + " WHERE n.record_ref = ? ORDER BY n.id DESC",
        (rs, n) -> {
          boolean removed = !rs.getBoolean("exists_now");
          return new Note(
              Decision.valueOf(rs.getString("decision")),
              rs.getString("note"),
              rs.getString("username"),
              rs.getObject("written_at", OffsetDateTime.class),
              removed || rs.getBoolean("changed"));
        },
        recordRef);
  }

  private List<Change> changes(String recordRef) {
    List<Change> changes = new ArrayList<>();
    jdbc.query(
        "SELECT f.run_number, c.kind, c.before::text AS before, c.after::text AS after,"
            + " f.file_name, u.username, f.imported_at FROM record_change c"
            + " JOIN file_import f ON f.id = c.import_id JOIN app_user u ON u.id = f.imported_by"
            + " WHERE c.record_ref = ? ORDER BY f.id DESC, c.id DESC",
        rs -> {
          String after = rs.getString("after");
          changes.add(
              new Change(
                  rs.getInt("run_number"),
                  ChangeKind.valueOf(rs.getString("kind")),
                  json.readValue(rs.getString("before"), Version.class),
                  after == null ? null : json.readValue(after, Version.class),
                  rs.getString("file_name"),
                  rs.getString("username"),
                  rs.getObject("imported_at", OffsetDateTime.class)));
        },
        recordRef);
    return changes;
  }
}
