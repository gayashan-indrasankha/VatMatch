# VatMatch: requirements

Draft 2, 24 December 2026. **Approved by Gayashan on 24 December 2026.** How it will be built is in [design.md](design.md). What changed since draft 1 is listed [at the end](#what-changed-in-draft-2).

VatMatch is a web app that checks a company's purchase records against the VAT invoices its suppliers have reported. It explains every mismatch, and lets an approver approve the safe records in bulk.

Everything in it is made up. It is not connected to the Inland Revenue Department (IRD) or to any other tax system, and it is not affiliated with the IRD or any company.

## The problem

Sri Lanka is introducing a national e-invoicing system. Before a buyer can claim back the VAT on an invoice, they have to review and approve the record their supplier sent. They can do this one at a time or in bulk, 5,000 records at once ([IRD notice, 4 May 2026](https://www.ird.gov.lk/en/Lists/Latest%20News%20%20Notices/Attachments/781/PN_VAT_2026-03_E.pdf)).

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
| Run | One round of matching. Every import that changes something starts a new one |
| VAT to claim | The VAT the supplier reported, after credit notes. This is what an approval saves |
| Mismatch | A record whose result is anything except Matched |
| Waiting for approval | A Matched record that nobody has approved yet |

## Who uses it

- The **preparer** uploads files, works through the mismatches and tells suppliers what to check.
- The **approver** checks the matched records and approves them.
- The **administrator** decides who has an account, from version 1.1 on, and reads everything without changing any record.

Each person has only one of these roles, so nobody approves records they uploaded. The database enforces this too, not only the screens.

## User stories

| No. | As a | I want to | So that | Covered by |
|---|---|---|---|---|
| U1 | preparer | upload a month from our accounting system, and upload it again after fixing it | the app always agrees with our books | R1, R2 |
| U2 | preparer | upload whatever suppliers sent, in one go | I do not open 5,000 files by hand | R3, R4, R5 |
| U3 | preparer | see why each record did not match, next to the supplier's version | I know whether the mistake is ours or theirs | R6, R7, R8, R11 |
| U4 | preparer | download what each supplier has to check | I can send them one clear list | R12 |
| U5 | preparer | write down what I decided about a mismatch | the next person does not start again | R21 |
| U6 | approver | approve every safe record in one step | thousands of records take one decision | R13, R15 |
| U7 | approver | be stopped if something changed while I was looking | I never approve something I did not see | R14 |
| U8 | approver | hear about approved records that a later credit note changed | we can adjust the claim | R16 |
| U9 | auditor or manager | see who did what, when, and what a record looked like before | a claim can be explained later | R18, R22 |
| U10 | visitor from a hiring team | try both roles without help, and see it cannot be misused | I can judge the work in five minutes | R17, R19, R20 |

## What it must do

### Importing files

| No. | VatMatch must | It is done when |
|---|---|---|
| R1 | Import a month's purchase records from a CSV file | 5,000 good rows are saved, and every bad row is rejected with its line number and the reason. A file that cannot be read safely is refused as a whole, with the reason |
| R2 | Let the preparer correct a month by uploading its file again | New rows are added and changed rows are updated. Rows missing from the new file are removed only after the preparer confirms. Approved records never change. Uploading the same file twice changes nothing. A file without rows empties the month after confirmation, so an upload to the wrong month can be taken back |
| R3 | Import supplier invoices and credit notes as XML, as one file or up to 5,000 in a zip | Both sample files and a zip of 5,000 files are saved |
| R4 | Reject supplier files it cannot trust | These are rejected with a reason, without stopping the other files: broken or unsafe XML, missing fields, another buyer's TIN, a currency other than rupees, and a number already received with different details. Two files in one upload that contradict each other are both rejected. Exact repeats are ignored |
| R5 | Accept a credit note that arrives before its invoice | The credit note is kept, and is counted once the invoice arrives. Until then the overview counts it as waiting for its invoice and links to the list |

### Matching

| No. | VatMatch must | It is done when |
|---|---|---|
| R6 | Give every unapproved purchase record one result, with the reason in plain words | After every import, each one is Matched, Amount differs, Possible duplicate, Not reported by supplier, or Unclear. Amount differs also says whether the net amount, the VAT or both are different |
| R7 | List supplier invoices that fit none of the company's records | They appear under Not in your records while there is VAT left to claim on them |
| R8 | Leave doubtful cases to a person | A case the rules cannot settle is Unclear, never Matched, and shows the invoices it could be |
| R9 | Be predictable | The same saved data gives the same results, whatever order it arrived in, and no invoice is matched twice |

### Reviewing

| No. | VatMatch must | It is done when |
|---|---|---|
| R10 | Show an overview of a month | It shows the number of records and the VAT for each result, waiting for approval, and approved. It also shows the VAT in mismatches, amount and VAT differences separately, and what was rejected in the latest uploads |
| R11 | Show the records in a table | It can be filtered by result, supplier and kind of difference, searched by record reference or invoice number, sorted, and read page by page. Opening a record shows both sides next to each other, with the reason |
| R12 | List what each supplier needs to check | The list has the records the supplier has not reported and those where the amounts differ, but not those where the company only forgot a credit note. It can be downloaded as CSV, for one supplier or for all |
| R21 | Keep what a person decided about a mismatch | The preparer can add a note: asked the supplier, fixing our books, no action, or other with a comment. The note shows who wrote it, when, and whether the result has changed since. The result changed when the result itself is different, such as Amount differs becoming Matched, or when the record was removed. A different difference, invoice or list of possible invoices with the same result is not a change of the result. A note never changes a result and never makes a record approvable |
| R22 | Show how a record changed | A record's page lists its earlier values and results, with the upload that changed them, who uploaded it and when. After the record is removed, a search in History still shows them |

### Approving

| No. | VatMatch must | It is done when |
|---|---|---|
| R13 | Approve up to 5,000 matched records in one step | Either all of them are approved or none are |
| R14 | Refuse an approval based on old information | If a selected record changed after the approver opened the list, or a colleague already approved it, nothing is approved. The screen shows which records and why |
| R15 | Treat a repeated click as one approval | A double click, or a retry after a lost connection, approves nothing extra and shows the first answer |
| R16 | Point out approved records that change later | If a credit note arrives after approval, the approval stays as it was and the record is listed as needing an adjustment. The preparer can mark the adjustment as done, and it then leaves the open list but not the history |

### Access and history

| No. | VatMatch must | It is done when |
|---|---|---|
| R17 | Ask people to sign in, and check their role | The server refuses an upload from an approver and an approval from a preparer |
| R18 | Keep a history | It shows who imported, wrote a note, approved, or was refused an import or an approval, and when. Each import also shows how many records got each result and how many credit notes it added. Nobody can edit it or delete parts of it. An import or an approval that is refused because of the role, the file or the selection leaves an entry. A request that is turned away before that leaves none, for example when nobody is signed in, when it is too large, or when the server is busy or the demo is full |

### Accounts (version 1.1)

| No. | VatMatch must | It is done when |
|---|---|---|
| R23 | Check that the person who signs in owns the email address of the account | After the password, a 6-digit code is sent to that address, and only the right code opens the application. A code works once, for 10 minutes and for five tries. The password alone opens nothing |
| R24 | Let people get and keep an account without help from a developer | An administrator invites a person by email. The person opens the link, chooses a password and can then sign in. A forgotten password is replaced in the same way. A link works once, and the screens never say whether an address has an account |
| R25 | Give an administrator control over who gets in | The administrator sees all people, invites them, sends an invitation again, and disables or enables an account. Disabling ends the person's open sessions at once. An administrator can read everything, but can neither import nor approve |
| R26 | Slow down guessing | Repeated wrong passwords, wrong codes and requests for emails are refused with the time to wait. Nobody can lock another person out for good |
| R27 | Keep a record of access | Every sign-in, failed sign-in, sign-out, invitation, new password and disabled account is kept with its time. Only an administrator can read it, and a reset of the demo does not delete it |

### Public demo

| No. | VatMatch must | It is done when |
|---|---|---|
| R19 | Let a visitor try it without help | There is sample data, a page with one button for each role that needs no mailbox, sample files to download, and a button that resets everything |
| R20 | Be honest about what it is | Every screen says that the data is made up and that no tax system is connected. The upload page asks visitors not to upload real data |

## How good it must be

| No. | What | Target |
|---|---|---|
| Q1 | Wrong matches | At most 1 in every 1,000 automatic matches, on made-up months of 5,000 records with known answers |
| Q2 | Missed matches | At least 97% of the true matches are found, on the same data. Records whose number no longer shows which invoice is meant are not counted, because R8 leaves them to a person. They are reported separately |
| Q3 | Speed on the development PC | 5,000 supplier files imported and matched in under 15 seconds, and 5,000 records approved in under 2 seconds |
| Q4 | Tests | Every requirement above has at least one automatic test, and GitHub runs the tests of every part that a pull request changes |
| Q5 | Accessibility | Everything works with the keyboard, and no result is shown by colour alone |
| Q6 | Numbers anyone can check | One command repeats the matching comparison from fixed seeds and gives the same counts. Speed numbers say which computer they came from |
| Q7 | Security tests | Every threat marked High in [security.md](security.md) has at least one automatic test that fails without its protection |

Q1 and Q2 were measured on the real matching rules, and both were met: [the matching evaluation](benchmarks/matching.md). The results for Q3 are in [the speed measurement](benchmarks/speed.md).

## What it leaves out

- A connection to a real tax system, payments, PDF scanning and AI.
- Debit notes, foreign currencies, invoices without VAT, and more than one buying company.
- One invoice split over several purchase records.
- Editing records inside the app, or matching two documents by hand. The company corrects its own books and uploads the file again, so the two never disagree. A note (R21) records a decision without changing the books.
- Undoing an approval. An approval is a decision that history has to keep, so a later change is pointed out (R16) instead.
- Kafka, Kubernetes, microservices and full accounting.

## What could come next

Only after version 1 is finished, in this order:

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

## When version 1.1 is finished

R1 to R27 and Q1 to Q7 are met, every High and Medium gap in [the gap list](status/gaps.md) is closed or has a written reason, and gate G7 in [the roadmap](plan/roadmap.md#gates) is passed.

## When version 1 is finished

R1 to R22 and Q1 to Q7 are met, the README shows the measured numbers, the public link works, and gate G6 in [the roadmap](plan/roadmap.md#gates) is passed.

## What changed in draft 2

Every row comes from comparing draft 1 with the project brief of 24 December, or from a test. The evidence is in [plan/review.md](plan/review.md).

| Change | Why |
|---|---|
| R4 also covers files that contradict each other in one upload | Draft 1 did not say which one wins |
| R5, R10 show credit notes whose invoice has not arrived | They were kept but nobody could see them |
| R6 says whether net, VAT or both differ | The brief asks for amount and VAT discrepancies. There are still five results |
| R10 adds waiting for approval, VAT in mismatches and rejected files | The brief asks for them |
| R11 adds search, pages and a filter for the kind of difference | The brief asks for them |
| R18 adds notes, refused imports, result counts and credit notes | The brief asks for them |
| R12 can be downloaded for one supplier, and leaves out what only the company has to fix | A list with every supplier's data cannot be sent to one of them |
| Q2 says which records count | With the planned test data, no careful method could reach 97% of all records, because up to 5% have a number that points to nothing |
| R20 asks visitors not to upload real data | The demo is shared, so other visitors see uploads |
| **New: R21, notes about mismatches** | The brief asks for a history of manual review decisions. Draft 1 had none |
| **New: R22, how a record changed** | The brief asks for a history of record changes. Draft 1 kept only the latest version |
| **New: Q6 and Q7** | The brief asks for benchmarks that can be repeated and for tested security |
| Invoices without VAT are listed as left out | The database already refused them, but the document did not say so |
| The reason for not undoing approvals is now our own | The IRD notice talks about records a supplier has submitted, not about a buyer's approvals |

## What changed for version 1.1

Gayashan asked on 1 January 2027 for a check of the whole product and for real proof of who signs in. The findings are in [the gap list](status/gaps.md). R23 to R27 are new. R19 no longer puts the two demo accounts on the sign-in page. R16 also lets the preparer mark an adjustment as done.
