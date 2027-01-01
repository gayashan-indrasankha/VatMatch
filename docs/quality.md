# VatMatch: tests, evaluation and quality gates

First written on 24 December 2026. This says how VatMatch proves that it works. The rule behind all of it: **a claim counts when a command anyone can run shows it, on the commit it is about.** An agent saying that something is done is not proof.

## Words for how far something is

Use these words only with these meanings, in pull requests, in the README and on a CV.

| Word | It means | The proof |
|---|---|---|
| Planned | It is written in the plan | A task in [tasks.md](plan/tasks.md) |
| Implemented | The code exists | A commit |
| Tested | Its tests pass on that commit | The saved check result, and the CI run |
| Verified | An independent review compared it with its acceptance criteria, on the same commit | The review result |
| Deployed | The running copy says it was built from that commit | `GET /api/info` |

## Ready and done

A task is **ready** to start when the tasks it depends on are merged, its files are not being changed by another running task, and its acceptance criteria can be checked by a command or a screenshot.

A task is **done** when all of these are true for the same commit:

1. Its acceptance criteria are met, and its own tests are part of the pull request.
2. `node scripts/task.mjs verify <task>` passed on a clean working copy. It runs the checks of the task, makes sure that the promised tests really ran, and refuses files that do not belong to the task.
3. The `reviewer` agent, who did not write it, passed it.
4. CI is green.
5. The documents it touches still match the code.
6. If the task asks for a learning note, it is written in `docs/learn/`.
7. The pull request is merged.

`node scripts/task.mjs ready <task>` checks 2, 3 and 4. A task is never done because its agent stopped, ran out of turns, or said so.

## Kinds of tests

| Kind | Tool | Name ends in | Needs Docker | Run with |
|---|---|---|---|---|
| Rules and readers | JUnit | `Test` | No | `mvnw test` in `backend/` |
| API, database, locks | JUnit, Testcontainers with PostgreSQL 18 | `IT` | Yes | `mvnw verify` in `backend/` |
| Package rules | ArchUnit | `ArchitectureTest` | No | `mvnw test` |
| Strength of the matching tests | PIT | | No | `mvnw test-compile org.pitest:pitest-maven:mutationCoverage` |
| Screens | Vitest, Testing Library, made-up server answers (MSW) | `.test.tsx` | No | `npm test` in `frontend/` |
| The whole application | Playwright, axe | `.spec.ts` | Yes | `npm run e2e` in `frontend/` |

ArchUnit 1.4.1, PIT 1.31.1 with its JUnit plugin 1.2.3, and Spotless 3.12.0 were tried together with JUnit 6.1.3 and Java 21. All three work.

Four habits matter most, because agents write both the code and the tests:

- **See it fail first.** A test for a High threat, a lock or a matching rule counts only after it has failed without the protection. The pull request says what was removed and which test failed.
- **Change the code to test the tests.** PIT makes small changes in the `matching` package and checks that a test notices. At least 85% must be noticed.
- **No sleeping.** Tests with two users hold a lock on purpose, wait until PostgreSQL says the second request is waiting, and only then let go.
- **Mock only what is outside.** Mockito stands in for a failure that is hard to cause and for one part of the web server, in two tests. The database is always a real PostgreSQL.

## Which test covers what

JUnit tests carry a tag such as `@Tag("R13")` or `@Tag("T1")`. Vitest and Playwright tests have it in their title, such as `[R20]`. `scripts/check-tests.mjs` fails if a requirement or High threat has no test with its number, once a task that covers it is merged, and already on that task's own branch (Q4, Q7). It runs in `verify` and in CI. Which test covers which threat is in [security.md](security.md#threats).

