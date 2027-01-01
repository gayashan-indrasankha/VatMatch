# Findings of the review of the whole code base (VM-31)

Three reviewers read the code at commit 817e8c6 on 26 December 2026, one part each: files and matching; approvals, access and history; screens, demo and delivery. They ran one after another, because the PC had about 2.4 GB of free memory. A reviewer changes nothing, so the lead put their three tables together here, unchanged, under their parts.

They only read the code. No build, test, browser or Azure command was run, so every "how to repeat" step is not run unless it says otherwise. The finding 3.2 was also seen by Gayashan on staging.

## Summary

| Level | Count | Findings |
|---|---|---|
| High | 1 | 1.1 |
| Medium | 6 | 1.2, 1.3, 1.4, 2.1, 2.2, 3.1 |
| Low | 21 | 1.5 to 1.9, 2.3 to 2.6, 3.2 to 3.6, 3.8 to 3.14 |
| Question | 3 | 2.7, 3.7 and 3.15. The reviewers gave 3.7 and 3.15 the level Low as well |

The one High finding: a purchase file of about 320 KB, with 10,000 rows that share one `record_ref`, makes the server write a sentence for each row that lists all the other lines. That is about 590 MB of text, so the public server runs out of memory and stops (1.1). The lead read `PurchaseFileReader.java:167-177` and agrees.

## Who fixes what

| Task | Agent | Findings |
|---|---|---|
| VM-32 | backend-engineer | 1.1, 1.2 and 2.1, which must be fixed. 2.2 after the answer of Gayashan. 1.6 to 1.9, 2.3 to 2.5 and 3.13 where the fix is small |
| VM-63 | matching-engineer | 1.3, 1.4. The matching code belongs only to this agent |
| VM-61 | frontend-engineer | 3.2 to 3.6 |
| VM-62 | platform-engineer | 3.8 to 3.12, and 3.15 in the Dockerfile, so that the version can change before VM-34 and staging tests the image |
| VM-33 | lead | 3.14, the runbook. The table of accepted risks for every Medium finding that stays open |
| Gayashan | | 3.1, switching on the Dependabot alerts of the repository. The questions 2.2, 2.6, 2.7 and 3.7 |

A Low finding that no task fixes stays open and stays in this list: 1.5, and any Low that VM-32 leaves.

## Where they stand on 1 January 2027

The tables below are the reports of 26 December 2026 and were not changed. Since then:

- The High finding 1.1 and the Medium ones 1.2, 1.3, 1.4, 2.1 and 2.2 are fixed (VM-32 and VM-63). Finding 3.1 is done as well: GitHub answers that the Dependabot alerts are switched on, and there is no open one.
- Gayashan answered the four questions below, and the answers are built: 2.2 and 2.6 got limits (VM-32), a note no longer says that the result changed when only the number of possible invoices grew (2.7, VM-32), and the screens have links to download the sample files (3.7, VM-61).
- **Open:** 1.5, where a speed test is named for more than it does, and 1.8, where more than two uploads can use the temporary disk. Both are Low.

For the check of everything before the release (VM-35):

