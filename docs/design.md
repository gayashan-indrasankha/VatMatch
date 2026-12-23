# VatMatch: design

Draft 1, 23 December 2026. This covers everything in [requirements.md](requirements.md). Numbers such as R14 and Q1 refer to it.

## In short

VatMatch is one Java application with one PostgreSQL database. The application serves both the API and the screens.

1. The preparer uploads the company's purchase records (CSV) and the suppliers' invoices (XML).
2. Each upload starts a **run**, which matches every unapproved record again using fixed rules.
3. The preparer works through the mismatches. The approver approves the matched records in one step.

Two things are hard, and most of this design is about them: matching without wrong matches, and never approving something based on old information.

## Technology

Versions were checked on 23 December 2026. Spring Boot chooses the versions of its own libraries.

| Part | Choice |
|---|---|
| Backend | Java 21, Spring Boot 4.2.1 |
| Data access | Spring Data JPA with Hibernate 7.4, and Flyway 12.11 for schema changes |
| Database | PostgreSQL 18 |
| API | REST with JSON, documented with springdoc-openapi 3.3.0 |
| Reading files | Apache Commons CSV 1.14.1, and Java's own XML and zip libraries |
| Screens | React 19.3, TypeScript 7.1, Vite 8.4, React Router 8.5, TanStack Query 5, Tailwind CSS 4.3 |
| Tests | JUnit 6.1, Mockito 5.24, Testcontainers 2.0 (a real PostgreSQL in Docker), Vitest 5.1, Playwright 1.66 |
| Delivery | Maven (its wrapper needs no install), Docker, GitHub Actions, Azure Container Apps, Neon PostgreSQL |

## Parts of the application

| Package | Job |
|---|---|
| `matching` | The matching rules. Plain Java without Spring or a database, so it can be tested alone and rewritten in Scala later |
| `imports` | Reads CSV, XML and zip files, saves them and starts a run |
| `review` | Month overview, record table and details, supplier list |
| `approvals` | Approves records safely |
| `history` | Saves and shows history events |
| `security` | Sign-in and roles |
| `demo` | Sample data, sample files and the reset button. Off unless demo mode is on |

The repository has `backend/`, `frontend/` and `docs/`. The React screens are built into the backend, so there is one thing to deploy.

The author writes the `matching` package by hand, because it is the part they must be able to explain line by line.

## Files it reads

### Purchase records (R1, R2)

A UTF-8 CSV file for one month, which the preparer chooses when uploading. Example: [purchases.csv](samples/purchases.csv).

| Column | Rule |
|---|---|
| `record_ref` | The company's own reference, such as a voucher number. Never used twice |
| `supplier_tin` | 9 digits |
| `supplier_name` | Not empty |
| `invoice_number` | As the company typed it. Up to 40 characters, with at least one letter or digit |
| `invoice_date` | `2026-10-05` style |
| `net_amount` | The amount without VAT. Above zero, at most two decimals, no thousands separators |
| `vat_amount` | Same rule as `net_amount` |

A wrong header rejects the whole file. A bad row is rejected alone. When a month's file is uploaded again:

| The row | Not approved yet | Already approved |
|---|---|---|
| is new | Added | Does not apply |
| is unchanged | Nothing happens | Nothing happens |
| has changed | Updated | Rejected |
| is missing from the new file | Removed, once the preparer confirms how many | Kept |

A rejected row never counts as missing, so a typing mistake cannot remove a record.

### Supplier documents (R3, R4, R5)

UBL 2.1 XML, one document per file. Examples: [invoice.xml](samples/invoice.xml) and [credit-note.xml](samples/credit-note.xml). Both pass the official UBL 2.1 schema.

