# VatMatch: what was checked before the plan

24 December 2026. This is the evidence behind draft 2: what draft 1 said, what was tested, what two reviewers found, and what could not be checked. It is a record. Only the last two sections were moved here later, from the requirements and the design.

## Where the brief and draft 1 disagreed

Nothing was changed silently. Each line says which side won.

| Topic | Draft 1 | The brief of 24 December | Now |
|---|---|---|---|
| Who writes `matching` | Gayashan, by hand | Agents may, with explanations, reviews and tests | The brief. VM-05 and VM-07 |
| Review decisions | Not possible | Must be recorded | Notes (R21). Still no matching by hand, because the books stay the only source ([decision 11](../decisions.md)) |
| History of record changes | Only the latest version | Must be kept | R22, `record_change` |
| VAT differences | Part of "Amount differs" | Shown separately | Still five results, and the difference says net, VAT or both |
| Search, paging, rejected files, waiting approvals | Partly or missing | Required | R10, R11 |
| Benchmarks | Numbers from scripts that are not in the repository | Must be repeatable. Old numbers must not be reused | Moved to [the end of this page](#preliminary-numbers), and Q6 |
| Security tests | Described in the design | Must be automatic | Q7, 22 threats with a test each |
| Roles | Checked in Java | Separation must be enforced | The database refuses the wrong role too |
| Notes on Git | None | A whole policy | [delivery.md](../delivery.md#who-appears-on-github) |
| Whose name is on the first commit | Gayashan's, and a co-author line for a tool | Only Gayashan's | The commit was replaced on 24 December with Gayashan's permission. Same files, author and dates. It is now `d196ed7` |

Everything else in draft 1 stayed: one application, fixed rules, five results, one lock, approvals that cannot be undone, corrections through the company's file, Azure with Neon, and everything that was left out.

## What was tested

Throwaway scripts on Linux with the versions from [the design](../design.md#technology). They tested the design. The application does not exist yet.

| Claim | How | Result |
|---|---|---|
| The versions work together | Resolved all backend and frontend dependencies at once | Two problems. TypeScript 7.1 cannot be installed with typescript-eslint 8.77 or openapi-typescript 7.13. Oxlint replaces the first, and the second runs with its own TypeScript 5.9 |
| Test tools work with JUnit 6 and Java 21 | Small projects with ArchUnit 1.4.1, PIT 1.31.1 and Spotless 3.12.0 | All work |
| The matching rules give the twelve worked examples | Ran them | All twelve, in both drafts |
| The rules keep their promises | 542,672 random small cases on draft 1, 543,327 on draft 2 | Draft 1 matched an invoice that was fully credited in 18,451 cases, and gave an answer that depended on order in 7. Draft 2 did neither in any case, never used an invoice twice, and approving some records never changed others |
| Two people who read the rules build the same thing | A reviewer wrote a second version from the text alone, and both versions ran on the same random cases | 2,707,062 cases with 9,477,794 records. Not one result was different |
| The database protects itself | Loaded both schemas into PostgreSQL 18 and tried to break them | Draft 1 let a preparer be saved as approver, an approved result be deleted and a supplier's invoice be overwritten. Draft 2 refused all of it. The 21 checks were run again on the final schema |
| One lock makes approvals safe | The SQL of the design on the final schema, with two sessions at the same time on PostgreSQL 18 | C1 to C5, C7 to C9 and C11 to C13 of [the list](../quality.md#approving-at-the-same-time) ended as the design says: two approvers, the same key twice, an import that holds the lock, a failure in the middle, a lock that is held too long, a reset during a review. With `REPEATABLE READ`, an approval missed what it had waited for |
| 5,000 records fit into one request | Size and time | The request is 39 KB. The SQL took about a quarter of a second on a cloud computer. This is not a benchmark |
| The samples are real UBL 2.1 | The official schema, through ph-ubl21 10.3 | The two single files and all 14 in the zip are valid, and a broken copy is not |
| The sample files give the worked examples | Read the zip by the contract, and ran the rules on it with `purchases.csv` | Twelve of twelve results, and only 26OCT_COL_00190 is not in the records |
| Java's normal XML settings are unsafe | Attack files on Java 21 | A file on the server was revealed, and a foreign address was called. With the settings in [security.md](../security.md#reading-xml-safely), neither happens. 140,000 nested elements were accepted until a depth limit was set |
| 5,000 supplier files fit the limits | Zipped copies of the sample | 4.3 MB zipped and 13.5 MB unzipped, against limits of 20 and 100 |
| The API contract is valid | Redocly, and types generated from it | Valid. The types compile with TypeScript 7.1 |
| The colours can be read | Measured | 6.5 to 11.9, and 4.5 is needed |
| Secrets and known holes | gitleaks over the whole history, `npm audit` for the planned frontend packages | One false alarm, a made-up key in draft 1. No known holes. The database of osv-scanner could not be reached here |
| The scripts and hooks do what the plan says | 28 tests on Linux, run on the final version. They play whole tasks from start to merge, with a stand-in for GitHub, and try the shortcuts: a wrong account, a missing CI job, a foreign file, a change during a check, a merge from a web session | All pass. Every correction of a script or hook has a test that fails with the version before it |
| The order of the tasks works | Played the whole list with the script that picks the next task | Nothing gets stuck. About 15 hours with two engineers and 26 with one, if the estimated sizes are right |
| The agent setup works in Claude Code | Test runs with version 2.1.357, the last one with the final hooks | The six agents load. A test agent got its own worktree and its skills, could not edit a file outside its list, and could not merge. Refused commands really stopped, and commands that cost money or publish something did not run without a yes. A shell command can still change any file, which is why `verify` looks at the commits |

## What two reviewers found

Two agents that had not written the plan read all of it on 24 December. One took the product, the design, the database, the API, security and tests. The other took the plan, the scripts and the agent setup. Each reported 20 findings, and 12 of the 40 were High. Every finding was checked again before anything was changed, and all of them led to a change. The most important ones:

| What was wrong | What changed |
|---|---|
| One supplier with 5,000 invoices for the same amount would have filled the free database with 25 million suggestions | Only the first 20 are saved for each record, and the number of all |
| Q2 could not be reached on its own test data | Records whose number shows nothing are counted separately, and both numbers are printed |
| The approver would have confirmed one total and saved another | Lists, dialog and approval all use the VAT to claim |
| Resetting the demo was not designed, and an old list could have approved new records | The steps are in the design. The run counter and the ids go on counting |
| Nobody could have signed in when gate G2 asks for it, and G3 needed tests of a later day | The accounts come with sign-in (VM-06), and the tasks of Days 3 to 5 were cut and ordered again |
| Three tasks had to prove before their merge what only exists after it | These points moved to the gates |
| A new engineer could not continue the branch of a stopped one, and a new task could not be started at all | `task.mjs start` does both |
| Checks could pass without proof: a file changed during the run, or a CI job that never started | `verify` looks again at the end, and the expected jobs are part of the plan |
| `az group delete` passed without a question if a name contained "logs" | The hook judges the verb and not the names |
| Some sentences promised more than the scripts did | The sentences or the scripts were corrected |

## The second look

The same two reviewers then checked each of their findings again, and read what had changed. 28 of the 40 were solved completely and 12 partly. They also reported 21 new points, one of them High. All were checked, and all led to a change. The most important ones:

| What was still wrong | What changed |
|---|---|
| No task built the reset button and the links to the sample files (High) | They have a place in the design. VM-16 and VM-24 build them |
| No screen showed the invoices that are not in the records | A new screen, built in VM-16 |
| The reset would also have emptied the table in which Flyway remembers what it did, and the application could not have started again | The design names the tables that are emptied, and VM-26 checks a start after a reset |
| One open quote in a purchase file could swallow the rows after it, and they would have looked as if they were missing | The whole file is refused, and the answer names the line |
| Azure needed the image before the workflow that stores it was on `main` | VM-19 adds that workflow, and it runs once after Gayashan's yes |
| Without free minutes nothing could be merged, but the documents promised another way | They say so now, and Gayashan is asked at 1,400 of 2,000 minutes |
| Two new tasks could get the same number, and a merge could delete the folder of an agent that was just continuing its task | `task.mjs` refuses the number and keeps the folder |
| Some costly commands ran without a question, for example after `then`, or pushing an image | The hook knows them, and the text promises no more than it does |

The reviewers did not read these last corrections again. They were checked with the tests, the database and the document check. VM-01 gets its own review before anything is merged.

## What the sources say

| Statement in the documents | Source | Verdict |
|---|---|---|
| Buyers review records before claiming VAT, 5,000 at once | [IRD notice, 4 May 2026](https://www.ird.gov.lk/en/Lists/Latest%20News%20%20Notices/Attachments/781/PN_VAT_2026-03_E.pdf) | Confirmed. Its rule against editing is about suppliers' submissions, not about a buyer's approvals. Draft 1 mixed these up |
| E-invoicing is not yet mandatory in Sri Lanka | [Thomson Reuters](https://europe.thomsonreuters.com/compliance/world-map/sri-lanka) | As of 22 November 2026 |
| A public description of the IRD's file format | | Not found. UBL is VatMatch's own choice |
| GitHub names a repository with numbers in its sign-in token | [GitHub](https://docs.github.com/en/actions/reference/security/oidc) | Confirmed for repositories created after 15 July 2026 |
| Environments with reviewers need a public repository on GitHub Free | [GitHub](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments) | Confirmed |
| An app that acts for a person shows its badge | GitHub's documentation on apps | Confirmed. This is why web sessions do not open pull requests |
| A failed update keeps the old version running | Azure Container Apps documentation | Confirmed for the mode with one active revision |
| What Neon's free plan includes, and PostgreSQL 18 | Neon documentation | Confirmed on 23 December 2026 |
| What GitHub Actions includes for private repositories | GitHub's documentation on [plans](https://docs.github.com/en/get-started/learning-about-github/githubs-plans) and [runner prices](https://docs.github.com/en/billing/reference/actions-runner-pricing) | Use for 12 US dollars a month. At 0.006 dollars a minute for a normal Linux runner, that is 2,000 minutes |
| What Azure's free part includes | Partly from other websites | To be read again in the portal in VM-29 |

## What could not be checked

- **Earlier conversations.** The analysis of Gayashan's GitHub projects, the internship research and the comparison of project ideas were not available. Only the brief, draft 1 and the public job adverts were used.
- **The schedule of TrafficTwin-AI**, and with it the hours that are really free.
- **The limits of the Pro plan** in numbers. The pages that were read do not give them.
- **The Azure subscription**, its kind, its regions and whether it allows Container Apps.
- **Windows.** The PC was only looked at. The scripts, hooks and agents ran on Linux.
- **The application.** No line of it exists. Speed, usability, accessibility and security of the real thing are open until their tasks are merged.

## Preliminary numbers

These come from throwaway scripts that are not in the repository. **Do not quote them** in a README, a CV or an interview. They only showed that the idea is worth building.

| Trial | Exact | Normalized | Broad | VatMatch's rules |
|---|---|---|---|---|
| Draft 1 rules, 12 made-up months: true matches found | 50.3% | 83.1% | 98.7% | 97.6% |
| The same: wrong matches in 1,000 | | | 14.05 | 0 of 16,164 |
| Draft 2 rules, 6 made-up months: true matches found | 54.7% | 85.6% | 98.8% | 97.8% |
| The same: wrong matches in 1,000 | | | 12.37 | 0 of 8,149 |

Draft 1 itself quoted a larger trial of 64 months: 98.0% to 99.6% found, 20 wrong in 281,748 matches, 97.5% of double entries caught, and 11.5 seconds against 7 milliseconds for a slow and a fast version. Its scripts were not available, so these numbers could not be repeated.

The generator of these trials was written by the same author as the rules. That is the weakness that [decision 21](../decisions.md) removes.

The reviewer wrote a second version of the rules and of the test months, only from the text:

| Months | Automatic matches | Wrong | True matches found | The same, if the hard case counts too |
|---|---|---|---|---|
| 4 of 5,000 records for each column | 67,598 | 16 (0.24 in 1,000) | 97.66% | 94.89% |
| 8 of 1,000 records in all | 6,806 | 8 (1.18 in 1,000) | 98.14% | 95.52% |

- By column, the first trial found 99.52% (Clean), 98.40% (Typical), 96.97% (Messy) and 95.37% (Very messy). So Q2 is met on average, but only by about half a percentage point.
- 44 of 47 wrong matches that were looked at had the same cause: the supplier had not reported the invoice, and another invoice with the same amount was one slip away. The rules cannot see this. It is the price of round 3, and the evaluation will show how high it is.

## What changed in the requirements between the two drafts

Every row comes from comparing draft 1 with the project brief of 24 December, or from a test. The evidence is above.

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

## What changed in the design between the two drafts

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
