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
- Hibernate runs inserts before deletes, so the rule above would fail. That is why the SQL is written by hand, and `letsAnInvoiceMoveFromOneRecordToAnotherInOneImport` checks it.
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