| Field | Where it is |
|---|---|
| Type | The outermost element, `Invoice` or `CreditNote` |
| Number | `ID` |
| Date | `IssueDate` |
| Currency | `DocumentCurrencyCode`, which must be `LKR` |
| Supplier name | `AccountingSupplierParty/Party/PartyName/Name` |
| Supplier TIN | `AccountingSupplierParty/Party/PartyTaxScheme/CompanyID` |
| Buyer TIN | `AccountingCustomerParty/Party/PartyTaxScheme/CompanyID`, which must be the company's own |
| Net amount | `LegalMonetaryTotal/TaxExclusiveAmount` |
| VAT amount | `TaxTotal/TaxAmount` |
| Invoice it reduces (credit notes only) | `BillingReference/InvoiceDocumentReference/ID` |

Each field must appear exactly once. A document that was already received, with the same supplier, type and number, is ignored if its details are the same and rejected if they differ.

A credit note is linked to its invoice by supplier and number, not by a database id. It can therefore arrive first, and is counted as soon as the invoice is there.

Limits: 20 MB for each upload, 5,000 files in a zip, and after unzipping 1 MB for each file and 100 MB in total. These are counted while reading, because a zip file can lie about its own size.

## Matching rules (R6 to R9)

The input is every unapproved purchase record, and every supplier invoice with the amounts left on it after credit notes. The output is one result for each record.

```java
record PurchaseLine(long id, String recordRef, String supplierTin, String invoiceNumber,
                    LocalDate invoiceDate, BigDecimal net, BigDecimal vat) {}

record InvoiceLine(long id, String supplierTin, String number, BigDecimal net, BigDecimal vat,
                   BigDecimal netLeft, BigDecimal vatLeft, boolean usedByApprovedRecord) {}

record MatchOutcome(long purchaseId, Reason reason, Long invoiceId, Set<Long> candidateIds) {}
```

### 1. Tidy the numbers

Split each invoice number into groups of letters and groups of digits, and ignore everything else. Use capitals, and drop zeros at the start of a digit group. `26OCT_COL_00125` becomes `26 · OCT · COL · 125`.

### 2. Compare two numbers

| Kind | Meaning | Examples for invoice `26OCT_COL_00125` |
|---|---|---|
| Same | All groups are equal | `26oct-col-125` |
| Short form | The record leaves out some groups. The others are in the same order, and the last group is equal | `COL-00125`, `125` |
| Mistyped | Same number of groups, and exactly one has one slip: a character changed, missing or extra, or two neighbours swapped | `26OCT_COL_00152` |

Amounts **agree** when net and VAT are each within Rs 1.00 of what is left on the invoice.

### 3. Match in three rounds

Round 1 looks for the same number, round 2 for a short form, and round 3 for a mistyped number. An invoice is **used** if an approved record has it or an earlier round matched it.

In each round, take every record that has no result yet. Find the invoices from the same supplier whose number is of that kind and whose amounts agree, including used ones:

| Found | What happens |
|---|---|
| None | The record waits for the next round |
| Several | Unclear |
| One, already used | Possible duplicate |
| One, not used | The record claims it |

When the round ends, each claimed invoice is matched. If several records claimed the same one, the earliest record (by invoice date, then reference) is Matched and the others are Possible duplicates.

Round 3 is stricter, because one slip is weak evidence. When it finds an invoice, two checks come before the table above, in this order:

1. If the supplier has more than one invoice with agreeing amounts, whatever their numbers, the record is Unclear.
2. If the record's number is the same as, or a short form of, another invoice from this supplier, the record is Unclear. The number points to one invoice and the amount to another.

When round 3 ends, records that claimed the same invoice are all Unclear.

### 4. Check what is left

For each record that still has no result, the first line that applies decides:

| No. | Check | Result |
|---|---|---|
| 1 | A used invoice from this supplier has the same number | Possible duplicate |
| 2 | Another supplier has an unused invoice with the same number and agreeing amounts | Unclear |
| 3 | One unused invoice from this supplier fits the number (same or short form) | Amount differs |
| 4 | Several unused invoices from this supplier fit the number | Unclear |
| 5 | An unused invoice from this supplier has agreeing amounts, but an unrelated number | Unclear |
| 6 | Nothing fits | Not reported by supplier |