| Requirement | Tests | Task |
|---|---|---|
| The contract | `ContractIT` compares every endpoint the server has with [api.yaml](api.yaml): path, parameters, status codes and fields | VM-06, and complete from VM-27 on |
| R1 purchase files | `PurchaseFileReaderTest`, `ImportPurchasesIT` | VM-09, VM-12 |
| R2 uploading again | `ImportPlanTest`, `ImportPurchasesIT` | VM-09, VM-12 |
| R3 supplier files | `SupplierDocumentReaderTest`, `ImportDocumentsIT` | VM-10, VM-13 |
| R4 refusing files | `XmlAttackTest`, `ZipAttackTest`, `ImportDocumentsIT` | VM-10, VM-13 |
| R5 early credit notes | `CreditNoteIT`, `ReviewApiIT`, `NotInYourRecordsScreen.test.tsx` | VM-13, VM-15, VM-16 |
| R6 results and reasons | `InvoiceNumberTest`, `MatcherExamplesTest`, `MatcherRulesTest` | VM-05, VM-07 |
| R7 not in your records | `MatcherExamplesTest`, `ReviewApiIT`, `NotInYourRecordsScreen.test.tsx` | VM-07, VM-15, VM-16 |
| R8 doubtful cases | `MatcherRulesTest` | VM-07 |
| R9 predictable | `MatcherPropertiesTest` | VM-07 |
| R10 overview | `OverviewIT`, `month.spec.ts` | VM-14, VM-28 |
| R11 records | `RecordSearchIT`, `records.spec.ts` | VM-14, VM-28 |
| R12 supplier list | `SupplierListCsvTest`, `ReviewApiIT` | VM-21 |
| R13 all or none | `ApprovalIT` | VM-20 |
| R14 old information | `ApprovalIT`, `ApprovalConcurrencyIT` | VM-20, VM-22 |
| R15 repeated click | `ApprovalIT`, `ApprovalConcurrencyIT` | VM-20, VM-22 |
| R16 changed later | `ChangedLaterIT` | VM-21 |
| R17 sign-in and roles | `SignInIT`, `RoleMatrixIT` | VM-06, VM-27 |
| R18 history | `HistoryIT`, `ImportPurchasesIT`, `ImportDocumentsIT`, `DatabaseRulesIT` | VM-08, VM-12, VM-13, VM-22 |
| R19 demo | `SignInScreen.test.tsx`, `UploadDialog.test.tsx`, `DemoReset.test.tsx`, `DemoIT`, `demo.spec.ts` | VM-03, VM-16, VM-24, VM-26, VM-28 |
| R20 honesty | `AppFrame.test.tsx`, `honesty.spec.ts` | VM-03, VM-28 |
| R21 notes | `ReviewNoteIT` | VM-21 |
| R22 earlier versions | `RecordChangeIT`, `ReviewApiIT` | VM-12, VM-15 |
| R23 code by email | `SignInCodeIT`, `signin.spec.ts` | VM-78, VM-94 |
| R24 links and passwords | `PasswordLinkIT`, `account.spec.ts` | VM-80, VM-94 |
| R25 people | `PeopleIT`, `account.spec.ts` | VM-80, VM-94 |
| R26 limits | `SignInLimitIT` | VM-78 |
| R27 record of access | `AccessEventIT` | VM-77, VM-80 |
| Q1, Q2, Q6 matching numbers | `EvaluationTest`, and the full evaluation | VM-25 |
| Q3 speed | The timed run | VM-30 |
| Q4 every requirement has a test | The test check in CI | VM-04 |
| Q7 every High threat has a test | The test check in CI, and `RoleMatrixIT` | VM-04, VM-27 |
| Q5 accessibility | `accessibility.spec.ts` | VM-28 |

## How the browser tests sign in

A test that only needs a signed-in person signs in over the API, with the password and the code from `GET /api/info` and the 202 answer. A test about the sign-in or the demo goes through the screens (`signInOnScreen` in `frontend/e2e/helpers.ts`).

The server starts at most 120 sign-ins in 15 minutes for one network address (R26). So a session is used again by later visitors, and lent to one open visitor at a time. Two visitors who are open together are always two sessions. A whole run therefore stays far below the limit, also when two runs against one hosted copy fall into the same 15 minutes, and no setting is raised for the tests.

### The sign-in pages, as the tests find them

VM-79 builds these names exactly, because it may not change the tests.

| Where | What the tests look for |
|---|---|
| `/sign-in` | The level 1 heading "Sign in", and in demo mode a link named exactly "Explore the demo" that leads to `/demo`. It keeps `next`, if the address has one |
| `/demo` | One button for each role, both there at once. Their names start with "Continue as Preparer" and "Continue as Approver" |
| After that button | A button named exactly "Use this code" |
| After "Use this code" | The page that `next` named, or else the start page |
| The application | The button "Sign out" leads back to `/sign-in` |

All three pages show the honesty line once (R20), pass the accessibility check, and can be used with Tab and Enter alone (Q5).

Until VM-79 is merged, the sign-in page has one button for each role, whose name starts with "Sign in as Preparer " or "Sign in as Approver ". The tests use those when the link is not there. VM-94 removes that way.

## Matching evaluation (Q1, Q2, Q6)

The question is not "how many records can be matched", but "how many can be matched without a mistake".

### Four methods on the same data

They are defined here, before any result is known, so nobody can tune a method to lose. In every method an invoice is used once. If several records fit it equally well, the earliest one (by invoice date, then reference) gets it.

