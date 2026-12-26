package lk.vatmatch.approvals;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.EventLimit;
import lk.vatmatch.history.History;
import lk.vatmatch.history.HistoryDetails;
import lk.vatmatch.history.HistoryDetails.Problem;
import lk.vatmatch.history.HistoryDetails.RefusedRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The approval of docs/design.md "Approving, step by step". One transaction at READ COMMITTED: lock
 * first, read afterwards. A refusal is an exception, so the transaction is undone.
 */
@Service
class Approvals {

  private static final String LOCK_NOT_AVAILABLE = "55P03";
  private static final int RETRY_AFTER_SECONDS = 10;

  /** The answer, and whether this call saved it (201) or found it from an earlier call (200). */
  record Outcome(SavedApproval approval, boolean created) {}

  private final JdbcTemplate jdbc;
  private final History history;
  private final Duration lockWait;
  private final EventLimit capacity;

  Approvals(
      JdbcTemplate jdbc,
      History history,
      EventLimit capacity,
      @Value("${vatmatch.lock-wait:10s}") Duration lockWait) {
    this.jdbc = jdbc;
    this.history = history;
    this.lockWait = lockWait;
    this.capacity = capacity;
  }

  @Transactional
  Outcome approve(String username, UUID key, int viewedRun, List<Long> recordIds) {
    // The lock comes before every read of saved rows, even the one for the user.
    int currentRun = lockCompany();
    long userId =
        jdbc.queryForObject("SELECT id FROM app_user WHERE username = ?", Long.class, username);
    List<Long> ids = recordIds.stream().sorted().toList();
    String hash = hash(userId, viewedRun, ids);

    Saved earlier = find(key);
    if (earlier != null && earlier.hash().equals(hash)) {
      // The same request again gets its first answer, whatever the limits are.
      return new Outcome(earlier.approval(), false);
    }
    // Everything else writes an event or is refused with one, so the demo's limit comes first,
    // under the lock, so two requests at the limit cannot both pass.
    capacity.requireRoom();
    if (earlier != null) {
      throw new ApprovalRefused(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "KEY_REUSED",
          "This key was already used for a different approval. Start a new approval.",
          currentRun,
          List.of());
    }
    if (viewedRun > currentRun) {
      throw new ApprovalRefused(
          HttpStatus.BAD_REQUEST,
          "INVALID_REQUEST",
          "The run " + viewedRun + " does not exist yet. Reload the list and try again.",
          currentRun,
          List.of());
    }

    List<RefusedRecord> refused = cannotBeApproved(ids, viewedRun);
    if (!refused.isEmpty()) {
      throw new ApprovalRefused(
          HttpStatus.CONFLICT,
          "RECORDS_CHANGED",
          "Nothing was approved. "
              + refused.size()
              + (refused.size() == 1 ? " record" : " records")
              + " changed or can no longer be approved. Reload the list and look at them.",
          currentRun,
          refused);
    }

    SavedApproval approval = save(key, hash, userId, username, viewedRun, ids);
    history.record(
        Action.APPROVED,
        new HistoryDetails(
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            approval.id(),
            viewedRun,
            approval.records(),
            approval.net(),
            approval.vat(),
            null,
            null));
    return new Outcome(approval, true);
  }

  /** Waits at most the configured time. The wait is set for this transaction only. */
  private int lockCompany() {
    jdbc.execute("SET LOCAL lock_timeout = '" + lockWait.toMillis() + "ms'");
    try {
      Integer run =
          jdbc.queryForObject(
              "SELECT current_run FROM company WHERE id = 1 FOR UPDATE", Integer.class);
      return run == null ? 0 : run;
    } catch (DataAccessException e) {
      if (e.getRootCause() instanceof SQLException sql
          && LOCK_NOT_AVAILABLE.equals(sql.getSQLState())) {
        throw new ApprovalBusyException(RETRY_AFTER_SECONDS);
      }
      throw e;
    }
  }

  private record Saved(String hash, SavedApproval approval) {}