An invoice is **Not in your records** if it has VAT left to claim and no record uses it or could be it.

### 5. Say why

| Result | Reason | What the screen says | Who acts |
|---|---|---|---|
| Matched | `SAME_NUMBER` | The number and amounts are the same. | Approver |
| Matched | `SHORT_NUMBER` | Your number is a short form of 26OCT_KAN_00126, and the amounts agree. | Approver |
| Matched | `MISTYPED_NUMBER` | Your number is one slip away from 26OCT_COL_00131, the only invoice with this amount. | Approver |
| Amount differs | `AMOUNTS_DIFFER` | The number fits, but the supplier says Rs 15,000.00 and you say Rs 16,500.00. | Preparer, then supplier |
| Amount differs | `CREDIT_NOTE_NOT_DEDUCTED` | A credit note took Rs 5,000.00 off this invoice. Your record has the full amount. | Preparer |
| Possible duplicate | `INVOICE_ALREADY_USED` | PV-1001 already uses this invoice. | Preparer |
| Unclear | `SEVERAL_INVOICES_FIT` | More than one invoice fits this record. | Preparer |
| Unclear | `SEVERAL_RECORDS_FIT` | More than one of your records could be this invoice. | Preparer |
| Unclear | `NUMBER_AND_AMOUNT_DISAGREE` | The number points to one invoice and the amount to another. | Preparer |
| Unclear | `OTHER_SUPPLIER_FITS` | Another supplier has an invoice with this number and amount. | Preparer |
| Unclear | `ONLY_AMOUNT_FITS` | An invoice has this amount, but its number is different. | Preparer |
| Not reported by supplier | `NOTHING_FOUND` | No invoice fits. Check your record first, then ask the supplier. | Preparer, then supplier |

An Unclear record keeps a list of every invoice it could be, so the screen can show them.

### Worked examples

These are the first tests to write. The records are the ones in [purchases.csv](samples/purchases.csv). Supplier A is 999100001 and supplier B is 999100002.

| Supplier | Invoice | Net | VAT |
|---|---|---|---|
| A | 26OCT_COL_00125 | 10,000.00 | 1,800.00 |
| A | 26OCT_COL_00126 | 25,000.00 | 4,500.00 |
| A | 26OCT_KAN_00126 | 8,000.00 | 1,440.00 |
| A | 26OCT_COL_00131 | 60,000.00 | 10,800.00 |
| A | 26OCT_COL_00140 | 40,000.00 | 7,200.00 |
| A | 26OCT_COL_00150 | 15,000.00 | 2,700.00 |
| A | 26OCT_COL_00160 | 9,000.00 | 1,620.00 |
| A | 26OCT_COL_00170 | 12,000.00 | 2,160.00 |
| A | 26OCT_COL_00171 | 14,000.00 | 2,520.00 |
| A | 26OCT_COL_00180 | 22,000.00 | 3,960.00 |
| A | 26OCT_COL_00190 | 5,000.00 | 900.00 |
| B | 26OCT_GAL_00011 | 30,000.00 | 5,400.00 |
| B | 26OCT_GAL_00012 | 30,000.00 | 5,400.00 |

One credit note takes 5,000.00 and 900.00 VAT off 26OCT_COL_00140.

