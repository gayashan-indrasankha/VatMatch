# VatMatch: requirements

Draft 1, 23 December 2026. How it will be built is in [design.md](design.md).

VatMatch is a web app that checks a company's purchase records against the VAT invoices its suppliers have reported. It explains every mismatch, and lets an approver approve the safe records in bulk.

Everything in it is made up. It is not connected to the Inland Revenue Department (IRD) or to any other tax system.

## The problem

Sri Lanka is introducing a national e-invoicing system. Before a buyer can claim back the VAT on an invoice, they have to review and approve the record their supplier sent. They can do this one at a time or in bulk, up to 5,000 at once ([IRD notice, 4 May 2026](https://www.ird.gov.lk/en/Lists/Latest%20News%20%20Notices/Attachments/781/PN_VAT_2026-03_E.pdf)).

Bulk approval is only safe if someone has checked the records first, and that is slow by hand because:

- the same invoice number is often written differently in the two systems
- a supplier may send a credit note after the invoice was recorded
- an invoice may be recorded twice, or under the wrong supplier
- some suppliers have not reported the invoice at all

A wrong approval claims the wrong amount of tax. A missed invoice leaves money unclaimed.

## Words used here

| Word | Meaning |
|---|---|
| Purchase record | One line in the company's own books |
| Supplier invoice | The VAT invoice the supplier reported |
| Credit note | A supplier's document that reduces an earlier invoice |
| TIN | The 9-digit number that identifies a taxpayer |
| Result | What VatMatch decided about one purchase record |
| Run | One round of matching. Every import starts a new one |

## Who uses it

- The **preparer** uploads files, works through the mismatches and tells suppliers what to check.
- The **approver** checks the matched records and approves them.

Each person has only one of these roles, so nobody approves records they uploaded.

## What it must do

### Importing files

| No. | VatMatch must | It is done when |
|---|---|---|
| R1 | Import a month's purchase records from a CSV file | 5,000 good rows are saved, and every bad row is rejected with its line number and the reason |
| R2 | Let the preparer correct a month by uploading its file again | New rows are added and changed rows are updated. Rows missing from the new file are removed only after the preparer confirms. Approved records never change. Uploading the same file twice changes nothing |
| R3 | Import supplier invoices and credit notes as XML, as one file or up to 5,000 in a zip | Both sample files and a zip of 5,000 files are saved |
| R4 | Reject supplier files it cannot trust | These are rejected with a reason, without stopping the other files: broken or unsafe XML, missing fields, another buyer's TIN, a currency other than rupees, and a number already received with different details. Exact repeats are ignored |
| R5 | Accept a credit note that arrives before its invoice | The credit note is kept, and is counted once the invoice arrives |

### Matching

| No. | VatMatch must | It is done when |
|---|---|---|
| R6 | Give every unapproved purchase record one result, with the reason in plain words | After every import, each one is Matched, Amount differs, Possible duplicate, Not reported by supplier, or Unclear |
| R7 | List supplier invoices that fit none of the company's records | They appear under Not in your records |
| R8 | Leave doubtful cases to a person | A case the rules cannot settle is Unclear, never Matched, and shows the invoices it could be |
| R9 | Be predictable | The same saved data gives the same results, whatever order it arrived in, and no invoice is matched twice |

### Reviewing

| No. | VatMatch must | It is done when |
|---|---|---|
| R10 | Show an overview of a month | It shows the number of records and the VAT for each result, and how much is approved |
| R11 | Show the records in a table | It can be filtered by result and supplier and sorted by VAT. Opening a record shows both sides next to each other, with the reason |
| R12 | List what each supplier needs to check | The list has the records the supplier has not reported and those where the amounts differ. It can be downloaded as CSV |

### Approving

| No. | VatMatch must | It is done when |
|---|---|---|
| R13 | Approve up to 5,000 matched records in one step | Either all of them are approved or none are |
| R14 | Refuse an approval based on old information | If a selected record changed after the approver opened the list, or a colleague already approved it, nothing is approved. The screen shows which records and why |
| R15 | Treat a repeated click as one approval | A double click, or a retry after a lost connection, approves nothing extra and shows the first answer |
| R16 | Point out approved records that change later | If a credit note arrives after approval, the approval stays as it was and the record is listed as needing an adjustment |

### Access and history

| No. | VatMatch must | It is done when |
|---|---|---|
| R17 | Ask people to sign in, and check their role | The server refuses an upload from an approver and an approval from a preparer |
| R18 | Keep a history | It shows who imported, approved or was refused an approval, and when. Nobody can edit it or delete parts of it |

### Public demo

| No. | VatMatch must | It is done when |
|---|---|---|
| R19 | Let a visitor try it without help | There is sample data, one-click sign-in for each role, sample files to download, and a button that resets everything |
| R20 | Be honest about what it is | Every page says that the data is made up and that no tax system is connected |

## How good it must be

| No. | What | Target |
|---|---|---|
| Q1 | Wrong matches | At most 1 in every 1,000 automatic matches, on test data with known answers |
| Q2 | Missed matches | At least 97% of the true matches are found, on the same data |
| Q3 | Speed on the development PC | 5,000 supplier files imported and matched in under 15 seconds, and 5,000 records approved in under 2 seconds |
| Q4 | Tests | Every requirement above has at least one automatic test, and these tests run on every push |
| Q5 | Accessibility | Everything works with the keyboard, and no result is shown by colour alone |

The matching rules already met Q1 and Q2 in a trial on made-up data (see [the design](design.md#how-well-the-rules-work)). Q3 is a first guess and has not been measured.

## What it leaves out

- A connection to a real tax system, payments, PDF scanning and AI.
- Debit notes, foreign currencies, and more than one buying company.
- One invoice split over several purchase records.
- Editing records inside the app. The company corrects its own books and uploads the file again, so the two never disagree.
- Undoing an approval. In the real system, submitted records cannot be changed or deleted, only adjusted with a credit or debit note (same IRD notice).

## What could come next

1. A simulated tax portal, as a small separate service that sometimes fails, with safe retries.
2. Invoices split over several purchase records.
3. A monthly VAT summary.
4. The matching rules rewritten in Scala.

## Assumptions

1. The amounts in the purchase file are what the company plans to claim, with credit notes already taken off.
2. A difference of up to Rs 1.00 is rounding. No official figure was found.
3. Supplier documents arrive as UBL 2.1, a widely used XML format for invoices. This is a project choice. No public description of the IRD's own format was found.
4. One purchase file covers one calendar month. A company that files its VAT return every quarter would upload three.
5. The sample data uses 18% VAT. VatMatch only compares amounts and never calculates VAT, so a new rate would not affect it.
6. E-invoicing in Sri Lanka is still being introduced. It was not yet mandatory on 22 November 2026 ([Thomson Reuters](https://europe.thomsonreuters.com/compliance/world-map/sri-lanka)).

## When version 1 is finished

R1 to R20 and Q1 to Q5 are met, the README shows the measured numbers, and the public link works.