| Method | It matches a record when |
|---|---|
| Exact | The supplier, the number as text, net and VAT are all equal |
| Normalized | The supplier and the tidied number are equal, and the amounts agree within Rs 1.00 |
| Broad heuristic | Among the supplier's free invoices, the best score is at least 0.6. The score is 60% similar number (one minus the edit distance divided by the length of the longer text, both tidied) and 40% close net amount (one minus the difference divided by the larger amount). Best scores are taken first |
| VatMatch's rules | The rules in [design.md](design.md#matching-rules-r6-to-r9). Everything doubtful goes to a person |

### Made-up months with known answers

A generator makes each month from a seed, the calendar month and the number of records, so the same input always gives the same month. Its suppliers never have a TIN from [the samples](samples/purchases.csv), because the demo shows both. It writes down the right answer for every record. It is written by the `qa-engineer` and not by the `matching-engineer` ([decision 21](decisions.md)), and it includes mistakes the rules cannot solve.

Each month has 40 suppliers, and one kind of case for each record:

| Case | Right answer | Clean | Typical | Messy | Very messy |
|---|---|---|---|---|---|
| Same number | Match | 80% | 58% | 42% | 28% |
| Written differently (capitals, separators, zeros) | Match | 9% | 16% | 20% | 24% |
| Shortened | Match | 4% | 10% | 14% | 17% |
| One slip | Match | 1% | 3% | 5% | 8% |
| Two slips, or an unrelated number | A person decides. The right invoice should be among the suggestions | 0.5% | 1.5% | 3% | 5% |
| Wrong net, VAT or both | Amount differs | 1% | 3% | 4% | 5% |
| Credit note not deducted | Amount differs | 0.5% | 1% | 2% | 2% |
| Entered twice, not always written the same way | One of the two is a match, and the other a Possible duplicate. Which one does not matter | 0.5% | 1% | 2% | 3% |
| Under the wrong supplier | No match | 0.5% | 1% | 2% | 2% |
| Not reported by the supplier | Not reported | 3% | 5.5% | 6% | 6% |

On top of that: one record in five is off by up to 60 cents, 3% of supplier invoices are missing from the books, a third of a supplier's invoices share their amounts with another one, branches reuse the same last digits, and some pairs of suppliers use identical invoice numbers. These rates are guesses. They compare methods and do not predict any real company.

### What is measured

| Number | How it is counted |
|---|---|
| Automatic matches | Records the method matched by itself |
| Correct | The record belongs to this invoice, and its right answer is a match or a person's decision |
| Wrong | Every other automatic match |
| Precision | Correct divided by automatic. Q1 asks for at most 1 wrong in 1,000 |
| Recall | Of the records whose right answer is a match, the share that got it. Q2 asks for 97% |
| The hard case | How often two slips or an unrelated number were matched, suggested or missed. A second recall that counts these records too is printed next to the first, so nothing is hidden |
| Ambiguous | Records left to a person as Unclear |
| Unmatched | Records without a match and without a suggestion |
| Results for each case | How often each case above got each result |
| Always true | One result each, no invoice used twice, the same answer in any order, and approving half changes nothing else |

A low number of mistakes means little on a small sample. If no mistake is seen in *n* matches, the real rate can still be up to about 3 divided by *n*. The final evaluation therefore uses 64 months of 5,000 records, 16 for each column of the table above, about 320,000 records in all. Q1 and Q2 are decided on all 64 months together, and every column is printed too, because the messy ones will be worse. Next to the measured rate of wrong matches stands the highest real rate that would still fit it (the exact 95% limit for the number of mistakes that were seen).

**Fair play.** Seeds 1 to 100 are for building and tuning. Seeds 9001 to 9064 are for the final numbers. Nobody runs them before the reviewer has passed the rules and the evaluation at the end of VM-25. The results are then the last commit of that task, and it changes nothing else. From then on the rules are frozen. If Q1 or Q2 is missed, Gayashan hears it the same day and decides: change the rules and use new seeds, or publish the number as it is. If they change after that, the final run uses new seeds, and the log says why. Repeating the final run is always allowed, because it has to give the same counts. After VM-25 the code was made faster without changing a rule, and the repeated final run gave the same counts ([results](benchmarks/matching.md)).

### How to run it

```text
cd backend
mvnw test                      a small evaluation, 2 months of 1,000 for each column
mvnw verify -Pevaluate         the full evaluation on the building seeds, printed only
mvnw verify -Pevaluate -Dfinal the full evaluation on the final seeds, written to docs/benchmarks/
```

The result files name the commit, the seeds, the Java version and the computer. The README quotes only these files.