| Record | Supplier | Number typed | Net | VAT | Reason | Invoice |
|---|---|---|---|---|---|---|
| PV-1001 | A | 26OCT_COL_00125 | 10,000.00 | 1,800.00 | `SAME_NUMBER` | 26OCT_COL_00125 |
| PV-1002 | A | 26oct-col-126 | 25,000.40 | 4,500.07 | `SAME_NUMBER` | 26OCT_COL_00126 |
| PV-1003 | A | 126 | 8,000.00 | 1,440.00 | `SHORT_NUMBER` | 26OCT_KAN_00126 |
| PV-1004 | A | 26OCT_COL_00113 | 60,000.00 | 10,800.00 | `MISTYPED_NUMBER` | 26OCT_COL_00131 |
| PV-1005 | A | 26OCT_COL_00125 | 10,000.00 | 1,800.00 | `INVOICE_ALREADY_USED` | 26OCT_COL_00125 |
| PV-1006 | A | 26OCT_COL_00140 | 40,000.00 | 7,200.00 | `CREDIT_NOTE_NOT_DEDUCTED` | 26OCT_COL_00140 |
| PV-1007 | A | 26OCT_COL_00150 | 16,500.00 | 2,970.00 | `AMOUNTS_DIFFER` | 26OCT_COL_00150 |
| PV-1008 | A | 26OCT_COL_00170 | 14,000.00 | 2,520.00 | `NUMBER_AND_AMOUNT_DISAGREE` | 26OCT_COL_00170 or 26OCT_COL_00171 |
| PV-1009 | B | 26OCT_GAL_00021 | 30,000.00 | 5,400.00 | `SEVERAL_INVOICES_FIT` | 26OCT_GAL_00011 or 26OCT_GAL_00012 |
| PV-1010 | A | INV 9913 | 9,000.00 | 1,620.00 | `ONLY_AMOUNT_FITS` | 26OCT_COL_00160 |
| PV-1011 | B | 26OCT_COL_00180 | 22,000.00 | 3,960.00 | `OTHER_SUPPLIER_FITS` | 26OCT_COL_00180 |
| PV-1012 | A | 26OCT_COL_00200 | 12,500.00 | 2,250.00 | `NOTHING_FOUND` | None |

26OCT_COL_00190 is Not in your records.

### How well the rules work

A throwaway script tried the rules on 64 made-up months with known answers, about 4,900 records each. The months had four different levels of mistakes.

| Method | True matches found |
|---|---|
| Exact number and amount | 38% to 78% |
| Tidied number, and amounts within Rs 1.00 | 70% to 90% |
| These rules | 98.0% to 99.6% |

- **Wrong matches:** 20 of 281,748, or 0.07 in every 1,000. In all 20, the record had the number and amounts of a different real invoice, so these fields alone could not show the mistake.
- **Unclear:** 1% to 4% of the records.
- **Entered twice:** 97.5% of these records were caught.
- **Not reported by supplier:** right for 79% to 93% of the records marked this way. Most of the others had a mistake in the company's own record, which is why the screen says to check that first.
- **What the trial changed:** in an early version, approving some records could change the results of others, and only 66% to 73% of the records marked as not reported were right. Treating a used invoice as a possible duplicate in every round fixed the first, and the other-supplier check improved the second.

The mistake rates were guesses. These numbers compare the methods, and do not predict results on a real company's data.

### Keeping it fast

Never compare every record with every invoice. Look invoices up by supplier and last number group, and by supplier and whole rupees of VAT (checking one rupee either side). In a test with 10,000 records and 10,000 invoices, comparing everything took 11.5 seconds and a lookup took 7 milliseconds.

## Database

[schema.sql](schema.sql) has every table, with comments.

```mermaid
erDiagram
    supplier ||--o{ purchase : "sold"
    supplier ||--o{ supplier_invoice : "reported"
    supplier ||--o{ credit_note : "reported"
    file_import ||--o{ purchase : "added"
    file_import ||--o{ supplier_invoice : "added"
    file_import ||--o{ credit_note : "added"
    file_import ||--o{ import_problem : "rejected"
    purchase ||--o| match_result : "has"
    supplier_invoice |o--o{ match_result : "decides"
    match_result ||--o{ match_candidate : "could be"
    supplier_invoice ||--o{ match_candidate : "is one"
    approval ||--|{ approval_item : "contains"
    purchase ||--o| approval_item : "approved in"
    supplier_invoice ||--o| approval_item : "claimed in"
```

