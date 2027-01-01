# Importing purchase records: all or nothing

## The problem

A preparer uploads the October purchase file. It has 3,000 lines, and the matching of every record has to be redone, because one new record can take an invoice that another record had. If the server stops halfway, the month would show some new records with old results. Two people uploading at the same moment could also each see the old state and both write.

## The idea

```text
file -> read and check (no database) -> BEGIN
     -> lock the company row -> read what is saved -> plan (in memory)
     -> save names, import, problems -> change records -> match again (write only what changed)
     -> one history event -> COMMIT
refused file -> after the rollback -> one history event of its own
```

| Question | Answer | Where |
|---|---|---|
| What is read before the lock? | Only the file. Nothing from the database | `PurchaseUploadController` |
| What is read after the lock? | The saved records, the invoices, the old results | `PurchaseImporter`, `Rematch` |
| Who writes the refusal? | The controller, after the transaction has ended | `PurchaseUploadController` |
| How many uploads at once? | Two. The third gets 503 at once | `UploadGate` |

## Walk through the code

1. `PurchaseUploadController.java:56` takes a place from the gate before anything is read, so a crowd of uploads cannot fill the memory.
2. `PurchaseUploadController.java:68` reads and checks the whole file. A refused file stops here, and `refuse` (line 70) writes its event with a transaction of its own.
3. `Runs.java:43` and `Runs.java:47` set a wait of 10 seconds and take the lock on the `company` row. Everything after it reads a state that nobody else can change.
4. `PurchaseImporter.java:66` compares the plan with the number the preparer confirmed. A question is not a refusal, so it writes no event, and the exception rolls the transaction back before anything was saved.
5. `Rematch.java:138` deletes the changed results first and inserts the new ones after. `one_match_per_invoice` is checked row by row, so writing PV-2's result before deleting PV-1's would fail when PV-2 takes over an invoice.

## What could go wrong

- A beginner calls `history.recordRefusal` from inside the service. It joins the transaction that is rolled back, and the refusal is lost. `History` refuses to run there (`Propagation.NEVER`), and `savesNothingButTheRefusalWhenALaterStepFails` shows the event stays.
- If the new results were inserted first, the rule above would fail. That is why the old ones are deleted first, and `letsAnInvoiceMoveFromOneRecordToAnotherInOneImport` checks it.
- A first import of 5,000 records writes 5,000 "before" rows. `writesNoChangeRowForAFirstImportOf5000Records` stops it.
- An upload that is refused with 413 TOO_LARGE or 503 BUSY writes no IMPORT_REFUSED event, because nothing was wrong with the file, and the same file can be sent again. Only a file that was read and refused (FILE_REFUSED), or an import that failed (UNEXPECTED_ERROR), is history.
- A test that rolls back at the end never sees the constraints. These tests commit, and empty the tables at the start of the next test.

## What was not chosen

Locking only the rows that change would let two imports interleave their matching and give one invoice to two records. The one lock is simple and an import takes seconds. With many companies and long imports, a lock for each company would be the next step.

## Questions an interviewer could ask

1. Why is the file read before the transaction? So a slow client does not hold the lock, and a bad file never touches the database.
2. Why does the refusal event need its own transaction? Because the import's transaction is rolled back, and the event would go with it.
3. What if two preparers upload at the same moment? The second waits for the lock, up to 10 seconds, then gets 503 with `Retry-After`. The same file can be sent again.
4. What if the server stops after the records were written but before the results? The transaction is never committed, so PostgreSQL discards all of it.
5. What if the preparer uploads the same file twice? The plan finds nothing to change, so no run starts, and an approver's open list stays valid. Only the supplier names are saved.

## Try it yourself

In `Rematch.matchAgain`, move `insertResults` above `deleteResults`. `letsAnInvoiceMoveFromOneRecordToAnotherInOneImport` should fail with a duplicate key on `one_match_per_invoice`. Undo it with `git restore` of that one file.

# Supplier documents and credit notes

## The problem

A supplier sends an invoice for Rs 40,000 and later a credit note that takes Rs 5,000 off it. The credit note can reach VatMatch first, and a zip can hold the same invoice twice with two different dates. The result for each purchase record must be the same whatever the order of the files, and a document that was saved must never change.

## The idea

| Step | Where | What it decides |
|---|---|---|
| Read the file | `SupplierDocumentReader`, no transaction | Which files are good, and which contradict each other inside the upload |
| Lock the company row | `DocumentImporter.save` | Nobody else saves documents while this one compares |
| Compare with what is saved | `DocumentPlan` | New, repeated, or rejected |
| Save and match again | `DocumentWriter`, `Rematch` | Results follow the new `invoice_balance` |

A credit note holds the supplier and the invoice number as text, not a database id. The view `invoice_balance` adds them up, so a credit note that came first counts as soon as its invoice exists. No code runs when the invoice arrives, except the same matching as for every upload.

## Walk through the code

1. `DocumentUploadController.java:62` reads the upload with the company TIN, holds no transaction, and writes the refusal event after the import has ended.
2. `DocumentImporter.java:56` takes the company lock before `writer.existing` reads the saved documents. Read first, and two uploads of one invoice would both call it new.
3. `DocumentPlan.java:37` ignores a document that says the same as a saved one and rejects one that does not. Nothing is changed, so a saved invoice is never rewritten.
4. `DocumentImporter.java:63` starts a run only when a document is new. A repeated upload leaves the approver's open list valid.
5. `DocumentImporter.java:75` calls `Rematch` once for the invoices and credit notes together. It writes `net_left` and `vat_left` the way the view works them out, and one `record_change` row for each record whose result changed.

## What could go wrong

- Reading the saved documents before the lock. `takesTheCompanyLockBeforeReadingWhatIsSaved` holds the lock with an uncommitted invoice and fails when the lock is skipped, because the upload then waits for nothing.
- Keeping the first of two contradicting files makes the result depend on the order in the zip. `rejectsBothFilesWhenTwoFilesOfOneUploadContradictInEitherOrder` tries both orders.
- A credit note whose invoice is missing must not be lost or fail the upload. `keepsACreditNoteWhoseInvoiceNeverComesAndChangesNoResult` shows it is saved and changes nothing.

## What was not chosen

Updating a saved document when a better one arrives would be simpler for the user, but approvals already used its amounts. A correction needs a new document number, as in real life.

## Questions an interviewer could ask

1. Why is a credit note linked by number and not by id? So it can arrive before its invoice.
2. Why are both files rejected when two files contradict each other? Either could be right, and keeping one would depend on the order.
3. What if the same invoice is uploaded again with another date? It is rejected with a reason, and the saved one stays.
4. What if two preparers upload the same invoice at the same time? The second waits for the lock, then sees it as saved and counts it as repeated.
5. What if the database fails while the results are written? Invoices, credit notes, the import and the supplier names are rolled back together, and only the refusal event stays.

## Try it yourself

In `DocumentImporter.save`, replace `runs.lockCompany()` with `0`. `takesTheCompanyLockBeforeReadingWhatIsSaved` should fail with "The upload never waited for the company lock". Undo it with `git restore` of that one file.
