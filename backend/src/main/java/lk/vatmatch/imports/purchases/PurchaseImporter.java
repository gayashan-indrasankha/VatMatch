package lk.vatmatch.imports.purchases;

import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import lk.vatmatch.common.DemoCapacity;
import lk.vatmatch.common.SignedIn;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.History;
import lk.vatmatch.history.HistoryDetails;
import lk.vatmatch.imports.UploadLimits;
import lk.vatmatch.runs.Rematch;
import lk.vatmatch.runs.Runs;
import lk.vatmatch.runs.Snapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Steps 2 to 8 of docs/design.md "Importing, step by step". The file is read and checked before
 * this class is called, so no transaction is open while a slow client sends its bytes. The whole of
 * {@link #save} is one transaction: it all happens, or none of it.
 *
 * <p>The refusal event is not written here. It needs a transaction of its own, after this one has
 * ended, and a call inside this class would join the one that is rolled back.
 */
@Service
public class PurchaseImporter {

  static final int EXAMPLES = 20;

  private final JdbcTemplate jdbc;
  private final Runs runs;
  private final Rematch rematch;
  private final History history;
  private final SignedIn signedIn;
  private final PurchaseWriter writer;
  private final UploadLimits limits;
  private final DemoCapacity capacity;

  PurchaseImporter(
      JdbcTemplate jdbc,
      Runs runs,
      Rematch rematch,
      History history,
      SignedIn signedIn,
      PurchaseWriter writer,
      UploadLimits limits,
      DemoCapacity capacity) {
    this.jdbc = jdbc;
    this.runs = runs;
    this.rematch = rematch;
    this.history = history;
    this.signedIn = signedIn;
    this.writer = writer;
    this.limits = limits;
    this.capacity = capacity;
  }

  /**
   * @param confirmedRemovals what the preparer agreed to remove, or null. Needed only when the file
   *     would remove records
   * @throws RemovalsNotConfirmed when it would remove records and the number is not the same
   */
  @Transactional
  public ImportSummary save(
      YearMonth month, String fileName, PurchaseFile file, Integer confirmedRemovals) {
    int current = runs.lockCompany();
    // Nothing is judged before this, so a refused import has no event (T21).
    capacity.requireRoomForAnEvent();

    List<String> refs = file.rows().stream().map(PurchaseRow::recordRef).toList();
    ImportPlan plan = ImportPlan.of(month, file, writer.existing(month, refs));
    int removals = plan.removals().size();
    if (removals > 0 && (confirmedRemovals == null || confirmedRemovals != removals)) {
      throw new RemovalsNotConfirmed(
          removals, plan.removals().subList(0, Math.min(removals, EXAMPLES)));
    }

    limits.checkPurchases(removals, plan.added().size());
    limits.checkUploads(plan.rejected().size());
    writer.saveSupplierNames(plan.supplierNames());

    // An upload that changes no record starts no run, so an approver's open list stays valid.
    boolean changesRecords = !plan.changesNothing();
    int run = changesRecords ? current + 1 : current;
    String user = signedIn.require().username();
    long importId = saveImport(month, fileName, run, plan, user);
    OffsetDateTime at = importedAt(importId);

    if (changesRecords) {
      Snapshot before = rematch.snapshot();
      writer.remove(plan.removals());
      writer.change(importId, plan.changed());
      writer.add(month, importId, plan.added());
      rematch.matchAgain(before, run, importId);
      runs.setCurrentRun(run);
    }

    List<HistoryDetails.ResultCount> counts = new ArrayList<>();
    runs.resultCounts()
        .forEach((result, n) ->
            counts.add(new HistoryDetails.ResultCount(HistoryDetails.Result.valueOf(result), n)));
    history.record(
        Action.PURCHASES_IMPORTED,
        new HistoryDetails(
            importId,
            month.toString(),
            fileName,
            run,
            plan.added().size(),
            plan.changed().size(),
            removals,
            plan.repeated(),
            plan.rejected().size(),
            null,
            counts,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null));

    return new ImportSummary(
        importId,
        lk.vatmatch.imports.ImportKind.PURCHASES,
        month.toString(),
        fileName,
        run,
        plan.added().size(),
        plan.changed().size(),
        removals,
        plan.repeated(),
        plan.rejected().size(),
        plan.outsideMonth(),
        user,
        at);
  }

  private long saveImport(YearMonth month, String fileName, int run, ImportPlan plan, String user) {
    // The foreign key to app_user checks that the importer is a preparer.
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO file_import (id, kind, claim_month, file_name, run_number, added, changed,
                                     removed, repeated, rejected, outside_month, imported_by)
            VALUES (nextval('file_import_seq'), 'PURCHASES', ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    (SELECT id FROM app_user WHERE username = ?))
            RETURNING id
            """,
            Long.class,
            month.atDay(1),
            fileName,
            run,
            plan.added().size(),
            plan.changed().size(),
            plan.removals().size(),
            plan.repeated(),
            plan.rejected().size(),
            plan.outsideMonth(),
            user);
    jdbc.batchUpdate(
        "INSERT INTO import_problem (id, import_id, place, problem)"
            + " VALUES (nextval('import_problem_seq'), ?, ?, ?)",
        plan.rejected(),
        1_000,
        (ps, problem) -> {
          ps.setLong(1, id);
          ps.setString(2, problem.place());
          ps.setString(3, problem.problem());
        });
    return id;
  }

  private OffsetDateTime importedAt(long importId) {
    return jdbc.queryForObject(
        "SELECT imported_at FROM file_import WHERE id = ?", OffsetDateTime.class, importId);
  }
}