`app_user`, `company` and `audit_event` stand alone in this picture.

The database itself guarantees these, so a bug in the Java code cannot break them:

- An invoice is matched to at most one record.
- A record is approved once, and an invoice is claimed once.
- Approvals and history cannot be changed or deleted row by row.
- Money is exact to the cent.

Two numbers make safe approval possible. `company.current_run` counts the runs. `match_result.changed_in_run` is the last run that changed that result.

## Importing, step by step (R1 to R6)

1. Read and check the whole upload before touching the database.
2. Start a transaction and lock the `company` row. Every import and approval takes this lock, so they happen one at a time.
3. Save what is new or changed. If a purchase file would remove records and the preparer has not confirmed that number, undo everything and ask.
4. Match all unapproved records again.
5. Compare the new results with the saved ones, and write only those that changed, with the new run number.
6. Save the import summary and a history event, update `current_run`, and commit.

If any step fails, nothing is saved. A result counts as changed if its reason, invoice, possible invoices or invoice amounts are different, or if the purchase record itself changed.

Ids come from database sequences in blocks of 50. Hibernate cannot save rows in batches when the database creates each id (`IDENTITY`).

## Approving, step by step (R13 to R16)

Every result remembers the last run that changed it, and the screen remembers which run it showed. An approval goes through only if nothing selected has changed since.

| Time | What happens | Current run |
|---|---|---|
| 10:00 | The approver opens the list. PV-1006 is Matched | 17 |
| 10:05 | The preparer imports a credit note, so PV-1006 becomes Amount differs | 18 |
| 10:06 | The approver clicks Approve, and the request says the list was from run 17 | 18 |
| 10:06 | PV-1006 changed in run 18, so nothing is approved and the screen points to PV-1006 | 18 |

The server does this in one transaction:

1. Lock the `company` row.
2. Look for the request key. If this approval was already saved, return the same answer. If the key belongs to a different request, refuse.
3. Find the selected records that cannot be approved. If there are any, refuse and list them.

```sql
SELECT s.id AS purchase_id,
       CASE WHEN p.id IS NULL THEN 'REMOVED'
            WHEN a.purchase_id IS NOT NULL THEN 'ALREADY_APPROVED'
            WHEN m.changed_in_run > :viewedRun THEN 'CHANGED'
            ELSE 'NOT_MATCHED' END AS problem
FROM unnest(:ids) AS s(id)
LEFT JOIN purchase p ON p.id = s.id
LEFT JOIN match_result m ON m.purchase_id = s.id
LEFT JOIN approval_item a ON a.purchase_id = s.id
WHERE a.purchase_id IS NOT NULL
   OR m.result IS DISTINCT FROM 'MATCHED'
   OR m.changed_in_run > :viewedRun;
```

4. Save the approval and its records. If the number saved is not the number selected, undo everything.

```sql
INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)
SELECT purchase_id, invoice_id, :approvalId, net_left, vat_left
FROM match_result
WHERE purchase_id = ANY(:ids) AND result = 'MATCHED' AND changed_in_run <= :viewedRun;
```

5. Save a history event and commit.

Details that are easy to get wrong:

- **Lock first, then read.** Otherwise Hibernate may use rows it loaded before the lock.
- **Read the run number before the rows** when a list is loaded. If an import finishes in between, the list looks older than it is, which is safe. The other way round, someone could approve a change they never saw.
- **Save the supplier's amounts**, after credit notes, not the ones the company typed.
- **A refused approval is undone**, so its history event needs a transaction of its own.
- **A credit note after approval** changes nothing that was saved. The record is listed because the approved amounts no longer equal what is left on the invoice.

Approving does not start a new run. In all 64 trial months, approving half of the matched records changed no other result.

