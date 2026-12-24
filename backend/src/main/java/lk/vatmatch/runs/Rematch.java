package lk.vatmatch.runs;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lk.vatmatch.matching.InvoiceLine;
import lk.vatmatch.matching.MatchOutcome;
import lk.vatmatch.matching.Matcher;
import lk.vatmatch.matching.Matching;
import lk.vatmatch.matching.PurchaseLine;
import lk.vatmatch.runs.Snapshot.Held;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Matches every unapproved record again and saves only the results that changed (design.md
 * "Importing, step by step", steps 6 and 7). It runs inside the transaction of the import, after
 * the company row is locked.
 */
@Service
public class Rematch {

  private static final int BATCH = 1_000;

  private final JdbcTemplate jdbc;
  private final JsonMapper json;

  Rematch(JdbcTemplate jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  /** Reads the unapproved records and their results, before an import changes the records. */
  @Transactional(propagation = Propagation.MANDATORY)
  public Snapshot snapshot() {
    Map<Long, Set<Long>> candidates = candidates();
    Map<String, Held> held = new HashMap<>();
    jdbc.query(
        """
        SELECT p.id, p.record_ref, p.supplier_tin, p.invoice_number, p.invoice_date, p.net, p.vat,
               r.result, r.reason, r.differs, r.invoice_id, i.number, r.net_left, r.vat_left, r.could_be
        FROM purchase p
        LEFT JOIN match_result r ON r.purchase_id = p.id
        LEFT JOIN supplier_invoice i ON i.id = r.invoice_id
        WHERE NOT EXISTS (SELECT 1 FROM approval_item a WHERE a.purchase_id = p.id)
        """,
        rs -> {
          long id = rs.getLong(1);
          String result = rs.getString(8);
          Version version =
              new Version(
                  rs.getString(3),
                  rs.getString(4),
                  rs.getString(5),
                  money(rs.getBigDecimal(6)),
                  money(rs.getBigDecimal(7)),
                  result,
                  rs.getString(9),
                  rs.getString(10),
                  rs.getString(12),
                  money(rs.getBigDecimal(13)),
                  money(rs.getBigDecimal(14)));
          ResultRow row = null;
          if (result != null) {
            long invoice = rs.getLong(11);
            row =
                new ResultRow(
                    result,
                    rs.getString(9),
                    rs.getString(10),
                    rs.wasNull() ? null : invoice,
                    money(rs.getBigDecimal(13)),
                    money(rs.getBigDecimal(14)),
                    rs.getInt(15),
                    candidates.getOrDefault(id, Set.of()));
          }
          held.put(rs.getString(2), new Held(id, version, row));
        });
    return new Snapshot(held);
  }

  /**
   * Matches all unapproved records, writes the results that differ from the snapshot with the new
   * run number, brings the list of unrecorded invoices up to date, and adds one record_change row
   * for each record whose version changed or that was removed.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void matchAgain(Snapshot before, int run, long importId) {
    List<PurchaseLine> purchases = purchases();
    Map<Long, InvoiceLine> invoices = invoices();
    Matching matching = Matcher.match(purchases, List.copyOf(invoices.values()));

    Map<Long, PurchaseLine> byId = new HashMap<>();
    purchases.forEach(p -> byId.put(p.id(), p));
    Map<Long, Held> heldById = new HashMap<>();
    before.byRef().values().forEach(h -> heldById.put(h.purchaseId(), h));

    List<Fresh> toWrite = new ArrayList<>();
    List<ChangeRow> changes = new ArrayList<>();
    for (MatchOutcome outcome : matching.outcomes()) {
      PurchaseLine line = byId.get(outcome.purchaseId());
      InvoiceLine invoice = outcome.invoiceId() == null ? null : invoices.get(outcome.invoiceId());
      ResultRow row = rowOf(outcome, invoice);
      Version after = versionOf(line, row, invoice);
      Held old = heldById.get(line.id());
      if (old == null) {
        toWrite.add(new Fresh(line.id(), row, outcome.couldBeIds()));
        continue;
      }
      boolean valuesChanged = !old.version().sameValues(after);
      if (valuesChanged || !row.equals(old.result())) {
        toWrite.add(new Fresh(line.id(), row, outcome.couldBeIds()));
      }
      if (old.result() != null && !old.version().equals(after)) {
        changes.add(
            new ChangeRow(
                line.recordRef(),
                valuesChanged ? "VALUES_CHANGED" : "RESULT_CHANGED",
                old.version(),
                after));
      }
    }
    for (var entry : before.byRef().entrySet()) {
      if (!byId.containsKey(entry.getValue().purchaseId()) && entry.getValue().result() != null) {
        changes.add(new ChangeRow(entry.getKey(), "REMOVED", entry.getValue().version(), null));
      }
    }

    // Delete first, then insert: the rule that an invoice has one match is checked row by row.
    deleteResults(toWrite.stream().map(Fresh::purchaseId).toList());
    insertResults(toWrite, run);
    updateUnrecorded(matching.unrecordedInvoiceIds());
    insertChanges(changes, importId);
  }

  private record Fresh(long purchaseId, ResultRow row, List<Long> candidates) {}

  private record ChangeRow(String recordRef, String kind, Version before, Version after) {}

  private ResultRow rowOf(MatchOutcome outcome, InvoiceLine invoice) {
    return new ResultRow(
        outcome.result().name(),
        outcome.reason().name(),
        outcome.difference() == null ? null : outcome.difference().name(),
        outcome.invoiceId(),
        invoice == null ? null : money(invoice.netLeft()),
        invoice == null ? null : money(invoice.vatLeft()),
        outcome.couldBe(),
        new HashSet<>(outcome.couldBeIds()));
  }

  private Version versionOf(PurchaseLine line, ResultRow row, InvoiceLine invoice) {
    return new Version(
        line.supplierTin(),
        line.invoiceNumber(),
        line.invoiceDate().toString(),
        money(line.net()),
        money(line.vat()),
        row.result(),
        row.reason(),
        row.differs(),
        invoice == null ? null : invoice.number(),
        row.netLeft(),
        row.vatLeft());
  }

  private static String money(BigDecimal value) {
    return value == null
        ? null
        : value.setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString();
  }

  private Map<Long, Set<Long>> candidates() {
    Map<Long, Set<Long>> result = new HashMap<>();
    jdbc.query(
        "SELECT purchase_id, invoice_id FROM match_candidate",
        rs -> {
          result.computeIfAbsent(rs.getLong(1), k -> new HashSet<>()).add(rs.getLong(2));
        });
    return result;
  }

  private List<PurchaseLine> purchases() {
    return jdbc.query(
        """
        SELECT p.id, p.record_ref, p.supplier_tin, p.invoice_number, p.invoice_date, p.net, p.vat
        FROM purchase p
        WHERE NOT EXISTS (SELECT 1 FROM approval_item a WHERE a.purchase_id = p.id)
        """,
        (rs, n) ->
            new PurchaseLine(
                rs.getLong(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getObject(5, LocalDate.class),
                rs.getBigDecimal(6),
                rs.getBigDecimal(7)));
  }

  private Map<Long, InvoiceLine> invoices() {
    Map<Long, InvoiceLine> result = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT b.invoice_id, b.supplier_tin, b.number, b.net, b.vat, b.net_left, b.vat_left,
               EXISTS (SELECT 1 FROM approval_item a WHERE a.invoice_id = b.invoice_id)
        FROM invoice_balance b
        """,
        rs -> {
          long id = rs.getLong(1);
          result.put(
              id,
              new InvoiceLine(
                  id,
                  rs.getString(2),
                  rs.getString(3),
                  rs.getBigDecimal(4),
                  rs.getBigDecimal(5),
                  rs.getBigDecimal(6),
                  rs.getBigDecimal(7),
                  rs.getBoolean(8)));
        });
    return result;
  }

  private void deleteResults(List<Long> purchaseIds) {
    if (purchaseIds.isEmpty()) {
      return;
    }
    // match_candidate goes with it, by ON DELETE CASCADE.
    jdbc.update(
        "DELETE FROM match_result WHERE purchase_id = ANY (?)",
        ps -> ps.setArray(1, ps.getConnection().createArrayOf("bigint", purchaseIds.toArray())));
  }

  private void insertResults(List<Fresh> fresh, int run) {
    jdbc.batchUpdate(
        """
        INSERT INTO match_result (purchase_id, result, reason, differs, invoice_id, net_left, vat_left,
                                  could_be, changed_in_run)
        VALUES (?, ?, ?, ?, ?, ?::numeric, ?::numeric, ?, ?)
        """,
        fresh,
        BATCH,
        (ps, f) -> {
          ps.setLong(1, f.purchaseId());
          ps.setString(2, f.row().result());
          ps.setString(3, f.row().reason());
          ps.setString(4, f.row().differs());
          ps.setObject(5, f.row().invoiceId());
          ps.setString(6, f.row().netLeft());
          ps.setString(7, f.row().vatLeft());
          ps.setInt(8, f.row().couldBe());
          ps.setInt(9, run);
        });
    List<long[]> pairs = new ArrayList<>();
    for (Fresh f : fresh) {
      for (Long invoice : f.candidates()) {
        pairs.add(new long[] {f.purchaseId(), invoice});
      }
    }
    jdbc.batchUpdate(
        "INSERT INTO match_candidate (purchase_id, invoice_id) VALUES (?, ?)",
        pairs,
        BATCH,
        (ps, pair) -> {
          ps.setLong(1, pair[0]);
          ps.setLong(2, pair[1]);
        });
  }

  private void updateUnrecorded(List<Long> now) {
    Set<Long> wanted = new HashSet<>(now);
    Set<Long> saved =
        new HashSet<>(jdbc.queryForList("SELECT invoice_id FROM unrecorded_invoice", Long.class));
    List<Long> gone = saved.stream().filter(id -> !wanted.contains(id)).toList();
    List<Long> added = wanted.stream().filter(id -> !saved.contains(id)).toList();
    jdbc.batchUpdate(
        "DELETE FROM unrecorded_invoice WHERE invoice_id = ?",
        gone,
        BATCH,
        (ps, id) -> ps.setLong(1, id));
    jdbc.batchUpdate(
        "INSERT INTO unrecorded_invoice (invoice_id) VALUES (?)",
        added,
        BATCH,
        (ps, id) -> ps.setLong(1, id));
  }

  private void insertChanges(List<ChangeRow> changes, long importId) {
    jdbc.batchUpdate(
        """
        INSERT INTO record_change (id, record_ref, import_id, kind, before, after)
        VALUES (nextval('record_change_seq'), ?, ?, ?, ?::jsonb, ?::jsonb)
        """,
        changes,
        BATCH,
        (ps, c) -> {
          ps.setString(1, c.recordRef());
          ps.setLong(2, importId);
          ps.setString(3, c.kind());
          ps.setString(4, json.writeValueAsString(c.before()));
          ps.setString(5, c.after() == null ? null : json.writeValueAsString(c.after()));
        });
  }
}
