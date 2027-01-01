# VatMatch: gaps found after version 1.0.0

On 1 January 2027 the whole product was checked against what a company would expect from a product that it runs: access and security, the server and its operation, the screens, and the repository. Four independent checks looked at commit `b2d9440` and at the staging copy. They read the code and used the screens. They did not run attacks or a database, so a finding marked "suspected" is proven or refuted first, by the task that closes it.

High means that it must not be shown to a user. Medium means that a careful reader or user will notice it.

## Access and security

| No. | Level | Gap | Closed by |
|---|---|---|---|
| A1 | High | Nobody is identified. The password alone opens the application, and no account has an email address | VM-77, VM-78 |
| A2 | High | There is no invitation, no new password, no way to disable an account and no administrator | VM-80, VM-81 |
| A3 | High | Sign-in attempts are not limited | VM-78 |
| A4 | Medium | A sign-in, a failed sign-in and a sign-out leave no trace | VM-77 |
| A5 | Medium | An open session ignores changes of the account and has no longest time | VM-76, VM-80 |
| A6 | Medium | The database user of the application also owns the tables | Open, see below |
| A7 | Medium | The certificate of the database is not checked | VM-82 |
| A8 | Low | There are no rules for passwords | VM-80 |

## The server and its operation

| No. | Level | Gap | Closed by |
|---|---|---|---|
| B1 | Medium | One date in the year 0000 makes a whole upload fail with 500, and the year 0026 is accepted | VM-84 |
| B2 | Medium | An approved record that changed later can never be marked as dealt with | VM-86, VM-88 |
| B3 | Medium | An unexpected error cannot be traced: no request id, method, path or SQL state in the log | VM-85 |
| B4 | Medium | Requests that wait for the company lock can use up every database connection | VM-85 |
| B5 | Medium | No query has a time limit, and a lost database gives 500 | VM-85 |
| B6 | Medium | Everybody is signed out when the application sleeps, after about five quiet minutes | VM-76 |
| B7 | Medium | The first visit after a pause took 25 seconds | Open, see below |
| B8 | Medium | Scripts are sent uncompressed (448 KB) and never cached | VM-85 |
| B9 | Medium | Nothing scans the running image between merges, and nothing searches the code for security holes | VM-82 |
| B10 | Medium | A copy of the database exists only when somebody makes one, and a restore into Neon was never tried | Open, see below |
| B11 | Medium | A supplier document that was uploaded by mistake cannot be taken back | Open, see below |
| B12 | Low | Confirming removals compares only their number | VM-84 |
| B13 | Low | The supplier list may show Sinhala and Tamil names wrongly in Excel, and has codes instead of words | VM-84 |
| B14 | Medium, suspected | An upload is stored on the disk before the sign-in is checked | VM-85 |

## The screens

| No. | Level | Gap | Closed by |
|---|---|---|---|
| S1 | High | One wrong value in an answer shows a stack trace without a way back | VM-87 |
| S2 | High | Two ready-made users are the main thing on the sign-in page | VM-79 |
| S3 | High | There is no account menu and no page for the own account | VM-81 |
| S4 | High | On a phone the lists hide the amount and the result | VM-88 |
| S5 | Medium | Looking at a record loses the filters and the selection | VM-88 |
| S6 | Medium | A new screen opens scrolled down, and the keyboard focus is lost | VM-87 |
| S7 | Medium | The list does not show which mismatches have a decision | VM-86, VM-88 |
| S8 | Medium | The result tabs have a stray scrollbar | VM-87 |
| S9 | Medium | A reason says that amounts are the same when they differ by a few cents | VM-84 |
| S10 | Medium | Upload, search, approval and reset end without a next step | VM-87 |
| S11 | Medium | An unknown address and an ended session are not explained | VM-79, VM-87 |
| S12 | Medium | People appear as usernames | VM-86, VM-88 |
| S13 | Medium | Times are shown in UTC | VM-87 |
| S14 | Medium | The upload does not say what the file must contain, and there is no help | VM-89 |
| S15 | Medium | The Suppliers screen is one page of 20,000 pixels | VM-88 |
| S16 | Low | Earlier versions read like "none became 26SEP" | VM-89 |
| S17 | Low | The month of an upload has to be typed | VM-89 |
| S18 | Medium | The icon of the page is missing on the hosted copies | VM-82 |

## The repository

| No. | Level | Gap | Closed by |
|---|---|---|---|
| P1 | High | The README has no picture of the product | VM-91 |
| P2 | High | The public demo shows the design from before VM-74 | The release of 1.1.0 |
| P3 | High | The repository had no description, topics or link to the demo | Done on 1 January 2027 |
| P4 | High | Notes for interview practice are public and say nothing about the product | VM-92. They stay visible in the Git history, which is never rewritten |
| P5 | Medium | The README does not say how much is tested, and there is no coverage number for the server | VM-90, VM-91 |
| P6 | Medium | The README tells how the work was organised before it says what was hard to build | VM-91 |
| P7 | Medium | The documents open as drafts of a plan, and a visitor cannot see which five matter | VM-92 |
| P8 | Medium | There is no licence | Open, see below |
| P9 | Low | Some texts still name Hibernate or old numbers | VM-92 |
| P10 | Low | Branches and working copies of finished tasks are left over | VM-92 |

## Open, with the reason

| No. | Why it stays open |
|---|---|
| A6 | A second database user has to be made by hand in Neon, by Gayashan. The protection it adds is against the application itself. The steps can be added to the runbook when it is wanted |
| B7 | One copy that never sleeps costs about 33 US dollars a month ([the estimate](../delivery.md)). Gayashan decides about costs. The README warns about the slow first visit |
| B10 | A copy by itself needs a stored database password outside Azure, and the restore into Neon needs Gayashan's account. The data is made up and the demo deletes it every day |
| B11 | It changes the rule that a supplier's document is final, which approvals rely on. It needs its own design and is the first candidate after 1.1 |
| P8 | A licence gives rights to other people, so only Gayashan chooses it. MIT is usual for a portfolio |