## API

`{month}` is written like `2026-10`.

| Request | Who | What it does |
|---|---|---|
| `POST /api/login`, `POST /api/logout`, `GET /api/me` | Everyone | Sign in, sign out, and see who is signed in (R17) |
| `GET /api/months` | Both | The months that have records |
| `GET /api/months/{month}/overview` | Both | Records and VAT for each result, and what is approved (R10) |
| `POST /api/months/{month}/purchases?confirmedRemovals=12` | Preparer | Upload a month's purchase records (R1, R2) |
| `POST /api/supplier-documents` | Preparer | Upload XML or a zip (R3 to R5) |
| `GET /api/imports`, `GET /api/imports/{id}` | Both | Past uploads, with rejected rows and files |
| `GET /api/months/{month}/records` | Both | One page of records, filtered by result, approved or supplier, and sorted (R11) |
| `GET /api/months/{month}/record-ids` | Approver | The ids of all matched records, for Select all |
| `GET /api/records/{id}` | Both | Both sides of one record, with the reason (R11) |
| `GET /api/unrecorded-invoices` | Both | Invoices that are not in your records (R7) |
| `GET /api/months/{month}/supplier-list` | Both | What each supplier needs to check, as JSON or CSV (R12) |
| `POST /api/approvals` | Approver | Approve records (R13 to R15) |
| `GET /api/approvals/changed-later` | Both | Approved records that need an adjustment (R16) |
| `GET /api/history` | Both | History, newest first (R18) |
| `GET /api/demo/samples/{name}`, `POST /api/demo/reset` | Both, in demo mode | Sample files and reset (R19) |

An approval looks like this. The browser makes one key for each decision to approve, and sends the same key if it has to try again. A request that is safe to repeat like this is called idempotent.

```http
POST /api/approvals
Idempotency-Key: 5f0c2a52-6f6e-4a55-9a38-0f6d1f1c7b11

{ "viewedRun": 17, "recordIds": [1051, 1052, 1053] }
```

| Answer | Meaning |
|---|---|
| 201 | Approved |
| 200 | This was already approved with the same key. The body is the first answer |
| 400 | Nothing selected, more than 5,000 selected, or a run number that does not exist yet |
| 403 | Not an approver |
| 409 | Something changed. The body lists the records and why |
| 422 | The key was already used for a different request |

Errors use the standard problem format (RFC 9457).

## Screens

| Screen | What it is for |
|---|---|
| Sign in | One button for each demo role |
| Month | Records and VAT for each result, what is approved, uploads, and a warning if approved records changed later |
| Records | Filter, compare both sides, select and approve |
| Suppliers | What each supplier needs to check, with a download |
| Imports | What each upload added, changed, removed and rejected |
| History | Who did what, and when |

The Records screen for an approver:

```text
October 2026                                                  List from run 17
[Matched 4,412] [Amount differs 120] [Possible duplicate 41] [Not reported 160] [Unclear 88]

[x] Select all 4,412                  VAT selected: Rs 31,204,118.20     [Approve]
----------------------------------------------------------------------------------
[x] PV-1001  Sample Paper  26OCT_COL_00125   Rs  1,800.00   Matched: same number
[x] PV-1003  Sample Paper  126               Rs  1,440.00   Matched: short form of 26OCT_KAN_00126
[x] PV-1004  Sample Paper  26OCT_COL_00113   Rs 10,800.00   Matched: one slip from 26OCT_COL_00131
```

If a new run arrives while someone is selecting, the screen says so and clears the selection. Every screen has a line saying that the data is made up and no tax system is connected (R20).

## Security