  private Saved find(UUID key) {
    List<Saved> found =
        jdbc.query(
            """
            SELECT a.id, a.request_hash, a.viewed_run, u.username, a.approved_at,
                   count(i.purchase_id) AS records,
                   coalesce(sum(i.net), 0) AS net, coalesce(sum(i.vat), 0) AS vat
            FROM approval a
            JOIN app_user u ON u.id = a.approved_by
            LEFT JOIN approval_item i ON i.approval_id = a.id
            WHERE a.request_key = ?
            GROUP BY a.id, u.username
            """,
            (rs, row) ->
                new Saved(
                    rs.getString("request_hash"),
                    new SavedApproval(
                        rs.getLong("id"),
                        rs.getInt("records"),
                        money(rs.getBigDecimal("net")),
                        money(rs.getBigDecimal("vat")),
                        rs.getInt("viewed_run"),
                        rs.getString("username"),
                        rs.getObject("approved_at", OffsetDateTime.class))),
            key);
    return found.isEmpty() ? null : found.get(0);
  }

  private List<RefusedRecord> cannotBeApproved(List<Long> ids, int viewedRun) {
    return jdbc.query(
        """
        SELECT s.id AS purchase_id, p.record_ref,
               CASE WHEN p.id IS NULL THEN 'REMOVED'
                    WHEN a.purchase_id IS NOT NULL THEN 'ALREADY_APPROVED'
                    WHEN m.changed_in_run > ? THEN 'CHANGED'
                    ELSE 'NOT_MATCHED' END AS problem
        FROM unnest(?::bigint[]) AS s(id)
        LEFT JOIN purchase p ON p.id = s.id
        LEFT JOIN match_result m ON m.purchase_id = s.id
        LEFT JOIN approval_item a ON a.purchase_id = s.id
        WHERE a.purchase_id IS NOT NULL
           OR m.result IS DISTINCT FROM 'MATCHED'
           OR m.changed_in_run > ?
        ORDER BY s.id
        """,
        ps -> {
          ps.setInt(1, viewedRun);
          ps.setArray(2, ps.getConnection().createArrayOf("bigint", ids.toArray()));
          ps.setInt(3, viewedRun);
        },
        (rs, row) ->
            new RefusedRecord(
                rs.getLong("purchase_id"),
                rs.getString("record_ref"),
                Problem.valueOf(rs.getString("problem"))));
  }

  private SavedApproval save(
      UUID key, String hash, long userId, String username, int viewedRun, List<Long> ids) {
    record Header(long id, OffsetDateTime at) {}
    Header header =
        jdbc.queryForObject(
            "INSERT INTO approval (id, request_key, request_hash, viewed_run, approved_by)"
                + " VALUES (nextval('approval_seq'), ?, ?, ?, ?) RETURNING id, approved_at",
            (rs, row) ->
                new Header(rs.getLong("id"), rs.getObject("approved_at", OffsetDateTime.class)),
            key,
            hash,
            viewedRun,
            userId);
    // The amounts are the supplier's, after credit notes: what the list showed as VAT to claim.
    record Totals(int records, BigDecimal net, BigDecimal vat) {}
    Totals totals =
        jdbc.query(
            """
            WITH saved AS (
              INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)
              SELECT purchase_id, invoice_id, ?, net_left, vat_left
              FROM match_result
              WHERE purchase_id = ANY(?::bigint[]) AND result = 'MATCHED' AND changed_in_run <= ?
              RETURNING net, vat)
            SELECT count(*) AS records, coalesce(sum(net), 0) AS net, coalesce(sum(vat), 0) AS vat
            FROM saved
            """,
            ps -> {
              ps.setLong(1, header.id());
              ps.setArray(2, ps.getConnection().createArrayOf("bigint", ids.toArray()));
              ps.setInt(3, viewedRun);
            },
            rs -> {
              rs.next();
              return new Totals(
                  rs.getInt("records"), rs.getBigDecimal("net"), rs.getBigDecimal("vat"));
            });
    if (totals.records() != ids.size()) {
      // Cannot happen after the check above. If it does, nothing may stay saved.
      throw new IllegalStateException(
          "Saved " + totals.records() + " of " + ids.size() + " selected records");
    }
    return new SavedApproval(
        header.id(),
        totals.records(),
        money(totals.net()),
        money(totals.vat()),
        viewedRun,
        username,
        header.at());
  }

  private static String money(BigDecimal value) {
    return value.setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString();
  }

  /** The same user, run and ids give the same text, in whatever order the ids came. */
  private static String hash(long userId, int viewedRun, List<Long> sortedIds) {
    String text =
        userId
            + "|"
            + viewedRun
            + "|"
            + sortedIds.stream().map(String::valueOf).collect(Collectors.joining(","));
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
