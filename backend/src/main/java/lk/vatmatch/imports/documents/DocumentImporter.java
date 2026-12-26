package lk.vatmatch.imports.documents;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import lk.vatmatch.common.DemoCapacity;
import lk.vatmatch.common.SignedIn;
import lk.vatmatch.history.Action;
import lk.vatmatch.history.History;
import lk.vatmatch.history.HistoryDetails;
import lk.vatmatch.imports.ImportKind;
import lk.vatmatch.imports.UploadLimits;
import lk.vatmatch.imports.purchases.ImportSummary;
import lk.vatmatch.runs.Rematch;
import lk.vatmatch.runs.Runs;
import lk.vatmatch.runs.Snapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Steps 2 to 8 of docs/design.md "Importing, step by step", for supplier documents. The upload is
 * read and checked before this class is called, so no transaction is open while a slow client sends
 * its bytes. The whole of {@link #save} is one transaction.
 *
 * <p>The refusal event is not written here, because it needs a transaction of its own after this
 * one has ended.
 */
@Service
public class DocumentImporter {

  private final JdbcTemplate jdbc;
  private final Runs runs;
  private final Rematch rematch;
  private final History history;
  private final SignedIn signedIn;
  private final DocumentWriter writer;
  private final UploadLimits limits;
  private final DemoCapacity capacity;

  DocumentImporter(
      JdbcTemplate jdbc,
      Runs runs,
      Rematch rematch,
      History history,
      SignedIn signedIn,
      DocumentWriter writer,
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

  @Transactional
  public ImportSummary save(String fileName, DocumentUpload upload) {
    // The lock comes before the first read of saved rows, so two uploads of the same document
    // cannot both see it as new.
    int current = runs.lockCompany();
    // Nothing is judged before this, so a refused import has no event (T21).
    capacity.requireRoomForAnEvent();

    DocumentPlan plan = DocumentPlan.of(upload, writer.existing(upload.documents()));
    limits.checkDocuments(plan.added().size());
    limits.checkUploads(plan.rejected().size());
    writer.saveSupplierNames(plan.supplierNames());

    // Only a new document can change a result. Without one, no run starts and an approver's open
    // list stays valid.
    boolean addsDocuments = !plan.added().isEmpty();
    int run = addsDocuments ? current + 1 : current;
    String user = signedIn.require().username();
    long importId = saveImport(fileName, run, plan, user);
    OffsetDateTime at =
        jdbc.queryForObject(
            "SELECT imported_at FROM file_import WHERE id = ?", OffsetDateTime.class, importId);

    if (addsDocuments) {
      Snapshot before = rematch.snapshot();
      writer.addInvoices(importId, of(plan, DocumentType.INVOICE));
      writer.addCreditNotes(importId, of(plan, DocumentType.CREDIT_NOTE));
      rematch.matchAgain(before, run, importId);
      runs.setCurrentRun(run);
    }

    List<HistoryDetails.ResultCount> counts = new ArrayList<>();
    runs.resultCounts()
        .forEach((result, n) ->
            counts.add(new HistoryDetails.ResultCount(HistoryDetails.Result.valueOf(result), n)));
    history.record(
        Action.DOCUMENTS_IMPORTED,
        new HistoryDetails(
            importId,
            null,
            fileName,
            run,
            plan.added().size(),
            0,
            0,
            plan.repeated(),
            plan.rejected().size(),
            plan.creditNotes(),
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
        ImportKind.SUPPLIER_DOCUMENTS,
        null,
        fileName,
        run,
        plan.added().size(),
        0,
        0,
        plan.repeated(),
        plan.rejected().size(),
        0,
        user,
        at);
  }

  private static List<SupplierDocument> of(DocumentPlan plan, DocumentType type) {
    return plan.added().stream().filter(d -> d.type() == type).toList();
  }

  private long saveImport(String fileName, int run, DocumentPlan plan, String user) {
    // The foreign key to app_user checks that the importer is a preparer.
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO file_import (id, kind, file_name, run_number, added, changed, removed,
                                     repeated, rejected, outside_month, imported_by)
            VALUES (nextval('file_import_seq'), 'SUPPLIER_DOCUMENTS', ?, ?, ?, 0, 0, ?, ?, 0,
                    (SELECT id FROM app_user WHERE username = ?))
            RETURNING id
            """,
            Long.class,
            fileName,
            run,
            plan.added().size(),
            plan.repeated(),
            plan.rejected().size(),
            user);
    jdbc.batchUpdate(
        "INSERT INTO import_problem (id, import_id, place, problem)"
            + " VALUES (nextval('import_problem_seq'), ?, ?, ?)",
        plan.rejected(),
        1_000,
        (ps, problem) -> {
          ps.setLong(1, id);
          ps.setString(2, problem.fileName());
          ps.setString(3, problem.problem());
        });
    return id;
  }
}