| Risk | Protection |
|---|---|
| XML that makes the server reveal its own files (XXE) or run out of memory | DTDs and external entities are switched off. In a test, Java's default settings revealed a local file, and these settings rejected it |
| A small zip that unpacks to a huge size | The limits above, counted while reading |
| File names in a zip that point outside it | Names are only displayed, never used to save a file |
| Someone using the wrong role | The server checks the role on every request. Hiding a button is not protection |
| Another website sending requests as the user (CSRF) | Spring Security's protection for single-page apps, and a same-site cookie |
| Stolen passwords or sessions | Passwords are stored as BCrypt hashes. The session cookie is `HttpOnly` and `Secure` |
| Formulas hidden in the supplier list CSV | Cells starting with `=`, `+`, `-` or `@` are written as text |
| Secrets in the repository | The database password and accounts come from environment settings |

The two demo accounts are public on purpose, and only reach made-up data. Version 1 does not limit sign-in attempts.

## Tests

| What is tested | How | Covers |
|---|---|---|
| The matching rules | JUnit: the worked examples, then every line of every rule | R6, R7, R8 |
| What must always be true | Many made-up months: one result each, no invoice used twice, same answer in any order, approving changes nothing else | R9 |
| Accuracy | Made-up months with known answers. The build fails if a target is missed | Q1, Q2 |
| Reading files | Good, broken, unsafe, oversized and repeated files | R1, R3, R4 |
| API and database | Testcontainers with PostgreSQL 18 | R2, R5, R7, R10, R11, R12, R16, R17, R18 |
| Approving at the same time | Two approvers at once, a double click, an import during an approval, and a failure halfway | R13, R14, R15 |
| The whole demo in a browser | Playwright, including keyboard use and the made-up data notice | R11, R19, R20, Q5 |
| Speed | A timed run with 5,000 files | Q3 |

GitHub Actions runs all of them on every push (Q4), except the timed run, which is done by hand.

The approval SQL and the database rules passed 32 checks on PostgreSQL 18 and 19 while this was being written. Those checks sent one request at a time, so the tests with two people at once still matter most.

## Running and deploying

- **On the PC:** Docker runs PostgreSQL, Maven runs the backend, and Vite serves the screens and passes `/api` calls to the backend.
- **On a push to `main`:** GitHub Actions runs the tests, builds one Docker image and deploys it.
- **Online:** one copy of the app on Azure Container Apps, with the database on Neon. Both sleep when nobody uses them, which keeps them free. The first visit after a quiet time will be slow, and visitors have to sign in again.
- **Time limit:** Container Apps stops a request after [240 seconds](https://learn.microsoft.com/en-us/azure/container-apps/ingress-overview), far above the 15-second target for an import.
- **Reset:** empties the data and loads the samples again, but never sets the run number back. Otherwise an old browser tab could approve new records.

## Decisions

| Decision | Why | What it costs |
|---|---|---|
| One application, not microservices | One person builds it, and each import or approval fits in one database transaction | It can only grow as one piece |
| One lock for all imports and approvals | Easy to explain and hard to get wrong | They wait for each other, which is fine for one company |
| Match everything again after each import | Late documents need no special handling, and matching takes a fraction of a second | Some work is repeated |
| Fixed rules, not AI or a score | Every result has a reason a person can check | Some true matches are left to a person |
| Corrections come from the company's file | The books stay the only source | No quick fix inside the app |
| Session cookie, not a token (JWT) | One application, and signing out works at once | Sessions end when the app sleeps |
| Plain SQL for approvals, Hibernate for the rest | Two statements handle 5,000 records | Two ways of reading data to learn |
| One shared public demo | Simple | Visitors see each other's uploads until someone resets it |

## Still open

1. Azure for Students may allow only some regions, according to [reports in Microsoft's forum](https://learn.microsoft.com/en-us/answers/questions/5826596/my-subscription-is-restricted-to-certain-regions-i). Check it before anything depends on Azure.
2. Deploying from GitHub needs an app registration in the university's Microsoft directory, which students may not be allowed to create. If so, deploy from the PC instead.
3. How slow the first visit is after a quiet time. Measure it on the first deployment.