- The library for Hibernate is in the build, but no code uses it ([decisions](../decisions.md#what-became-of-decisions-7-and-16)). A comment in `application.properties` and one in `docs/schema.sql` still name it. The second one stays, because that file has to be the same as the first migration, and a migration that has run is never changed.
- In the upload dialog, the browser's own text "No file chosen" can stand above the name of the chosen sample file.
- `DemoFullIT` does not check the whole sentence about the reset.
- In demo mode, a note can wait up to 10 seconds while a slow import runs.
- Sign in and Month were not tried on a phone.

## Open questions for Gayashan

- **2.2:** the sign-in, approval and note requests accept JSON bodies of any size, so one very large request can make the server run out of memory. A limit is a new protection that docs/security.md does not name yet. Add it in VM-32, or accept the risk? Until the answer, VM-32 leaves 2.2 open.
- **2.6:** notes and history events have no limit in the demo. Accept it as a risk of the demo, or let VM-32 count them in the demo limits like 1.2?
- **2.7:** a note says "result changed since" even when only the number of possible invoices grew. Is that what R21 means?
- **3.7:** R19 asks for "sample files to download", but the screens only offer "Use purchases.csv". Add download links to the screens, which changes the Screens part of docs/design.md?

## Part 1: files and matching

Checked at 817e8c6 (main). Read only. No Maven, Docker or browser run, so every "how to repeat" below is not run.

Scope: lk.vatmatch.imports (with documents and purchases), lk.vatmatch.matching, lk.vatmatch.runs, lk.vatmatch.common, lk.vatmatch.review as far as it shows matching results, their tests, docs/schema.sql and V1__create_the_tables.sql, MatcherSpeedTest, SpeedIT and FullEvaluationIT.

### Findings

| No. | Level | file:line | What goes wrong | How to repeat | Owner |
|---|---|---|---|---|---|
| 1.1 | High | backend/src/main/java/lk/vatmatch/imports/purchases/PurchaseFileReader.java:167-177 (called at 149 and 157) | When many rows share a record_ref, each rejected row gets a sentence that lists every other line ("is also on line 2, 3, 4, ..."). The text grows with the square of the rows. 10,000 rows with one record_ref give 10,000 sentences of about 59 KB each, about 590 MB of text, from a file of about 320 KB that passes every limit. The heap in the image is 65% of 1 GB with ExitOnOutOfMemoryError, so the public server stops. If it survives, import_problem receives the same 590 MB (nothing limits problem rows, see the next line), and one page of GET /api/imports/{id}/problems is about 12 MB. | Not run. Sign in as the demo preparer. POST /api/months/2026-10/purchases with the header and 10,000 lines of `PV-1,999100001,Supplier A,INV-1,2026-10-05,100.00,18.00`. Without Docker: in PurchaseFileReaderTest read that text and add up the length of every problem. Fix idea: name at most a few other lines and say how many more, and give import_problem.problem a length limit. | backend-engineer |
| 1.2 | Medium | backend/src/main/java/lk/vatmatch/imports/UploadLimits.java:164-200, with PurchaseImporter.java:294-303 and DocumentImporter.java:265-274 | T21 limits records and supplier documents, but not import_problem or file_import rows. A zip of 5,000 small broken XML files with 200-character names, or a CSV of 10,000 bad rows, saves 5,000 or 10,000 problem rows each time and adds nothing that the limits count. A script that repeats it fills the database until somebody presses reset. | Not run. Make a zip of 5,000 entries named with 200 characters, each holding `x`. Upload it again and again as the demo preparer. Each answer is 201 with rejected=5000, and DemoLimitIT has no case for it. | backend-engineer |
| 1.3 | Medium | backend/src/main/java/lk/vatmatch/matching/ThreeRounds.java:64-71, InvoiceIndex.java:104-121, LeftoverCheck.java:40 | The lookups are short only when the record's VAT bucket or its last number group holds few invoices. When one supplier has N invoices with one VAT amount and one last group (for example `QAAAA-1`, `QAAAB-1`, ...), and the records have different numbers with the same last group (`RAAAAZ-1`, ...), rounds 1 and 2 each walk all N invoices for every record, and the check of what is left walks them again once for every different record number. That is about 3 times N squared number comparisons. At 5,000 that is about 75 million, at the demo limit of 50,000 records and 50,000 documents about 7.5 billion, which takes many minutes on half a core. All that time the import holds the company lock, so every other import, approval and reset gets 503. Every later import matches everything again, so the delay comes back with each upload. | Not run. Copy the last test of MatcherSpeedTest with 20,000 invoices numbered `Q` + four letters + `-1`, all at 1000.00 and 180.00, and 20,000 records numbered `R` + the same four letters + `Z-1` with the same amounts. Every answer should be ONLY_AMOUNT_FITS. Expect it to take far longer than the 2 seconds of that test. | matching-engineer |
| 1.4 | Medium | backend/src/main/java/lk/vatmatch/matching/InvoiceIndex.java:49-51 and 70-77 | For every invoice the index keeps its tidied number and every copy with one character left out, as map keys. A 40-character number such as `A1B2C3...` tidies to 79 characters and gives 80 keys. Each key is a new string, a key record, a map entry and a list, about 250 bytes. 50,000 such invoices (the demo limit) need about 1 GB, and the index is built on every import, even one with no records. The heap is about 650 MB, so the server stops. Ordinary numbers like `26OCT_COL_00125` cost about 2 KB each, about 100 MB at 50,000. SpeedIT measures time only, not memory. | Not run. Upload ten zips of 5,000 invoices each, for one supplier, with distinct 40-character numbers that alternate letters and digits. Watch the heap during the rematch, or count the keys of byOneDeletion in a unit test. | matching-engineer |
| 1.5 | Low | backend/src/test/java/lk/vatmatch/matching/MatcherSpeedTest.java:57-64 and 110-118, backend/src/test/java/lk/vatmatch/speed/SpeedIT.java:139-140 and 156, docs/benchmarks/speed.md:64 and 80 | The test and the published measurement say "every record is one slip from every invoice" and "one changed letter from every invoice". With `INW-` + i against `INV-` + i, each record is one slip from exactly one invoice (`INW-12` against `INV-1` differs in two groups). The case `INV-2` against numbers that tidy to INV-1 never reaches those invoices at all, because no invoice has the last group 2 and no amount fits, but SpeedIT calls it "(round 3)". So the tests do not include the slowest shape above, although design.md "Keeping it fast" says they do. | Read the two methods. Count, for one record, how many invoices `kindAgainst` returns MISTYPED for: it is 1, not 5,000. | qa-engineer, matching-engineer |
| 1.6 | Low | backend/src/main/java/lk/vatmatch/common/ApiExceptionHandler.java:69-74 | The lead to judge. withoutMessages calls itself for each cause, with no limit and no guard against a loop. Java refuses only an exception that is its own cause, so a chain of two that point at each other is possible, and the JDK's own printStackTrace guards against it. With such a loop the handler ends in StackOverflowError. Spring then gives up on the handler, and the container logs the original exception with its messages, which is what T19 wants to avoid. No library in use is known to build such a loop, and real chains are short, so this is unlikely. | Not run. In a unit test, make two exceptions that are each other's cause and pass one to `unexpected`. Fix idea: an identity set of the causes already seen, as Throwable does. | backend-engineer |
| 1.7 | Low | backend/src/main/java/lk/vatmatch/imports/purchases/PurchaseUploadController.java:115, backend/src/main/java/lk/vatmatch/imports/documents/DocumentUploadController.java:100 | When the refusal event cannot be saved, the raw exception is logged with its message. A database error message carries the failing row, here the user name and the file name. ApiExceptionHandler strips such messages, and these two lines do not. | Not run. Make history.recordRefusal throw a DataIntegrityViolationException whose message holds a Detail line, and look at the log. | backend-engineer |
| 1.8 | Low | backend/src/main/java/lk/vatmatch/imports/purchases/PurchaseUploadController.java:56, DocumentUploadController.java:58, backend/src/main/resources/application.properties:17-19 | T8 says at most two uploads are read at the same time. Spring parses the multipart body before the controller runs (resolve-lazily is off), so every upload of up to 20 MB is received and written to a temporary file first, and only then does the third one get 503. Memory stays safe, because the reader runs inside the gate. The temporary disk does not. | Not run. Send ten 19 MB uploads at once and watch the temporary folder of the container. UploadLimitIT still passes, because it waits on the lock and not on the receiving. | backend-engineer |
| 1.9 | Low | backend/src/main/java/lk/vatmatch/imports/documents/SupplierDocumentReader.java:189 and 207-209 | Entry names are read as UTF-8. A zip from an older Windows tool that writes a name such as `Fáctura.xml` in its own code page throws IllegalArgumentException, and the whole upload is refused as "damaged". R4 wants one bad file not to stop the others, and the name is only displayed. | Not run. Make a zip without the UTF-8 flag and with one name in code page 437, and upload it. | backend-engineer |

### What was checked and is fine

- Matching (R6, R7, R8, R9, T21 suggestions): tidying, the three kinds of number, the Rs 1.00 rule with "something left", the three rounds with the two checks of round 3, the six checks of what is left, and Not in your records were compared with design.md line by line, and they agree. The order uses only the raw number and TIN (invoices) and the date and reference (records), so ids and the order of arrival change nothing. The one-deletion lookup finds every one-slip number. At most 20 suggestions are kept, and all of them count as named.
- Runs (R6, R22, design steps 5 to 7): results are deleted before they are inserted, only changed results get the new run, a record_change row is written only when the version changed or the record was removed, and a change in possible invoices alone writes none. Changed records keep their id, so the before version is found. The lock comes first, with a lock_timeout for that transaction only.
- Purchase files (R1, R2): header, UTF-8 by line, the unclosed quote, the 10,000 rows, the row rules, duplicate references, other months, approved rows, removals only after the count is confirmed, and "nothing good changes nothing" all follow design.md. All writes are one statement for each kind of change.
- Supplier documents (R3, R4, R5, T1 to T7): the parser settings equal security.md, one class makes parsers and a test enforces it, the order of checks is the documented one, sizes are counted while reading, the end of the zip is compared with what was read, an inner zip is not opened, names are only displayed and cut to 200 characters without control characters. Contradicting files are all rejected. Credit notes link by supplier and exact number through the view.
- Review as far as it shows results (R10, R11, R12, T9, T10): every value is a parameter, sorting picks from a fixed map, search uses strpos, the CSV quotes every cell and protects =, +, -, @, tab and line breaks, the file name is built from checked parts only, and the sentences match "Say why".
- Common (T18): every error is a ProblemDetail with a code, and unexpected errors log only class names and frames.
- Schema: docs/schema.sql equals V1__create_the_tables.sql byte for byte. The constraints named in design.md "Database" are there.

### Threats and requirements of this part

T1, T2, T3, T4, T5, T6, T7: fine, tests XmlAttackTest, ZipAttackTest, SupplierDocumentReaderTest. T8: Low finding above. T9: fine, SupplierListCsvTest. T10: fine, RecordSearchIT. T17: constraints and triggers read in the schema, DatabaseRulesIT not read. T18: fine, ErrorFormatIT and UnexpectedErrorIT not read. T19: Low findings above, LogContentIT not read. T21: Medium findings above. R1, R2, R3, R4, R5: High and Medium findings above about problems, otherwise fine. R6, R7, R8, R9: fine as rules, Medium findings about speed and memory. R10, R11, R12: fine. R22: the writing side is fine, the screen side belongs to part 2. Q1, Q2, Q6: EvaluationTest checks wider limits on a small run, and FullEvaluationIT only checks the invariants and writes the numbers, as quality.md says. Q3: Low finding above.

### What was not looked at

- No test was run, and no protection was taken away to watch its test fail, because the PC has too little memory for Maven and Docker.
- review/NoteController.java and review/ChangedLaterController.java (R16, R21), and the approvals, history, security and demo packages, belong to the other two parts.
- docs/api.yaml was not compared with the code field by field. Only the parts named above were read.
- The demo generator, the four baseline methods and the report writer of the evaluation were read only where Judge and Evaluation use them.
- The MatcherRulesTest, MatcherPropertiesTest and the IT classes of imports and review were listed by name and tag, not read line by line.

## Part 2: approvals, access and history

Checked at 817e8c6 (main) by reading the code. Nothing was run: no Maven, no Docker, no Playwright. So no protection was taken away and no test was seen failing in this part. Each "how to repeat" below is a way to show the finding, and is marked "not run".

### Findings

| No. | Level | File:line | What goes wrong | How to repeat | Owner |
|---|---|---|---|---|---|
| 2.1 | Medium | backend/src/main/java/lk/vatmatch/approvals/ApprovalController.java:131 | The APPROVAL_REFUSED history event saves every refused record (up to 5,000). docs/api.yaml (HistoryDetails.refused, line 1062 to 1065) says "The first 20 records that stopped the approval" with `maxItems: 20`. So GET /api/history breaks the contract. It also lets the public approver account grow `audit_event` by about 300 KB of JSON for each request, and GET /api/history?size=200 can then build a body of about 60 MB in a heap of about 650 MB (Dockerfile line 40). ApprovalIT.refusesTheWholeRequestWhenOneRecordChanged checks only a list of 1, and ContractIT does not compare `maxItems`. | Not run. As the demo approver, send POST /api/approvals with a new key, `viewedRun` = the current run, and 5,000 ids that do not exist (for example 1 to 5,000 after a reset). The answer is 409. Then GET /api/history: `items[0].details.refused` has 5,000 entries and not 20. | backend-engineer (code), qa-engineer (a test with more than 20) |
| 2.2 | Medium | backend/src/main/java/lk/vatmatch/security/SignInController.java:38-39 and :61; ApprovalController.java:61 and :73; review/NoteController.java:55 and :136 | No size limit for JSON bodies. Jackson 3.1.9 allows strings of up to 100,000,000 characters and documents of any length by default (StreamReadConstraints: DEFAULT_MAX_STRING_LEN 100000000, DEFAULT_MAX_DOC_LEN -1), and Tomcat does not limit a body that is not a form. `@Size(max = 100)`, the 5,000 check and the 500 character check only run after the whole body is in memory. POST /api/login needs no account, only the XSRF-TOKEN cookie that any page gives out. With about 650 MB of heap and `-XX:+ExitOnOutOfMemoryError`, a few such requests at once can stop the public application. T8 covers only multipart uploads (20 MB), and no threat in docs/security.md names this. | Not run. GET /api/info to get the XSRF-TOKEN cookie, then POST /api/login with that token and `{"username":"<80 million letters>","password":"x"}`, two or three at the same time. Or, as the demo approver, POST /api/approvals with `recordIds` of 20 million numbers. Watch the memory of the container and whether it restarts. | backend-engineer. A new limit for JSON bodies is a new protection, so Gayashan decides whether it is added or accepted as a risk |
| 2.3 | Low | backend/src/main/java/lk/vatmatch/approvals/ApprovalController.java:134, also security/RefusalHistory.java:66 | (The lead.) When the history event of a refusal cannot be saved, the raw exception is logged, with the driver's message and its "Detail" line. ApiExceptionHandler.withoutMessages (common/ApiExceptionHandler.java:69-75) removes exactly these messages for every other error, because a database error can carry the values of the row. For an approval refusal the row holds the username and record references, not passwords, TINs or amounts, so T19 is not broken today. It does not log personal data on its own, only the exception. LogContentIT never reaches this branch. | Not run. Add a trigger that refuses inserts into `audit_event` (as C11 does for `approval_item`), send an approval that gets 409, and read the log: it has the full PostgreSQL message. | backend-engineer |
| 2.4 | Low | backend/src/test/java/lk/vatmatch/security/LogContentIT.java:145 and :151 | The "full round" of the T19 test writes its two notes with `"decision":"ACCEPTED"`, which is not a Decision (review/Decision.java: ASKED_SUPPLIER, FIXING_OUR_BOOKS, NO_ACTION, OTHER). Both are refused when the body is read, so no note is ever saved, and NOTE_MARKER never reaches NoteController's insert or the NOTE_WRITTEN event. The test passes, but it proves nothing about logging when a note is saved. | Read the test. Or change NoteController to log the note text: LogContentIT still passes. Not run. | qa-engineer |
| 2.5 | Low | backend/src/main/java/lk/vatmatch/security/SignInController.java:68 | Every AuthenticationException gets "The username or the password is wrong." (401). This includes InternalAuthenticationServiceException, which Spring's DaoAuthenticationProvider throws when the account query fails. So when the database cannot be reached, a person with the right password is told that it is wrong, and nothing is logged. | Not run. Stop PostgreSQL while the application runs, then sign in with a demo password: 401 NOT_SIGNED_IN with the wrong-password sentence, instead of 500 UNEXPECTED_ERROR. | backend-engineer |
| 2.6 | Low | backend/src/main/java/lk/vatmatch/review/NoteController.java:68-82, review/RecordDetailController.java:176-193 | No limit on notes. A preparer can write any number of notes on one record, and GET /api/records/{id} and GET /api/record-history return all of them without pages. T21 limits records, documents and suggestions, but not notes or history events, and the accepted risks in docs/security.md only name sign-in. The reset clears everything, so this matters only in the public demo. | Not run. As the demo preparer, send 100,000 notes to one mismatch, then open that record. | Gayashan decides: accept as a demo risk, or add a limit (backend-engineer) |
| 2.7 | Question | backend/src/main/java/lk/vatmatch/review/RecordDetailController.java:191 | `resultChangedSince` is true when the result's `changed_in_run` is newer than the note. docs/design.md ("More possible invoices alone add no record_change row. The result gets the new run number") makes that run newer also when only the number of possible invoices grew. So a note on an Unclear record can say that the result changed although its result, reason and invoice are the same, and the record history shows no change. Is that the meaning R21 wants for "whether the result has changed since"? | Not run. Write a note on an Unclear record, then import one more invoice of the same supplier and amount. The note says that the result changed, and `changes` is empty. | Gayashan, then backend-engineer |

### Threats of this part

| Threat | Protection found in the code | Test | Judgement |
|---|---|---|---|
| T12 preparer approves, approver uploads | security/SecurityConfiguration.java:165-174 checks the role on every request. The database refuses the wrong role through the foreign keys on (id, role) of `file_import` and `approval` (V1 migration, lines 50-52 and 199-201) | RoleMatrixIT, DatabaseRulesIT (refusesAnImportThatAnApproverMade, refusesAnApprovalThatAPreparerMade, refusesToGiveTheOtherRoleToSomeoneWhoHasAlreadyActed), C10 | Present. Notes are refused for an approver by the server only. The database does not check the role of `review_note.written_by`, and the design does not ask it to |
| T13 an endpoint nobody protected | Last rules deny everything below /api and /actuator, and any method other than GET (SecurityConfiguration.java:201-207) | RoleMatrixIT.everyEndpointOfTheCodeIsInTheTable, and the checks that compare the table with docs/security.md | Present. "Yes" in the test means "not 401 or 403", which is enough for the rule |
| T14 CSRF | `csrf.spa()` with the cookie store, CsrfCookieFilter, a new token at sign-in, its own code CSRF_TOKEN_MISSING and no history event | CsrfIT (every changing endpoint from Spring's mappings, plus PUT, DELETE, PATCH), SignInIT, HistoryIT.writesNothingForAMissingCsrfTokenOrAnUnknownPerson | Present |
| T15 stolen or planted session | Cookie HttpOnly, Secure, SameSite=Lax, 30 minutes (SecurityConfiguration.java:214-224). New session id at sign-in (SignInController.java:72-73). Password hash erased from the session (Account.java) | SignInIT (T15 tests) | Present. The 30 minutes are checked on the setting, not by waiting |
| T16 approving twice, old information, during an import | Company lock first with a 10 second wait, key looked up after the lock, hash of user, run and sorted ids, run check after the lock, the refusal query, the insert repeats `changed_in_run <= viewedRun`, count check, unique keys | ApprovalConcurrencyIT C1 to C12, ApprovalIT, DemoIT C13, DatabaseRulesIT | Present. Read, not run |
| T17 changing history, invoices or approved records | `refuse_change` triggers on the final tables, `approved_purchase_is_final`, the foreign key from `approval_item` to `match_result` | DatabaseRulesIT | Present. TRUNCATE is an accepted risk |
| T18 errors that show the inside (shared) | Problems and ApiExceptionHandler. Approval errors keep their own codes. Sign-in answers one sentence | ErrorFormatIT | Present for this part, see 2.5 for a misleading sentence |
| T19 secrets in the log (the log part) | Only class names and stack frames are logged for unexpected errors | LogContentIT | Mostly present. See 2.3 and 2.4 |
| T21 filling the public demo (the share of this part) | Reset, automatic reset after 20 hours | DemoLimitIT (records and documents only) | Notes and refused approvals are not limited. See 2.1 and 2.6 |
| Accepted risks | Sign-in attempts not limited, TRUNCATE by the application user, a shared reset | none | As written in docs/security.md. Each sign-in costs a BCrypt check, so unlimited attempts also cost processor time |

### Requirements of this part

| Requirement | Code | Tests | Judgement |
|---|---|---|---|
| R13 all or none, up to 5,000 | approvals/Approvals.java:187-256, one transaction, count check at :371 | C1, C11, ApprovalIT | Met in the code |
| R14 refuse old information | Approvals.java:217-228 and the query at :305-332 | C2, C3, C7, C9, ApprovalIT | Met in the code |
| R15 repeated click | Approvals.java:196-207, key and hash after the lock | C5, C6, C11, C12, ApprovalIT | Met in the code |
| R16 changed later | review/ChangedLaterController.java | ChangedLaterIT, C8 | Met in the code |
| R17 sign-in and roles | security package | SignInIT, RoleMatrixIT, SignInWithoutDemoIT | Met in the code |
| R18 history | history package, RefusalHistory, the events of approvals and notes | HistoryIT, HistoryOverHttpIT, ApprovalIT, ReviewNoteIT, DatabaseRulesIT | Met in the code, but 2.1 breaks the contract of the details |
| R21 notes | review/NoteController.java, notes in RecordDetailController | ReviewNoteIT | Met in the code. See 2.7 |
| R22 how a record changed (the reading side) | RecordDetailController.history and changes | ReviewApiIT, RecordChangeIT | The reading side looks right. Writing `record_change` is part 1 |
| Q7 for T12 to T17 and T19 | | The tests above carry the T tags | Not run, so "fails without its protection" was not seen in this part |

### Checked and fine

- Package rules of this part: approvals and security use only history and common. `SignedIn` reads the user without the security classes.
- The lock comes before every read in an approval. The isolation stays READ COMMITTED. A waiting approval sees what was committed while it waited. The run is read before the rows in /record-ids, in one REPEATABLE READ snapshot.
- A role refusal writes its event outside any transaction (`Propagation.NEVER`), and a failure to save it keeps the answer 403. A CSRF refusal writes nothing. The actor is always the signed-in user, and only the automatic reset writes "system".
- Sign-in: the same answer for an unknown name, a wrong password and an account of the other mode. BCrypt's 72 byte rule does not throw when a password is checked (BCrypt.checkpw skips it in 7.2.1), so a long password gets 401 and not 500.
- C3 to C13 each have a test. Two-request tests wait for `pg_stat_activity` and never sleep. C13 is in DemoIT.

### What was not looked at

- The screens of approvals, notes and history, and how the browser makes and repeats the Idempotency-Key and sends the CSRF header (part 3).
- How imports write their history events and `record_change` rows (part 1). The demo reset beyond its lock, its TRUNCATE list and its event (part 3).
- Nothing was run. The speed of approvals (Q3) was not checked. No test was made to fail by taking a protection away.
- ArchitectureTest, SecurityHeadersIT, ErrorFormatIT, ContractIT and the deployment settings were only skimmed or not read.
- The swagger and actuator pages of the libraries, beyond the rules that open or close them.

## Part 3: screens, demo and delivery

Checked at 817e8c6 (main). I only read the code. No npm, Maven, Docker, Playwright or az command was run. Three read-only GitHub calls were made: the list of Publish runs, the repository variables, and the vulnerability alert setting.

### Findings

| No. | Level | file:line | What goes wrong | How to repeat | Owner |
|---|---|---|---|---|---|
| 3.1 | Medium | GitHub repository setting (docs/security.md:48, docs/delivery.md:13, :229, :245) | T20 lists "Dependabot alerts" as one of its four protections, and delivery.md relies on them for "A dependency has a hole" and for the monthly check after the release. They are switched off. No task switches them on (nothing in docs/plan mentions it). Between pull requests nothing watches the libraries: the CI scans only run on a pull request while the repository is private, and there is no scheduled scan | `gh api repos/gayashan-indrasankha/VatMatch/vulnerability-alerts` answers 404 "Vulnerability alerts are disabled." | Gayashan (a repository setting), the lead adds it to VM-34 or switches it on |
| 3.2 | Low | frontend/src/features/records/RecordsScreen.tsx:475 | Seen by Gayashan on staging, cause confirmed in the code. After a refused approval only `['records', month]` is reloaded. The chip counts come from `['overview', month]`, which stays fresh for 30 s, so a chip shows "Matched 4" above 3 rows. The supplier counts (`['suppliers', month]`) and the History list (which now has "Approval refused") stay old in the same way | Approver selects 4 records, a preparer changes one, the approver presses Approve: refusal shown, the Matched chip still says 4 until the screen is opened again | frontend-engineer, new small task on the VM-31 branch |
| 3.3 | Low | frontend/src/features/record/NoteForm.tsx:229-233 | A saved note reloads the record, the record history and the records, but not `['history', ...]`. A History page opened less than 30 s earlier shows no "Note written" event until it goes stale or the page is reloaded (R18) | Open History, open a record, save a note, open History within 30 s: the new event is missing | frontend-engineer |
| 3.4 | Low | frontend/src/app/AppFrame.tsx:49-57 | Sign out rethrows every error except 401 into a `void` promise. A 403 (expired CSRF token) or a network error does nothing visible: the person stays signed in and is not told, which matters on a shared computer | Delete the XSRF-TOKEN cookie in the browser, press Sign out: nothing happens, no message | frontend-engineer |
| 3.5 | Low | frontend/src/features/demo/DemoReset.tsx:9-19 | A 401 (session ended) gets "The reset did not work. Nothing was reset. Try again." Trying again can never work, and the dialog offers no way to sign in, unlike the upload and approval dialogs | Let the session expire (30 min), press Reset the demo for everybody | frontend-engineer |
| 3.6 | Low | frontend/src/features/month/Home.tsx:182, frontend/src/features/month/MonthScreen.tsx:181, frontend/src/features/records/RecordsScreen.tsx:387 | The empty state tells an approver to "Upload purchase records", which an approver cannot do. Imports and History already choose the text by role | Sign in as Approver on an empty database (or a month without records) | frontend-engineer |
| 3.7 | Low, Question | frontend/src/features/imports/UploadDialog.tsx:45-73 | R19 asks for "sample files to download". The screens only offer "Use purchases.csv", which puts the file into the upload. Nothing lets a visitor save or open the file to see what a CSV of purchase records looks like. The browser test (frontend/e2e/demo.spec.ts:35) proves the download with an API request, not with something on the screen. Gayashan decides whether "Use" counts as download | Open any screen as a visitor: no link to /api/demo/samples/... | Gayashan decides, then frontend-engineer |
| 3.8 | Low | deploy/lib.sh:32 | The lead's lead is right: inside double quotes, `\${ENVIRONMENT:-staging}` prints the text `${ENVIRONMENT:-staging}`, not the environment. azure.sh has `$environment` at hand. A person who ran `ENVIRONMENT=production bash deploy/azure.sh app ...` and copies the printed command into a new shell releases to staging. `<image@sha256:digest>` is a placeholder, so the line cannot run unchanged anyway. deploy/lib.test.mjs:27 only checks for "already exists.*release.sh" | Source lib.sh with a fake az that prints 1 (as lib.test.mjs does) and read the line | devops |
| 3.9 | Low | .github/workflows/publish.yml:15-22 | Only backend, frontend, Dockerfile, .dockerignore and publish.yml start Publish. A change of deploy/environments.json (a setting of staging), deploy/release.sh or deploy/check-image.mjs reaches staging only with the next change of the image, and the new release.sh is first used then | Merge a change of `env` in deploy/environments.json only: no Publish run | devops |
| 3.10 | Low | .github/workflows/release.yml:170-175, deploy/release.sh:59 | delivery.md:203 says production gets "the image that staging already runs". Nothing checks that: any `ghcr.io/...@sha256:` passes, also of another owner, and the commit to compare with is also typed by hand. Gayashan's approval in the environment is the only check | Start Release with `ghcr.io/someone-else/x@sha256:<64 hex>`: release.sh accepts its shape | devops, for VM-34 |
| 3.11 | Low | deploy/try-bad-release.sh:140-167 | The trial puts a broken database address on staging. With `set -e`, a failure after line 140 (an az or curl error, a sign-in that ends) stops the script before line 166 prints the command that puts the true settings back, and staging keeps the broken address in its template. The old revision then serves only while it is awake | Not run. Make `az containerapp revision list` fail after the update (for example sign out of az during the 120 s wait) | devops |
| 3.12 | Low | deploy/smoke.mjs:234-236 | The refused request for the preparer is a real approval of record 1 from run 1. If the role check were ever broken, smoke would report it and at the same time approve a record on the checked copy (staging, later production with the daily run) | Not run. Point smoke.mjs at a copy where a preparer may approve | devops |
| 3.13 | Low | backend/src/main/java/lk/vatmatch/demo/DemoReset.java:229-231 | `TRUNCATE` waits for the ACCESS EXCLUSIVE lock under the 10 s `lock_timeout` that `lockCompany` set. Only the company lock is turned into 503 with Retry-After (Runs.java:47-52). A TRUNCATE that times out behind a long read gives 500 UNEXPECTED_ERROR, and at start it stops the application. Nothing is lost, the transaction rolls back | Not run. In psql: `BEGIN; SELECT 1 FROM purchase LIMIT 1;` and keep it open, then press Reset: 500 after 10 s instead of 503 | backend-engineer (VM-32) |
| 3.14 | Low | docs/runbook.md:37, :62, :75 | The runbook is out of date. It says that whether the role is enough for `az containerapp update` is "not tried yet" and that steps 15 and 18 "wait for the merge of VM-29". DELIVERY is `on` since 26 December 10:30 UTC, and the Staging job passed in runs 51944825509 and 51970715558, so the role was enough | `gh variable list`, `gh run view 51970715558 --json jobs` | VM-33 (completes the runbook) |
| 3.15 | Low, Question | Dockerfile:22, :48 | The jar is found as `*-SNAPSHOT.jar` and started as `vatmatch-1.0.0-SNAPSHOT.jar`. backend/pom.xml:14 is `1.0.0-SNAPSHOT`, and `/api/info` shows that version. If the pom becomes `1.0.0` for the release, the image build breaks. If it stays, the released v1.0.0 says "1.0.0-SNAPSHOT" in /api/info | Read the three lines | lead decides for VM-37, devops changes the Dockerfile if needed |

No High finding.

### Threats and requirements of this part

| Id | Where it is in this part | What I found |
|---|---|---|
| T11 XSS | No `dangerouslySetInnerHTML` or `innerHTML` in frontend/src, linter rule `react/no-danger` (frontend/.oxlintrc.json), links only to own addresses, CSP checked in frontend/e2e/xss.spec.ts:177 | Fine. Seven payloads in supplier names, invoice numbers, file names and notes, on every screen that shows them |
| T14 CSRF, screen side | frontend/src/api/client.ts:53-56 sends X-XSRF-TOKEN on every POST; dialogs name CSRF_TOKEN_MISSING | Fine, except sign out (3.4) |
| T19 secrets in repository, image, logs | Dockerfile, deploy/*, workflows, environments.json, gitleaks job with "commits scanned" guard | Fine. No secret in a file or on a command line. The database password is a secretref. `docker login` reads stdin |
| T20 dependencies and actions | Lock files, osv-scanner with a gate that fails on an empty scan, Trivy, all actions pinned to a commit, read-only token, no pull_request_target | Dependabot alerts are off (3.1) |
| T21 demo, as far as the demo sets it | Reset button on every screen, the warning in both upload dialogs, reset at start after 20 hours (DemoReset.java:173-190, lock and second check), limits read by imports (part 1) and tested by DemoLimitIT | Fine. The warning is in the dialog next to its Upload button, not next to the two buttons of the Imports screen. I read that as meeting "next to the upload button" |
| T22 headers, outside view | deploy/smoke.mjs:214-223 checks CSP, nosniff, Referrer-Policy and HSTS on the public address | Fine |
| R19 public demo | Sign-in buttons for each role, sample files in the dialogs, reset with one question, samples equal to docs/samples (checked with cmp), 13 invoices and 1 credit note as described | Question 3.7 about "download" |
| R20 honesty | One HONESTY_LINE in the frame, on sign-in and on the bare frames, upload sentence in the dialog, e2e for every screen of both roles and an unknown address | Fine |
| R1, R2, R4 on screens | UploadDialog: month checked against the contract pattern before any request, removals confirmed by typing the number the server found, rejected rows listed with reasons | Fine |
| R5, R7 | NotInYourRecordsScreen | Fine |
| R10 | MonthScreen: records and VAT for each group, net, VAT and both separately, latest uploads with rejected counts, every number a link | Fine |
| R11 | RecordsScreen: filters, search, sort and page in the address, values limited to the contract names, RecordScreen with both sides | Fine |
| R12 | SuppliersScreen and the CSV link with the same filter | Fine |
| R13 to R15 on screens | Selection of one run only, cleared when the run changes, VAT added in whole cents, one idempotency key for each selection, the dialog compares the saved VAT with the shown one | Fine, apart from 3.2 |
| R16 | ChangedLaterScreen | Fine |
| R17 on screens | Upload buttons only for a preparer, approval only for an approver, the server's refusal shown | Fine |
| R18, R22 | HistoryScreen, RecordSearch, ChangesList names every changed field | 3.3 |
| R21 | NoteForm: Other needs a comment, only a preparer, only for records that are not Matched | Fine |
| Q4 | Frontend unit tests and browser tests run in CI on every pull request that touches the image | Fine |
| Q5 | ResultLabel always icon and word, dialogs keep the focus inside and give it back, axe on every screen, keyboard-only stories | Fine |

### Packages and folders gone through

frontend/src/app, frontend/src/api (client.ts, types.ts), frontend/src/features (changed-later, demo, history, imports, month, record, records, sign-in, suppliers, unrecorded), frontend/src/ui, frontend/src/test (setup and mock server), frontend/e2e (helpers, global setup, xss, honesty, demo, the outline of accessibility), lk.vatmatch.demo (all six classes), lk.vatmatch.demo.generator (escaping in UblWriter and GeneratedMonth only), Dockerfile, .dockerignore, .github/workflows (checks, publish, release), .github/scripts/osv-gate.mjs, deploy (azure.sh, lib.sh, release.sh, try-bad-release.sh, smoke.mjs, config.mjs, check-image.mjs, app.template.yaml, deployer-role.json, environments.json and their tests), docs/runbook.md, docs/delivery.md.

### What I did not look at

- Nothing was run. No test was run, and no protection was taken away to see its test fail (step 5 of the review), because of the memory of the PC. 3.11, 3.12 and 3.13 are marked "Not run".
- frontend/src/api/schema.d.ts was not compared with docs/api.yaml (CI does that with `api:check`). frontend/tools/api was not read.
- MonthGenerator.java, Rng.java and SampleMonthTest.java were only sampled, not read line by line.
- The bodies of most unit tests and of frontend/e2e/month-list.spec.ts, month.spec.ts, records.spec.ts and accessibility.spec.ts were read only by their titles.
- Whether the Swagger page (/swagger-ui.html, public) shows the honesty sentence of R20 was not checked. It belongs to the access part.
- scripts/, .githooks, .gitleaksignore beyond its two entries, compose.yaml and the README were not read.
- Azure itself was not looked at: the role assignments, the secret and the revisions were only read in the runbook, not in Azure.
