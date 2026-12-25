# Approving records in bulk

## The problem

The approver opens a list of 5,000 matched records and clicks Approve. In the minute between, the preparer may import a credit note that changes one of them, a colleague may approve some of them, or the browser may send the click twice. The approval must be all or nothing, must never approve something the approver did not see, and a repeated click must not approve anything twice.

## The idea

| Danger | Protection | Where |
|---|---|---|
| Two writers at once | One row lock on `company`, taken first | `Approvals.lockCompany` |
| Changed after the list was opened | `match_result.changed_in_run` against `viewedRun` | `Approvals.cannotBeApproved` |
| Repeated click | Unique `request_key` and a hash of user, run and ids | `Approvals.find`, `hash` |
| Something half saved | One transaction, and a count check | `Approvals.save` |
| A wrong pair approved | Foreign key from `approval_item` to a matched pair | `schema.sql` |

The lock comes before every read, so the reads see what the writer before us committed. The isolation level stays READ COMMITTED, because REPEATABLE READ would keep showing the data from before the wait (decisions.md, section 2).

## Walk through the code

1. `ApprovalController.approve` (ApprovalController.java:60) checks the request itself and holds no transaction. It turns a refusal into the answer and writes the history event afterwards.
2. `Approvals.approve` (Approvals.java:51) is the one transaction. Because the controller calls it on another bean, Spring's proxy really starts it.
3. `Approvals.lockCompany` (Approvals.java:122) waits at most `vatmatch.lock-wait` and turns SQL state 55P03 into `ApprovalBusyException`, which `ApprovalBusyHandler` answers with 503 and Retry-After.
4. `Approvals.cannotBeApproved` (Approvals.java:168) lists every selected record that is removed, already approved, changed or not matched.
5. `Approvals.save` (Approvals.java:197) inserts the records with the supplier's amounts (`vat_left`, not the company's VAT) and throws if the count differs from the selection.

## What could go wrong

A beginner reads the selected records first and takes the lock afterwards, or puts `@Transactional` on the controller, so the refusal event is written inside the transaction that is undone. `ApprovalIT.takesTheCompanyLockBeforeReadingWhatIsSaved` and `seesAChangeThatWasCommittedWhileItWaitedForTheLock` hold the lock from a second connection and fail if the lock moves later. `refusesTheWholeRequestWhenOneRecordChanged` checks that nothing is saved and the refusal is in the history.

## What was not chosen

A version number on every record would need 5,000 versions in the request and 5,000 updates. SERIALIZABLE needs a retry loop. Both are better when the writers do not share one company row.

## Five questions an interviewer could ask

1. Why does the replay of a key not check the records again? The first answer is the truth. A retry after a lost answer must show it, even if a later import changed the records.
2. What if two approvals with the same key arrive at the same moment? The lock makes them take turns, so the second finds the first. This only works because the key is looked up after the lock (`answersADoubleClickWithTheFirstAnswerWhenBothRequestsWaitForTheLock`). The unique column is the last defence.
3. What if the preparer imports while the approval waits? The approval wakes up after the import commits, sees the higher `changed_in_run`, and answers 409 with the record.
4. Why is the refusal event written after the transaction? A rolled back event would be lost, and a second connection inside the transaction would wait for its own lock.
5. What if the approver's list shows 5,000 records and one is removed? The answer is 409 with `REMOVED` and nothing is approved.

## Try it yourself

In `Approvals.approve`, call `cannotBeApproved` before `lockCompany` and keep its result. The two lock tests in `ApprovalIT` fail. Undo it with `git restore backend/src/main/java/lk/vatmatch/approvals/Approvals.java`.