The small evaluation notices when a change breaks the rules. It fails above 3 wrong matches in 1,000 or below 95% recall, counted over its 8 months together. These limits are wider than Q1 and Q2, because a few thousand records vary too much by chance. Only the full evaluation decides about Q1 and Q2.

## Approving at the same time

`ApprovalConcurrencyIT`, `ApprovalIT`, `DemoIT` (C13) and `DatabaseRulesIT` (C14) run against a real PostgreSQL, with real transactions on separate connections.

| No. | What happens | What must be true |
|---|---|---|
| C1 | 5,000 matched records in one request, some typed with other cents than the supplier's | 201. 5,000 are approved, and the saved total is the one the approver's list showed |
| C2 | 5,000 records, and one of them changed | 409. None is approved, and the answer names that one |
| C3 | Two approvers select some of the same records and click together | One 201 and one 409. Only the first one's records are approved |
| C4 | Two approvers with different records | Both 201 |
| C5 | The same request twice at the same moment | One 201 and one 200 with the same body. Approved once |
| C6 | The same key with other records, or from another user | 422 |
| C7 | A credit note import holds the lock while an approval waits | 409, because the approval sees the change |
| C8 | The approval is first, then the credit note arrives | 201. The record is then listed as changed later |
| C9 | An import that changes none of the selected records | 201. No false alarm |
| C10 | A preparer sends an approval | 403, nothing is approved, and the history shows the attempt |
| C11 | The database fails after the approval was written but before its records | Nothing is saved. The same key works afterwards |
| C12 | An import holds the lock longer than 10 seconds | 503 with `Retry-After`. The same key works afterwards |
| C13 | The demo is reset while someone is reviewing (tested with the demo, VM-26) | 409. Old ids never approve new records |
| C14 | Direct SQL tries to break each guarantee in [design.md](design.md#database) | PostgreSQL refuses every one. For money, the test looks at the column types, because PostgreSQL rounds a third decimal place instead of refusing it |

The SQL behind C1 to C5, C7 to C9 and C11 to C14 already passed on PostgreSQL 18, with two sessions where the row needs two. That was a test of the design, before the application existed. The tests named above now run these cases against the application.

## Speed (Q3)

Speed is measured on the development PC, by hand, with nothing else running. It is not part of CI, because shared machines are too uneven.

| What | Sizes | Target |
|---|---|---|
| Matching alone | 1,000, 5,000, 10,000 and 20,000 records, and 5,000 records of one supplier with one amount | Under 1 second for 5,000, and no size that suddenly takes far longer |
| Import and match supplier files through the API | A zip of 5,000 | Under 15 seconds |
| Approve through the API | 5,000 records | Under 2 seconds |

Each is run twice to warm up and then five times. `mvnw verify -Pspeed` in `backend/` writes the median, the fastest and the slowest to `target/speed-result.md`. They are copied by hand to `docs/benchmarks/speed.md`, with the processor, memory, Java and PostgreSQL versions and the commit. If a target is missed, the real number is reported and the target stays.

## Gates

The gates are listed in [the roadmap](plan/roadmap.md#gates). At each one, the lead runs `node scripts/task.mjs gate <gate>` and collects fresh evidence. The lead may pass G1 to G3 alone and reports them. G0, G4, G5 and G6 wait for a yes from Gayashan. The last one, G6, goes through the whole list from the brief:

| Condition | Proof |
|---|---|
| Essential requirements are implemented | The tag check finds a test for each of R1 to R22, and the checks that run these tests pass |
| Core workflows work from end to end | `demo.spec.ts` on the public address |
| Unit and integration tests pass | CI on the released commit |
| XML security tests pass | `XmlAttackTest`, `ZipAttackTest` |
| Roles are verified | `RoleMatrixIT` |
| Repeated imports and approvals are prevented | `ImportDocumentsIT`, C5 |
| Bulk approval and rollback are verified | C1, C2, C11 |
| Concurrency tests pass | C3 to C9, C12, C13 |
| Matching benchmarks can be repeated | A second run gives the same counts |
| Independent code review is finished | The review of the whole code base (VM-31) has no open High finding, and Gayashan accepted every open Medium one |
| Critical security issues are resolved | Every High threat has a passing test |
| CI/CD works | A later merge reached staging within 15 minutes without a stored password, and the release was deployed by the pipeline |
| The approved deployment runs | The tag `v1.0.0`, the image and `GET /api/info` on the public address name the same commit |
| Documents match the application | The comparison in VM-35 |
| The demo is usable and safe | `demo.spec.ts`, `DemoLimitIT`, and Gayashan tries it |
| The final status is written down | The last entry in [the log](status/log.md) |
