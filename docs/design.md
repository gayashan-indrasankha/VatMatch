# VatMatch: design

Draft 2, 24 December 2026. **Approved by Gayashan on 24 December 2026.** This covers everything in [requirements.md](requirements.md). Numbers such as R14 and Q1 refer to it. What changed since draft 1 is listed [at the end](#what-changed-in-draft-2).

| For | Read |
|---|---|
| Every endpoint, field and answer | [api.yaml](api.yaml) |
| Every table and constraint | [schema.sql](schema.sql) |
| Why each choice was made | [decisions.md](decisions.md) |
| Threats and protections | [security.md](security.md) |
| Tests, evaluation and benchmarks | [quality.md](quality.md) |
| Git, CI/CD, hosting and running costs | [delivery.md](delivery.md) |

## In short

VatMatch is one Java application with one PostgreSQL database. The application serves both the API and the screens.

1. The preparer uploads the company's purchase records (CSV) and the suppliers' invoices (XML).
2. Each upload that changes something starts a **run**, which matches every unapproved record again using fixed rules.
3. The preparer works through the mismatches. The approver approves the matched records in one step.

Two things are hard, and most of this design is about them: matching without wrong matches, and never approving something based on old information.

```mermaid
flowchart LR
    P([Preparer]) -- CSV, XML, zip, notes --> V
    A([Approver]) -- bulk approval --> V
    S([Visitor]) -- demo sign-in, reset --> V
    subgraph V [VatMatch]
        UI[React screens] --> API[Spring Boot API]
        API --> DB[(PostgreSQL)]
    end
    V -. no connection .- X[Any real tax system]
```

## Technology

Versions were checked on 23 December 2026 by resolving every dependency together, not only by reading release pages. Spring Boot chooses the versions of its own libraries.

| Part | Choice |
|---|---|
| Backend | Java 21, Spring Boot 4.2.1 (Spring Security 7.2, Jackson 3.1 with packages under `tools.jackson`) |
| Data access | Plain SQL through Spring's `JdbcTemplate`, and Flyway 12.11 for schema changes ([why this differs from decision 7](decisions.md#what-became-of-decisions-7-and-16)) |
| Database | PostgreSQL 18 |
| API | REST with JSON. [api.yaml](api.yaml) is the contract, and springdoc-openapi 3.3.1 publishes what the code really does |
| Reading files | Apache Commons CSV 1.14.1, and Java's own XML and zip libraries |
| Screens | React 19.3, TypeScript 7.1, Vite 8.4, React Router 8.5, TanStack Query 5, Tailwind CSS 4.3 |
| Tests | JUnit 6.1, Mockito 5.24, Testcontainers 2.0 (a real PostgreSQL in Docker), Vitest 5.1, Playwright 1.66. In tests only: ArchUnit 1.4.1 for the package rules, and ph-ubl21 10.3 for the official UBL 2.1 schema |
| Checks | For Java: Spotless 3.12.0 for the format, and PIT 1.31.1 with its JUnit plugin 1.2.3 for the strength of the matching tests. For TypeScript: Oxlint 1.99. ESLint is not used, because typescript-eslint does not support TypeScript 7 yet |
| Delivery | Maven (its wrapper needs no install), Docker, GitHub Actions, Azure Container Apps, Neon PostgreSQL |

## Parts of the application

| Package | Job | May use |
|---|---|---|
| `matching` | The matching rules. Plain Java without Spring or a database, so it can be tested alone and rewritten in Scala later | Only the JDK |
| `imports` | Reads CSV, XML and zip files, works out what is new, and saves it | `runs`, `history` |
| `runs` | Matches everything again, and saves only the results that changed | `matching` |
| `review` | Month overview, record table and details, notes, supplier list, and approved records that changed later | `history` |
| `approvals` | Approves records safely | `history` |
| `history` | Saves and shows history events | Nothing |
| `security` | Sign-in, roles, accounts, sessions and the record of access | `history`, `mail` |
| `mail` | Sends emails over SMTP | Nothing |
| `demo` | Sample data, sample files and the reset button. Off unless demo mode is on. Its part `generator` makes the test months, and the evaluation uses it too | `imports`, `history` |
| `common` | The error format, and small types such as the month and the signed-in user | Nothing |

All of them are below `lk.vatmatch`, and every package except `matching` may also use `common`. A test checks this table, so a shortcut between packages fails the build. The repository has `backend/`, `frontend/`, `deploy/`, `scripts/` and `docs/`. The React screens are built into the backend, so there is one thing to deploy.

### How the code is organised

These patterns are here because each solves a problem VatMatch has. They are also the ones to be able to explain.

| Pattern | Where | What it solves |
|---|---|---|
| Value object | `InvoiceNumber` in `matching` | Tidying and comparing live in one place, and cannot be skipped. The rule for amounts is in `Amounts` |
| Ordered rules | `LeftoverCheck` in `matching` | The six checks stand in one method, in the order of the specification, and the first one that applies decides |
| Strategy | `MatchingMethod`, with four implementations in the evaluation | Four methods are compared on the same data (Q6) |
| Plan, then write | `ImportPlan` in `imports` | What an upload would do is worked out in memory first, so it can be tested without a database and shown for confirmation (R2) |
| Writer classes | `PurchaseWriter`, `DocumentWriter` in `imports` | The SQL that saves an upload is in one place |
| Idempotent receiver | `approvals` | A repeated request returns the first answer (R15) |

The `matching` package was reserved for the author to write by hand in draft 1. That rule is lifted. An agent may write it, but its pull requests need an explanation, an independent review and tests before they count as done (see [the learning plan](plan/interview.md)).

## Files it reads

These are VatMatch's own rules for its input. They are not IRD rules, and passing them says nothing about legal compliance.

### Purchase records (R1, R2)

A UTF-8 CSV file for one month, which the preparer chooses when uploading. Example: [purchases.csv](samples/purchases.csv).

| Column | Rule |
|---|---|
| `record_ref` | The company's own reference, such as a voucher number. Up to 40 characters. Never used twice |
| `supplier_tin` | 9 digits |
| `supplier_name` | Not empty. Up to 200 characters |
| `invoice_number` | As the company typed it. Up to 40 characters, with at least one letter (A to Z) or digit |
| `invoice_date` | `2026-10-05` style, and a real date |
| `net_amount` | The amount without VAT. Above zero, at most 13 digits before the point and two after, no thousands separators |
| `vat_amount` | Same rule as `net_amount` |

Commas separate the columns, and quotes work as in any CSV file. Spaces around a value and empty lines are ignored. So is the invisible mark (BOM) that Excel puts at the start of a UTF-8 file.

These refuse the whole file, and nothing is saved: a wrong header, text that is not UTF-8, more than 10,000 rows, or a quote that is not closed in its own line. Such a quote would swallow the rows after it, and they would then look as if they were missing. The answer names the line. A bad row is rejected alone, also when its line has more than 2,000 characters, or when it has a control character or a quote inside a value. Three more cases need a rule:

- If several rows in the file share a `record_ref`, all of them are rejected, because VatMatch cannot know which one is right.
- If a `record_ref` already belongs to another month, the row is rejected.
- If there are rows but none is good, nothing in the month changes. The upload is still saved with every reason, because this is what happens when a spreadsheet rewrites all the dates.

When a month's file is uploaded again:

| The row | Not approved yet | Already approved |
|---|---|---|
| is new | Added | Does not apply |
| is unchanged | Nothing happens | Nothing happens |
| has changed | Updated | Rejected |
| is missing from the new file | Removed, once the preparer confirms how many | Kept |

A rejected row never counts as missing, so a typing mistake cannot remove a record. A file with only the header empties the month, after the same confirmation. That is also how an upload to the wrong month is taken back. To notice such a mistake early, the answer says how many good rows are dated in another month.

A supplier is its TIN. The name is only shown and never compared, so a different spelling is not a change. The latest upload decides which name is shown, also if it changes nothing else. Within one upload, the last name read wins.

### Supplier documents (R3, R4, R5)

UBL 2.1 XML, one document per file. Examples: [invoice.xml](samples/invoice.xml), [credit-note.xml](samples/credit-note.xml), and a zip with [14 documents](samples/supplier-documents.zip). All pass the official UBL 2.1 schema.

VatMatch checks the short contract below and not the whole UBL schema. UBL allows far more than VatMatch needs, and a full check would reject nothing that matters here. Tests use the official schema to prove that every sample and every made-up file is real UBL 2.1.

| Field | Where it is |
|---|---|
| Type | The outermost element, `Invoice` or `CreditNote`, in its UBL 2.1 namespace |
| Number | `ID`. Same rule as `invoice_number` above |
| Date | `IssueDate`, `2026-10-05` style |
| Currency | `DocumentCurrencyCode`, which must be `LKR` |
| Supplier name | `AccountingSupplierParty/Party/PartyName/Name` |
| Supplier TIN | `AccountingSupplierParty/Party/PartyTaxScheme/CompanyID` |
| Buyer TIN | `AccountingCustomerParty/Party/PartyTaxScheme/CompanyID`, which must be the company's own |
| Net amount | `LegalMonetaryTotal/TaxExclusiveAmount` |
| VAT amount | `TaxTotal/TaxAmount` |
| Invoice it reduces (credit notes only) | `BillingReference/InvoiceDocumentReference/ID` |

- Each field must appear exactly once at that path. `ID` also appears deeper in the document, so the reader follows the path one child at a time and never searches for a name.
- Every amount must say `currencyID="LKR"` and follow the amount rule above. If `TaxInclusiveAmount` is there, it must equal net plus VAT.
- Everything else in the file is ignored.

A document that was already received, with the same supplier, type and number, is ignored if its date, amounts and referenced invoice are the same, and rejected if they differ. If two files in one upload contradict each other, both are rejected. That way the result does not depend on their order in the zip.

A credit note is linked to its invoice by supplier and exact number, not by a database id. It can therefore arrive first, and is counted as soon as the invoice is there. Until then the overview counts it as waiting for its invoice, so a mistyped reference is not lost.

| Refuses the whole upload, and nothing is saved | Rejects only that file, with a reason |
|---|---|
| More than 20 MB, a damaged zip or one of a kind that the reader does not understand, more than 5,000 files, or more than 100 MB after unzipping | More than 1 MB after unzipping, broken or unsafe XML, anything that is not XML (including another zip), and everything the contract above does not allow |

Sizes are counted while reading, because a zip file can lie about its own. A zip is recognised by its first bytes and not by its name. Everything else is read as one XML file. How the parser is made safe is in [security.md](security.md#reading-xml-safely).

## Matching rules (R6 to R9)

The input is every unapproved purchase record, and every supplier invoice with the amounts left on it after credit notes. The output is one result for each record, and the invoices that are not in the company's records.

```java
record PurchaseLine(long id, String recordRef, String supplierTin, String invoiceNumber,
                    LocalDate invoiceDate, BigDecimal net, BigDecimal vat) {}

record InvoiceLine(long id, String supplierTin, String number, BigDecimal net, BigDecimal vat,
                   BigDecimal netLeft, BigDecimal vatLeft, boolean usedByApprovedRecord) {}

record MatchOutcome(long purchaseId, Reason reason, Difference difference,
                    Long invoiceId, List<Long> couldBeIds, int couldBe) {}

record Matching(List<MatchOutcome> outcomes, List<Long> unrecordedInvoiceIds) {}
```

`Difference` is `NET`, `VAT` or `BOTH`, and is only there when the result is Amount differs. It says which amounts are more than Rs 1.00 away from what is left on the invoice. If nothing is left, it is always `BOTH`.

### 1. Tidy the numbers

Split each invoice number into groups of letters (A to Z) and groups of digits (0 to 9), and ignore everything else. Use capitals, and drop zeros at the start of a digit group. A group of only zeros becomes `0`. `26OCT_COL_00125` becomes `26 · OCT · COL · 125`.

### 2. Compare two numbers

| Kind | Meaning | Examples for invoice `26OCT_COL_00125` |
|---|---|---|
| Same | All groups are equal | `26oct-col-125` |
| Short form | The record leaves out some groups. The others are in the same order, and the last group is equal | `COL-00125`, `125` |
| Mistyped | Same number of groups, and exactly one has one slip: a character changed, missing or extra, or two neighbours swapped | `26OCT_COL_00152` |

Amounts **agree** when something is left on the invoice, and net and VAT are each within Rs 1.00 of what is left. Something is left when both amounts left are above zero. An invoice that credit notes have used up is therefore never matched, not even to a record of a few cents.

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

If check 1 finds several invoices, the one whose number comes first in plain character order is named. Nothing in these rules may depend on a database id or on the order of arrival, because R9 promises the same answer in any order.

An invoice is **Not in your records** if it has VAT left to claim, no approved record has it, and no result names it, neither as its invoice nor as one it could be.

### 5. Say why

| Result | Reason | What the screen says | Who acts |
|---|---|---|---|
| Matched | `SAME_NUMBER` | The number and amounts are the same. | Approver |
| Matched | `SHORT_NUMBER` | Your number is a short form of 26OCT_KAN_00126, and the amounts agree. | Approver |
| Matched | `MISTYPED_NUMBER` | Your number is one slip away from 26OCT_COL_00131, the only invoice with this amount. | Approver |
| Amount differs | `AMOUNTS_DIFFER`, net | The number fits, but the supplier says Rs 15,000.00 and you say Rs 16,500.00. | Preparer, then supplier |
| Amount differs | `AMOUNTS_DIFFER`, VAT | The number fits, but the supplier says Rs 2,700.00 VAT and you say Rs 2,970.00 VAT. | Preparer, then supplier |
| Amount differs | `AMOUNTS_DIFFER`, both | The number fits, but the supplier says Rs 15,000.00 net and Rs 2,700.00 VAT, and you say Rs 16,500.00 net and Rs 2,970.00 VAT. | Preparer, then supplier |
| Amount differs | `CREDIT_NOTE_NOT_DEDUCTED` | A credit note took Rs 5,000.00 off this invoice. Your record has the full amount. | Preparer |
| Possible duplicate | `INVOICE_ALREADY_USED` | PV-1001 already uses this invoice. | Preparer |
| Unclear | `SEVERAL_INVOICES_FIT` | More than one invoice fits this record. | Preparer |
| Unclear | `SEVERAL_RECORDS_FIT` | More than one of your records could be this invoice. | Preparer |
| Unclear | `NUMBER_AND_AMOUNT_DISAGREE` | The number points to one invoice and the amount to another. | Preparer |
| Unclear | `OTHER_SUPPLIER_FITS` | Another supplier has an invoice with this number and amount. | Preparer |
| Unclear | `ONLY_AMOUNT_FITS` | An invoice has this amount, but its number is different. | Preparer |
| Not reported by supplier | `NOTHING_FOUND` | No invoice fits. Check your record first, then ask the supplier. | Preparer, then supplier |

`CREDIT_NOTE_NOT_DEDUCTED` applies when the invoice has a credit note and the record agrees with the full amounts from before it. For `AMOUNTS_DIFFER` the text names the net amount, the VAT or both, whichever differ. A credit note's sentence names the net amount it took off. The server writes these sentences, so every screen says the same thing.

The list for the supplier (R12) has its own sentences, because its reader is the supplier:

| Reason | In the supplier list |
|---|---|
| `AMOUNTS_DIFFER` | You reported Rs 15,000.00 net and Rs 2,700.00 VAT, with credit notes taken off. We recorded Rs 16,500.00 and Rs 2,970.00. Please check this invoice. |
| `NOTHING_FOUND` | We recorded this invoice, but we found nothing like it in what you reported. Please check whether you reported it. |

An Unclear record says how many invoices it could be, and keeps the first 20 of them for the screen, ordered by number and then by supplier TIN, in plain character order. Without this limit, a supplier with 5,000 invoices for the same amount could fill the database with 25 million rows. Whether an invoice is in the company's records is still worked out from all of them.

### Worked examples

`MatcherExamplesTest` checks these twelve results. The records are the ones in [purchases.csv](samples/purchases.csv), and the invoices and the credit note are in [supplier-documents.zip](samples/supplier-documents.zip), so the same twelve results can be checked in the running application. Supplier A is 999100001 and supplier B is 999100002.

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
| PV-1006 | A | 26OCT_COL_00140 | 40,000.00 | 7,200.00 | `CREDIT_NOTE_NOT_DEDUCTED`, both | 26OCT_COL_00140 |
| PV-1007 | A | 26OCT_COL_00150 | 16,500.00 | 2,970.00 | `AMOUNTS_DIFFER`, both | 26OCT_COL_00150 |
| PV-1008 | A | 26OCT_COL_00170 | 14,000.00 | 2,520.00 | `NUMBER_AND_AMOUNT_DISAGREE` | 26OCT_COL_00170 or 26OCT_COL_00171 |
| PV-1009 | B | 26OCT_GAL_00021 | 30,000.00 | 5,400.00 | `SEVERAL_INVOICES_FIT` | 26OCT_GAL_00011 or 26OCT_GAL_00012 |
| PV-1010 | A | INV 9913 | 9,000.00 | 1,620.00 | `ONLY_AMOUNT_FITS` | 26OCT_COL_00160 |
| PV-1011 | B | 26OCT_COL_00180 | 22,000.00 | 3,960.00 | `OTHER_SUPPLIER_FITS` | 26OCT_COL_00180 |
| PV-1012 | A | 26OCT_COL_00200 | 12,500.00 | 2,250.00 | `NOTHING_FOUND` | None |

26OCT_COL_00190 is Not in your records.

Two more examples cover the rules added in draft 2:

| Situation | Answer |
|---|---|
| A credit note takes the whole Rs 0.90 off an invoice, and a record for Rs 0.90 has its number | `CREDIT_NOTE_NOT_DEDUCTED`, both. Draft 1 would have matched it |
| Two used invoices, `A-1` and `A-01`, tidy to the same number, and a record has that number with other amounts | `INVOICE_ALREADY_USED`, naming `A-01`, whichever arrived first |

### What the trials showed

Throwaway scripts tried these rules on made-up months with known answers. They found far more true matches than comparing exact numbers, with far fewer wrong ones than a loose method. They also led to two rules: treat a used invoice as a possible duplicate in every round, and check other suppliers before saying a supplier has not reported an invoice.

Those scripts are not in this repository, so their numbers are kept only in [plan/review.md](plan/review.md#preliminary-numbers) and must not be quoted. The numbers that count come from [the evaluation](quality.md#matching-evaluation-q1-q2-q6), which anyone can repeat.

### Keeping it fast

Never compare every record with every invoice. Look invoices up by supplier and last number group, by supplier for the amounts (its invoices sorted by net and by VAT left), by the whole tidied number for the other-supplier check, and by the number with one character left out for a slip. The slowest months are those of one supplier with thousands of invoices, so the speed tests include several of them. The slowest one known has a different long number in every record ([what was measured](learn/matching.md)). The answer to a lookup is one bit for each invoice, not a list for each record, so memory does not grow with records times invoices.

## Database

[schema.sql](schema.sql) has every table, with comments.

```mermaid
erDiagram
    supplier ||--o{ purchase : "sold"
    supplier ||--o{ supplier_invoice : "reported"
    supplier ||--o{ credit_note : "reported"
    file_import ||--o{ purchase : "last changed"
    file_import ||--o{ supplier_invoice : "added"
    file_import ||--o{ credit_note : "added"
    file_import ||--o{ import_problem : "rejected"
    file_import ||--o{ record_change : "caused"
    purchase ||--o| match_result : "has"
    supplier_invoice |o--o{ match_result : "decides"
    match_result ||--o{ match_candidate : "could be"
    supplier_invoice ||--o{ match_candidate : "is one"
    approval ||--|{ approval_item : "contains"
    match_result ||--o| approval_item : "approved in"
    supplier_invoice ||--o| approval_item : "claimed in"
    app_user ||--o{ file_import : "uploaded"
    app_user ||--o{ approval : "approved"
    app_user ||--o{ review_note : "wrote"
```

`company` and `audit_event` stand alone in this picture. `record_change` and `review_note` keep the record's reference as text, so they outlive a record that is removed. `unrecorded_invoice` is not in the picture. It lists the supplier invoices that fit no record, and points to `supplier_invoice`.

The database itself guarantees these, so a bug in the Java code cannot break them:

- An invoice is matched to at most one record.
- A record is approved once, and an invoice is claimed once.
- Only a matched record can be approved, together with the invoice it matched, and it stays matched afterwards.
- Only a preparer imports, and only an approver approves. Someone who has done one cannot be given the other role.
- Supplier documents, imports with their problems, notes, approvals and history cannot be changed or deleted row by row. Neither can the values of an approved record.
- A result that says that nothing is left on its invoice cannot be Matched.
- Money is stored as decimal numbers with two places, never as floating point.

It cannot know whether a match is right, or whether the amounts left were worked out correctly. Tests prove that.

Two numbers make safe approval possible. `company.current_run` counts the runs. `match_result.changed_in_run` is the last run that changed that result.

## Accounts and sign-in, step by step (R23 to R27)

Version 1.1 replaces the sign-in of version 1. Every account takes the same path, also the demo accounts, so there is no second path that could be used to get around the code.

```mermaid
sequenceDiagram
    participant P as Person
    participant S as Server
    participant M as Mailbox
    P->>S: email and password
    S-->>M: 6-digit code
    S->>P: "We sent a code to n***@example.com"
    P->>S: the code
    S->>P: signed in
```

1. **`POST /api/sign-in`** counts the attempt, checks the limits and then the password. An unknown address, a wrong password, an invited and a disabled account get the same answer, and each costs one BCrypt comparison, if needed with a made-up hash. If all is right, the server saves a pending sign-in and answers 202. The browser gets 32 random bytes in the cookie `VATMATCH_SIGN_IN` (`HttpOnly`, `Secure`, `SameSite=Strict`, path `/api/sign-in`). This is not a session, so no other address accepts it.
2. **The code** comes from `SecureRandom`. The database keeps only hashes: SHA-256 of the cookie value, and SHA-256 of the cookie value together with the code. Somebody who reads the database can therefore not try out all codes.
3. **`POST /api/sign-in/code`** first counts the try with one `UPDATE` that is committed even if the code is wrong. It then locks the account's row, checks that the account is still active and has the `auth_version` that the password step saw, and deletes the pending row if the code is right. Only the request whose `DELETE` removed the row gets a session, with a new session id and a new CSRF token, as in version 1.
4. **`POST /api/sign-in/resend`** puts a new code in the same pending sign-in and gives it a new 10 minutes. The five tries are not given back. It works at most three times and not within 30 seconds.

Expired pending rows are deleted whenever somebody starts a sign-in.

**Demo accounts** have addresses that end in `.example`, which nobody can own. Nothing is sent to them. The answer carries the code, and the screen shows it as the email that would have been sent. The server adds it only for accounts marked `demo`, which can sign in only in demo mode. So a visitor sees the real steps and needs no mailbox.

**Links to choose a password.** An invitation and "Forgot your password?" use the same kind of link. It has 32 random bytes after the `#`, so the value never reaches a log or a `Referer` header, and the database keeps its hash. It works once, for 7 days after an invitation and for 1 hour otherwise. A person has at most one link, and a newer one replaces it. A new link for an invited person always works for 7 days, so nobody can shorten an invitation by asking for a link. Opening the page changes nothing, because mail programs open links to check them. Only sending the form uses the link. Somebody whose invitation has ended can use "Forgot your password?" to get a new link. A disabled person gets none, and an older link of a disabled person is refused.

**States of an account.** `INVITED` has no password yet, `ACTIVE` can sign in, `DISABLED` cannot. Choosing a password locks the account's row, checks the state again, and makes an invited account active. Enabling somebody who never chose a password makes the account `INVITED` again. Disabling an account locks all administrator rows first and is refused for the last active administrator, so two administrators cannot disable each other at the same moment. Accounts are never deleted, because history, imports and approvals name them.

**The first administrator** comes from the setting `VATMATCH_ADMIN_EMAIL`. The account is created as invited at the start, if no account has that address, with the username `admin` and the name "Administrator". If a preparer or approver already has the address, the start fails with one sentence, because nobody has two roles. The person then uses "Forgot your password?" to get the link. No password is ever in a setting.

**Names.** Everybody sees a person's username and display name in the history, so the username is never the email address. The administrator types both with the invitation.

**Passwords** have at least 12 characters and at most 72 bytes, which is the limit of BCrypt. They may not contain the address or the username, and common passwords are refused from a list in the application. There are no rules about symbols, and a password never expires (NIST SP 800-63B). Changing it needs the current one, and wrong ones count like a wrong password at the sign-in.

**Sessions** are kept in PostgreSQL with Spring Session, so they survive a restart and a sleeping application. They end after 30 idle minutes and at the latest after 12 hours. A session holds only the id of the account and its `auth_version`. Every request reads the account, and a session with another version, or of an account that is not active, counts as signed out. Disabling, a new password and "Sign out everywhere" raise the version, delete the pending sign-ins and the link, and so also stop a sign-in that is under way. Expired sessions are deleted when somebody signs in. The timer of Spring Session is switched off, because it would keep the database awake.

**Limits.** Each row is a counter in the table `attempt_count`, raised with one `INSERT ... ON CONFLICT DO UPDATE ... RETURNING` before the work starts. So many requests at once cannot all see zero, and a restart forgets nothing. The counter is committed before the password or the code is compared. If it is right, only the one that this request added is taken back, and the counter is never set to zero. Only a new password does that, for the two limits of its account. Rows whose time is over are deleted when somebody starts a sign-in. A network address is the full IPv4 address or the first 64 bits of an IPv6 address. Every limit is a setting, so tests can use small numbers.

| What is counted | Limit | Answer above it |
|---|---|---|
| Wrong passwords for one email address from one network address | 5 in 15 minutes | 429 with `Retry-After` |
| Wrong passwords from one network address | 30 in 15 minutes | 429 with `Retry-After` |
| Sign-ins started from one network address, right or wrong | 120 in 15 minutes | 429 with `Retry-After` |
| Wrong codes for one account from everywhere | 30 in 24 hours | 429 with `Retry-After` |
| Codes sent to one account | 10 in 1 hour | 429 with `Retry-After` |
| Password links for one account | 3 in 1 hour | 202 as always, and nothing is sent |
| Password links asked for from one network address | 10 in 1 hour | 429 with `Retry-After` |

The two limits for one account from everywhere need the right password first. Somebody who has it could use them to keep the owner out, but a new password resets both, and then the stolen one is worth nothing. They do not count for demo accounts. There is no limit for wrong passwords from everywhere, because a stranger could use it to lock a person out. The code is what stops a guess that is spread over many addresses.

**Email** is sent over SMTP after the transaction has been committed and outside the request, so the time of an answer does not show whether an address exists. If sending fails, the log says so without the address, and the person can ask again. Without the mail settings, an application outside demo mode does not start. In demo mode it starts, `GET /api/info` says `mail: false`, and only the demo accounts can sign in. On the development PC, Mailpit in `compose.yaml` catches every email at <http://localhost:8025>.

**`access_event`** is not part of the history. The history belongs to the records, both roles read it, and a reset empties it. Access events are append-only, except that rows older than 90 days, and the oldest above 50,000, are deleted when a new one is written. Events of demo accounts have their own number, 5,000, so visitors cannot push out the events of real people. An event has its time, its kind, the account if there is one, and the network address. It never has the text that was typed, because people sometimes type a password there. A request that a limit refuses is not written. Only administrators see the network addresses.

The new tables and columns. Times are `timestamptz`, and hashes are `bytea` with 32 bytes:

| Table | Columns |
|---|---|
| `app_user`, new columns | `email` (may be empty, unique in lower case), `state` (default `ACTIVE`), `demo` (default false), `auth_version` (default 0). `password_hash` may be empty, but only while the state is not `ACTIVE`. `role` also allows `ADMIN` |
| `pending_sign_in` | `token_hash` (key), `user_id`, `auth_version`, `code_hash`, `tries`, `codes_sent`, `last_sent_at`, `expires_at` |
| `password_link` | `user_id` (key, so there is one for each person), `token_hash` (unique), `expires_at` |
| `attempt_count` | `kind`, `subject_hash`, `window_start` (key together), `attempts` |
| `access_event` | `id`, `occurred_at`, `kind`, `user_id` (may be empty), `by_user_id` (the administrator, may be empty), `network_address` |
| `spring_session`, `spring_session_attributes` | As Spring Session delivers them for PostgreSQL |

**Going back to 1.0.0** must work on the same database, so every migration of version 1.1 follows three rules. A new column of an old table may be empty or has a default. No new table has a foreign key to a table that the reset empties, because PostgreSQL then refuses the `TRUNCATE` of 1.0.0, and it would not start. Nothing that 1.0.0 reads may have a value that it does not know. One exception is accepted: after the preparer finished an adjustment (R16), the History page of 1.0.0 fails until the next reset. In demo mode that is the first start more than 20 hours after the last one. Without demo mode it stays.

## When the application starts

It answers no request before these steps are done, in this order:

1. Flyway creates the tables, or brings them up to date.
2. An empty database gets its one `company` row from the settings `VATMATCH_COMPANY_TIN` and `VATMATCH_COMPANY_NAME`. If a different TIN is already saved, the application stops, because every saved supplier document was checked against the saved one.
3. In version 1.1, the demo accounts are created in demo mode, and the first administrator from `VATMATCH_ADMIN_EMAIL`. A start never changes a password that a person chose. Until VM-83 has removed the old sign-in, the next sentences are also still true. The two accounts are created, one for each role, or get the password of the current settings. With demo mode these are the demo accounts, whose passwords are public on purpose. Without it, the accounts are called `preparer` and `approver`, and their BCrypt hashes come from `VATMATCH_PREPARER_HASH` and `VATMATCH_APPROVER_HASH`. Accounts that do not belong to the current mode cannot sign in, so switching demo mode off also closes the public accounts.
4. With demo mode, the application checks whether it has to [reset itself](#resetting-the-demo-step-by-step-r19).

If a setting of the company or the accounts is missing or cannot be right, the application stops with one sentence that names the setting, and never shows its value. On the development PC no setting is needed: a local profile has the made-up company, demo mode, and the address of the database in `compose.yaml`.

The settings are listed in [delivery.md](delivery.md#where-it-runs).

## Importing, step by step (R1 to R6, R22)

1. Read and check the whole upload before touching the database. Keep only the fields above from each file, not the file itself.
2. Start a transaction and lock the `company` row. Every import, approval and reset takes this lock, so they happen one at a time. In demo mode a note takes it too, so that two notes cannot both pass the limits of the demo, and it answers 503 when the wait ends.
3. Compare the upload with what is saved, and work out the plan: what to add, change, remove, ignore and reject. If a purchase file would remove records and the preparer has not confirmed that number, stop and ask. If the plan would take a demo above its limits, refuse the upload. Without demo mode there are no such limits ([T21](security.md#threats)).
4. If the plan changes nothing, save the supplier names and the import with the current run number, its counts and its problems, and go to step 8. No new run starts, so an approver's open list stays valid.
5. Save the import with its counts and problems and the next run number, then what is new, changed or removed.
6. Match all unapproved records again. Compare the new results with the saved ones, and write only those that changed, with the new run number. Bring `unrecorded_invoice` up to date.
7. Add one `record_change` row for each record that was removed, or whose version changed. A version is what [api.yaml](api.yaml) calls `RecordVersion`: the values, the result, and what is left on its invoice. The row holds the version before and after. Update `current_run`.
8. Save a history event with the counts for each result and the number of new credit notes, and commit.

If any step fails, nothing is saved. A result counts as changed if its reason, difference, invoice, possible invoices or invoice amounts are different, or if the purchase record itself changed. This is the meaning for `changed_in_run` and safe approval. A note (R21) uses a narrower one: the result itself is different, or the record was removed.

Details that are easy to get wrong:

- **Delete changed results first, then insert the new ones.** The rule that an invoice has one match is checked row by row. If PV-2 takes over an invoice from PV-1, writing PV-2 first fails. So `Rematch` deletes the changed results first and then inserts the new ones.
- **Ids come from database sequences in blocks of 50.** The rows are saved in batches, so there can be gaps between the ids.
- **A record's first result needs no `record_change` row.** It is the "before" of its first change, or the current result. This keeps a first import of 5,000 records from writing 5,000 extra rows.
- **More possible invoices alone add no `record_change` row.** The result gets the new run number, because the approver should not rely on an old list. But both versions would look the same, and one new invoice with a common amount could write thousands of such rows.
- **A refused file is still history.** The import is undone, so its `IMPORT_REFUSED` event needs a transaction of its own. Asking whether records may be removed is a question and not a refusal, so it writes no event.
- **The demo checks its limits of notes and history events first.** In demo mode, a note that would be the 51st of its record gets 507 `DEMO_FULL`, and so does any import, note or approval that would pass 20,000 history events. Nothing is carried out or judged, so there is no event to keep. Every action that is carried out, or refused for another reason, keeps its event.
- **A waiting import gives up after 10 seconds** if another one holds the lock, and the answer is 503 with `Retry-After`.

## Approving, step by step (R13 to R16)

Every result remembers the last run that changed it, and the screen remembers which run it showed. An approval goes through only if nothing selected has changed since.

| Time | What happens | Current run |
|---|---|---|
| 10:00 | The approver opens the list. PV-1006 is Matched | 17 |
| 10:05 | The preparer imports a credit note, so PV-1006 becomes Amount differs | 18 |
| 10:06 | The approver clicks Approve, and the request says the list was from run 17 | 18 |
| 10:06 | PV-1006 changed in run 18, so nothing is approved and the screen points to PV-1006 | 18 |

The server first checks the request itself: 1 to 5,000 different ids, and a run number of 1 or more. Then it does this in one transaction, at PostgreSQL's normal isolation level (`READ COMMITTED`):

1. Lock the `company` row, waiting at most 10 seconds.
2. Look for the request key. If this approval was already saved, return the same answer. If the key belongs to a different request or another user, refuse.
3. Refuse a run that does not exist yet, with 400 INVALID_REQUEST. This comes after the lock, because only then is the current run number certain.
4. Find the selected records that cannot be approved. If there are any, refuse and list them.

```sql
SELECT s.id AS purchase_id, p.record_ref,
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

5. Save the approval and its records. If the number saved is not the number selected, undo everything.

```sql
INSERT INTO approval_item (purchase_id, invoice_id, approval_id, net, vat)
SELECT purchase_id, invoice_id, :approvalId, net_left, vat_left
FROM match_result
WHERE purchase_id = ANY(:ids) AND result = 'MATCHED' AND changed_in_run <= :viewedRun;
```

6. Save a history event and commit.

Details that are easy to get wrong:

- **Do not raise the isolation level.** With `REPEATABLE READ`, a transaction that waited for the lock still sees the data from before the wait, and misses the approval it waited for. A test on PostgreSQL 18 showed this.
- **Lock first, then read.** Otherwise the code may use rows that it read before an import changed them.
- **Read the run number before the rows** when a list is loaded. If an import finishes in between, the list looks older than it is, which is safe. The other way round, someone could approve a change they never saw.
- **Save the supplier's amounts**, after credit notes, not the ones the company typed. They can differ by up to a rupee for each record, so the approver's list, total and dialog show the same amounts that will be saved. The API calls them the VAT to claim.
- **A refused approval is undone**, so its history event is saved in a second transaction, after the first has ended and released the lock.
- **A refusal because of the role never reaches this code.** Spring Security answers 403, and its handler writes the history event. A request without the CSRF token ends in the same handler, but it says nothing about the role. It gets its own code and no event.
- **A credit note after approval** changes nothing that was saved. The record is listed because the approved amounts no longer equal what is left on the invoice.

Approving does not start a new run, because it does not change any other record's result. The evaluation tests that claim on every made-up month.

## Resetting the demo, step by step (R19)

Only in demo mode. Any signed-in preparer or approver can press the button, but not an administrator, who changes no records. The application also resets by itself when it starts and the last reset is more than 20 hours old, or when there has been none. It is 20 hours and not 24, so that the [daily check](delivery.md#watching-it-run) wakes the application and does this, and not the first visitor of the day.

In one transaction:

1. Lock the `company` row, like every import and approval. For the automatic reset, check only now how old the last one is.
2. Empty every table in [schema.sql](schema.sql) except `app_user`, `company` and the [tables of the sign-in](#accounts-and-sign-in-step-by-step-r23-to-r27) with a single `TRUNCATE`. Name them one by one: Flyway's own table must keep its rows, or the next start would try to create everything again. **The run counter and the sequences go on counting.** So an old list, an old record id or an old request key can never fit the new data, and approving from a list that was open before the reset gets 409.
3. Save a `DEMO_RESET` event with the visitor's name, or `system` for the automatic one.
4. Import the sample month through the same code as an upload, in the name of the demo preparer, because the database lets nobody else import. This starts new runs.

The sample month is September 2026. The generator makes it with 2,000 records of the typical kind, which is enough to show bulk approval and small enough for a quick reset, and with suppliers that appear nowhere else. The files a visitor can download are [purchases.csv](samples/purchases.csv) and [supplier-documents.zip](samples/supplier-documents.zip) for October 2026. After a reset, uploading them removes nothing and gives the [twelve results](#worked-examples) of this document.

## API

[api.yaml](api.yaml) is the contract. The screens were built against it before the server was finished, and a test fails if the server's own description differs from it. `{month}` is written like `2026-10`.

| Request | Who | What it does |
|---|---|---|
| `GET /api/info` | Everyone | Version, and the demo accounts when demo mode is on (R19) |
| `POST /api/login` | Everyone | Sign in (R17) |
| `POST /api/logout`, `GET /api/me` | Both | Sign out, and see who is signed in (R17) |
| `POST /api/sign-in`, `POST /api/sign-in/code`, `POST /api/sign-in/resend` | Everyone | Sign in with a password and a code. Replaces `POST /api/login` in version 1.1 (R23, R26) |
| `POST /api/password-link` | Everyone | Ask for a link to choose a new password. Always 202, also for an unknown address (R24) |
| `POST /api/password` | Everyone with a link | Choose a password with the value of an invitation or password link (R24) |
| `PUT /api/me/password`, `POST /api/me/sign-out-everywhere` | Signed in, not a demo account | Change the own password, and end all sessions (R24) |
| `GET /api/people`, `POST /api/people`, `POST /api/people/{id}/invitation`, `POST /api/people/{id}/disable`, `POST /api/people/{id}/enable` | Administrator | See, invite, disable and enable people (R25) |
| `GET /api/access-events` | Administrator | Who signed in, or tried to, and when, newest first (R27) |
| `GET /api/months` | Both | The months that have records |
| `GET /api/months/{month}/suppliers` | Both | The month's suppliers, for the filter (R11) |
| `GET /api/months/{month}/overview` | Both | Everything on the Month screen (R10) |
| `POST /api/months/{month}/purchases?confirmedRemovals=12` | Preparer | Upload a month's purchase records (R1, R2) |
| `POST /api/supplier-documents` | Preparer | Upload XML or a zip (R3 to R5) |
| `GET /api/imports`, `GET /api/imports/{id}/problems` | Both | Past uploads, and what was rejected in one of them |
| `GET /api/months/{month}/records` | Both | One page of records, filtered, searched and sorted (R11) |
| `GET /api/months/{month}/record-ids` | Approver | The ids of the matched records that fit the filter, at most 5,000 with the largest VAT first, and their VAT to claim, for Select all |
| `GET /api/records/{id}` | Both | Both sides of one record, the reason, notes and earlier versions (R11, R21, R22) |
| `GET /api/record-history?recordRef=PV-1006` | Both | Notes and earlier versions by reference, also after the record was removed (R22) |
| `POST /api/records/{id}/notes` | Preparer | Add a note to a mismatch (R21) |
| `GET /api/unrecorded-invoices` | Both | Invoices that are not in your records (R7) |
| `GET /api/waiting-credit-notes` | Both | Credit notes whose invoice has not arrived (R5) |
| `GET /api/months/{month}/supplier-list`, and the same with `.csv` | Both | What each supplier needs to check, for all suppliers or for one (R12) |
| `POST /api/approvals` | Approver | Approve records (R13 to R15) |
| `GET /api/approvals/changed-later` | Both | Approved records that need an adjustment, for all months or for one (R16) |
| `GET /api/history` | Both | History, newest first (R18) |
| `GET /api/demo/samples`, `GET /api/demo/samples/{name}`, `POST /api/demo/reset` | Both, in demo mode | Sample files and reset (R19) |

An approval looks like this. The browser makes one key for each decision to approve, and sends the same key if it has to try again. A request that is safe to repeat like this is called idempotent.

```http
POST /api/approvals
Idempotency-Key: 00000000-0000-4000-8000-000000000017

{ "viewedRun": 17, "recordIds": [1051, 1052, 1053] }
```

| Answer | Meaning |
|---|---|
| 201 | Approved |
| 200 | This was already approved with the same key. The body is the first answer. This comes before any limit is checked |
| 400 | Nothing selected, more than 5,000 selected, the same record twice, or a run number that does not exist yet |
| 403 | Not an approver |
| 409 | Something changed. The body lists the records and why |
| 413 | The body is larger than 256 KB (262,144 bytes) |
| 422 | The key was already used for a different request |
| 503 | An import is still running. Try again with the same key |
| 507 | The demo is full: it already keeps 20,000 history events. Nothing was approved. A reset empties it |

Errors use the standard problem format (RFC 9457), with a `code` that tests and screens can rely on. Money is sent as text with two decimals, such as `"1800.00"`, because JavaScript numbers are not exact. The browser turns it into whole cents before adding.

## Screens

| Screen | What it is for |
|---|---|
| Sign in | Email and password, then the code. A link leads to "Explore the demo" and one to "Forgot your password?" |
| Explore the demo | Only in demo mode: what each role does, one button for each, and the code that would have been sent |
| Choose a password | Opened from an invitation or a password link |
| Your account | Name, role, what the role may do, change the password, sign out everywhere, and the version of the application |
| People | For the administrator: accounts, invitations and the latest access events |
| Help | The steps of a month, the columns of the purchase file, and what each result means |
| Month | Records and VAT for each result, waiting for approval, approved, uploads, and warnings |
| Records | Filter, search, compare both sides, select and approve |
| Record | Both sides next to each other, the reason, notes, and earlier versions |
| Suppliers | What each supplier needs to check, with one download for each supplier |
| Not in your records | Supplier invoices that fit none of the records (R7), and credit notes that wait for their invoice (R5) |
| Approved, changed later | Approved records that a later credit note changed, and that need an adjustment (R16) |
| Imports | What each upload added, changed, removed and rejected |
| History | Who did what, and when. Searching for a record's reference shows its earlier versions, also after it was removed |

The frame. A navy strip at the top of every screen has the honesty line and, in the demo, the button that resets it. After signing in, a navy menu stands on the left. The page next to it is light grey, and lists, tables and forms stand on white cards. Its first part is the month list with Month, Records and Suppliers, which are about the chosen month. Its second part is labelled "All months" and has Not in your records, Imports and History, which belong to no month. Below them are the role, the name and the button to sign out. On a narrow window the same menu stands above the page.

The month list. After signing in, the menu of every screen has a list labelled "Month" with the months of `GET /api/months`, newest first, each written as "October 2026". It is a plain list of the browser, so it works with the keyboard. Choosing a month opens its Month screen.

The drawings below are sketches. The words on the screens can differ.

- **Which month it shows:** a month in the address always decides, also one that is not in the list yet, which then takes its place in the order. Without one, it shows the month the visitor last opened, chose or uploaded, if that month still exists. Otherwise it shows the newest month.
- **Across the screens:** the links to Month, Records and Suppliers use that month. Not in your records, Imports and History belong to no month, so going there and back keeps it.
- **When it changes by itself:** after an upload of purchase records it becomes the month of that upload. A reset of the demo forgets the choice, and so does signing out.
- **Going back:** choosing a month while on a Month screen replaces that step in the browser's history, because some browsers choose every month in between when the arrow keys move through a closed list. From any other screen it adds a step, so Back returns there.
- **While the months load,** or when they cannot be loaded or there are none yet, the menu shows a line of text in place of the list. When the address names a month, the list still shows, with that month as its only entry until the others arrive, or as its only entry if they cannot be loaded.

The sample purchase file is for October 2026, so choosing it with the button of the demo sets the month of the upload to October 2026, which the visitor can still change. A file from the visitor's own computer leaves the month as it is. The upload dialog also has a link to download each sample file (R19), so that a visitor can open it, or change it and upload their own version.

The Month screen. Every number is a link to the records behind it.

```text
Made-up data. Not connected to any tax system. Not affiliated with the IRD.         [Reset the demo]
----------------------------------------------------------------------------------------------------
VatMatch               October 2026               [Upload purchase records] [Upload supplier invoices]
Month [ October 2026 ] List from run 17
  Month                [##### approved #####|######## waiting for approval ########|# in mismatches #]
  Records              Approved               Waiting for approval         In mismatches
  Suppliers            Rs 11,697,631.01       Rs 31,204,118.20             Rs 2,118,340.75
All months             640 records            4,412 records                409 records
  Not in your records
  Imports              Mismatches by result                       Other things to look at
  History              Amount differs      120   Rs 812,400.10    Not in your records: 38 invoices
                         net 14, VAT 9, both 97                   Credit notes waiting: 2
                       Possible duplicate   41   Rs 219,300.00    Approved, changed later: 0
Preparer: Nimal (demo) Not reported        160   Rs 861,940.65
[Sign out]             Unclear              88   Rs 224,700.00    Latest uploads
```

The bar shows how the records are split over the three groups below it, by their number. The groups name the numbers, so the bar is hidden from a screen reader. Approved and Waiting for approval show the VAT to claim, which comes from the suppliers' documents. The other amounts are the company's own, because they are the ones in question. In place of the two upload buttons, an approver has one button, "Check and approve", which opens the matched records that wait. When none waits, the button is not there.

The Records screen for an approver:

```text
Records, October 2026
List from run 17
All results | Matched 4,412 | All mismatches 409 | Amount differs 120 | Possible duplicate 41 | ...
Search [ record or invoice number ] [Search]   Supplier [ all ]   Approval [ ]   Sort [ VAT, largest first ]

[Select all matched records]  4,412 records selected. VAT to claim: Rs 31,204,118.20.   [Clear] [Approve]
----------------------------------------------------------------------------------------------------
[x] PV-1001  Sample Paper  26OCT_COL_00125   5 Oct 2026   Rs  1,800.00   Matched: same number
[x] PV-1003  Sample Paper  126               6 Oct 2026   Rs  1,440.00   Matched: short form of 26OCT_KAN_00126
[x] PV-1004  Sample Paper  26OCT_COL_00113   7 Oct 2026   Rs 10,800.00   Matched: one slip from 26OCT_COL_00131
```

On a wide window the line with the selection and the headings of the table stay in sight while the list scrolls, so an approver always sees what is selected.

The Record screen for a mismatch:

```text
Record PV-1006
Amount differs   Sample Paper Supplies (Pvt) Ltd, TIN 999100001                Notes
                                                                               (o) Asked the supplier
A credit note took Rs 5,000.00 off this invoice. Your record has the           (o) Fixing our books
full amount.                                                                   (o) No action   (o) Other
                                                                               Comment [            ]
                       Your books     Supplier, after credit notes             [Save the note]
Invoice number    26OCT_COL_00140  =  26OCT_COL_00140
Date                  12 Oct 2026  =  12 Oct 2026                              Earlier versions
Net                  Rs 40,000.00  ≠  Rs 35,000.00 (40,000.00 less 5,000.00)   Run 18: The result changed
VAT                   Rs 7,200.00  ≠  Rs 6,300.00 (7,200.00 less 900.00)       Matched became Amount differs
```

Both sides meet at a sign. The signs follow the matching rules, whatever the result of the record is. `=` means the same. `≈` in teal is a small difference that the rules accept: a number that is a short form, written differently or one slip away, or an amount within Rs 1.00. `≠` marks an amount in red that is further away, or any amount when nothing is left on the invoice. A dash stands where there is no invoice, and where only the dates differ, because the date does not decide whether an invoice fits. When a number has one slip, the characters that differ are marked in teal in both numbers, without what the rules ignore. The signs are for the eye only, because both values stand next to them as text.

How it must behave:

- **One run at a time.** The approval sends the run of the list on the screen. If any answer comes from another run, the screen says so, clears the selection and starts again from the first page. The list is refreshed when the window gets focus again and the data is older than 30 seconds. There is no timer, because a timer would keep the free database awake all day.
- **Before approving**, a dialog repeats the number of records and the VAT to claim, which is exactly the total that will be saved. After a refusal, the list shows the changed records first, each with its reason.
- **Results** always have an icon and a word, never only a colour. The pairs below are above the 4.5:1 that WCAG AA asks for, and a unit test measures them.

| Result | Text on background | Contrast |
|---|---|---|
| Matched, Approved | `green-ink` on `green-soft` | 5.4 |
| Amount differs, Not reported by supplier | `red-ink` on `red-soft` | 5.5 |
| Possible duplicate, Unclear | `amber-ink` on `amber-soft` | 6.3 |

- **Colour theme.** Gayashan chose it on 1 January 2027. The names are those in `frontend/src/index.css`.

| Colour | Hex | Use |
|---|---|---|
| Navy `navy` | `#0B1F3B` | The strip, the menu, the sign-in picture and the page titles |
| Blue `blue` | `#0F76E6` | Buttons, links, the ring of the focus and the logo |
| Teal `teal` | `#0D9488` | Accent and highlight: the chosen screen, tab and rows, and a small difference that the rules accept |
| Light grey `canvas` | `#F8FAFC` | The page |
| White `white` | `#FFFFFF` | Cards and tables |
| Slate `ink` | `#1E293B` | Text |
| Green `green` | `#16A34A` | Matched and approved |
| Amber `amber` | `#D97706` | Waits for a person: waiting for approval, possible duplicate, unclear, changed after approval, and warnings |
| Red `red` | `#DC2626` | The sides do not agree, an error, or a button that removes something |

- **Darker shades for words.** White on `blue` has a contrast of 4.4, `green` on white 3.3 and `amber` on white 3.2, which is too little for small text. So words in these colours use a darker shade whose name ends in `-ink`, and a button with white words uses `blue-fill`, `#0E70DA`. Bars, signs and lines use the colours of the theme as they are.
- **Type.** The fonts are those of the visitor's system, so no font is loaded. Figures have equal width, and invoice numbers have a font in which every sign has equal width, because people compare them sign by sign.
- **Every screen has four states:** loading, empty with a next step, error with a retry, and data. An expired session leads to the sign-in screen and back. In the dialogs for uploading, approving and resetting, a message with a link to the sign-in screen appears instead.
- **Keyboard:** everything is reachable with Tab in reading order, focus is visible, Escape closes a dialog, and focus returns to the button that opened it.
- **Reload and bookmarks:** every screen has its own address. The server answers an address that is neither a file nor below `/api` with the page itself, and the page then opens the right screen. An unknown address below `/api` never gets the page.
- **Width:** designed for a laptop. Sign in, Month and Record are made to fit a phone, and the long lists scroll sideways in their own box, because a visitor may open the link from a phone. No automatic test uses the size of a phone.
- **Demo mode (R19)** adds three things: a button for each role on the sign-in screen, the sample files next to the file field in both upload dialogs, and **Reset the demo** on every page after signing in. The reset asks once and says that everybody's uploads go. Then it opens the Month screen of the newest month.
- **Honesty line:** every screen shows the sentence from R20. The upload screen adds: "Upload made-up data only. Other visitors can see what you upload."

## What changed in draft 2

| Change | Why |
|---|---|
| The rule that the author writes `matching` by hand is gone | The brief lifts it, and asks for explanations, reviews and tests instead |
| An invoice with nothing left never matches. Ties are settled by invoice number. A group of zeros becomes `0` | 542,672 random cases found 18,451 where draft 1 matched a fully credited invoice, and 7 where the answer depended on order. The corrected rules had neither in 543,327 cases |
| `Difference` says net, VAT or both | R6 and R10 |
| A list of possible invoices has at most 20 entries, and the matcher says which invoices are not in the records | A test with one supplier and one amount for 1,000 records and 1,000 invoices wrote a million rows |
| The approver sees and confirms the supplier's amounts, the VAT to claim | Draft 1 showed one total and saved another. They could differ by a rupee for each record |
| An upload that changes nothing starts no run | It would have cleared the approver's selection for no reason |
| How the demo is reset, step by step | Draft 1 only named the button |
| New package `runs`, and a table of which package may use which | Imports and matching can be built by two agents at once |
| CSV: BOM, encoding, open quotes, row limit, repeated and foreign references, amount size | Draft 1 did not say what happens |
| XML: namespace, currency on amounts, total check, contradicting files, direct children only | Draft 1 did not say what happens. `ID` appears several times in a UBL file |
| Database: roles, matched pairs, supplier documents and approved records are now protected by constraints | Tests on PostgreSQL 18 showed that draft 1 let a preparer be saved as the approver, and let supplier invoices be overwritten |
| New tables `record_change` and `review_note` | R21 and R22 |
| New screen for what is not in the records, and places for the reset button and the sample files | R5, R7 and R19 |
| What happens when the application starts | Draft 1 did not say where the company and the first accounts come from |
| Approving: isolation level, lock timeout, repeated ids, key tied to the user | Tests with two sessions at once, which draft 1 had not run |
| API: `info`, `notes`, `record-history`, `suppliers`, `waiting-credit-notes`, `imports/{id}/problems`, `samples`, search and filters. Money as text | R5, R10, R11, R19, R21, R22 |
| ESLint replaced by Oxlint, springdoc 3.3.0 by 3.3.1 | typescript-eslint and TypeScript 7 cannot be installed together |
| Trial numbers moved out | The scripts behind them are not in the repository |
| Security, tests, delivery and decisions have their own documents | They grew, and different agents need them |
