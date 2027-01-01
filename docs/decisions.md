# VatMatch: decisions

Each entry says what was chosen, why, and what it costs. Decisions 1 to 9 were made in draft 1. Decisions 10 to 27 are new in draft 2. Gayashan approved them with the plan on 24 December 2026. Later ones name their own date.

To change one, add a new entry that names the old one, and update the document it affects in the same pull request. Never edit the reason of an accepted decision afterwards. Agents may propose a decision, but only Gayashan accepts one that changes the scope, the architecture, the cost or the release.

## Accepted in draft 1

| No. | Decision | Why | What it costs |
|---|---|---|---|
| 1 | One application, not microservices | One person owns it, and each import or approval fits in one database transaction | It can only grow as one piece |
| 2 | One lock for all imports and approvals ([more](#2-one-lock-and-a-run-number)) | Easy to explain and hard to get wrong | They wait for each other, which is fine for one company |
| 3 | Match everything again after each import | Late documents need no special handling, and matching is fast | Some work is repeated |
| 4 | Fixed rules, not AI or a score | Every result has a reason a person can check | Some true matches are left to a person |
| 5 | Corrections come from the company's file | The books stay the only source | No quick fix inside the app |
| 6 | Session cookie, not a token (JWT) | One application, and signing out works at once | Sessions end when the app sleeps |
| 7 | Plain SQL for approvals, Hibernate for most of the rest | Two statements handle 5,000 records | Two ways of reading data to learn |
| 8 | One shared public demo | Simple | Visitors see each other's uploads until someone resets it |
| 9 | Azure Container Apps with Neon PostgreSQL | Both sleep when unused, which keeps them free. Azure is one of the skills to show | A slow first visit, and two providers |

## New in draft 2

| No. | Decision | Why | What it costs |
|---|---|---|---|
| 10 | The database refuses what must never happen ([more](#10-the-database-refuses-what-must-never-happen)) | Agents write most of the code, so the last line of defence should not be code | One extra index, and some errors that only show up as SQL errors |
| 11 | Notes about mismatches, but no matching by hand (R21) | It records decisions without letting the app and the books disagree | A preparer cannot force a match |
| 12 | A table of changes for each record, not full event sourcing or Hibernate Envers (R22) | It answers "what did this look like before" with one small table | Whoever adds a new way to change a record must remember to write to it. The import code is the only place today |
| 13 | A hardened DOM parser and a short contract, not StAX and not full UBL validation ([more](#13-reading-xml)) | The one switch that refuses every DOCTYPE exists for DOM | A whole file is in memory, which is why the limit is 1 MB |
| 14 | The API contract is written first | Backend and frontend agents can start at the same time | The contract and the code must be compared by a test |
| 15 | Money is text in JSON | JavaScript numbers are not exact | The browser has to convert before adding |
| 16 | Replace changed match results with plain SQL, deleting before inserting | The one-match rule is checked row by row, and Hibernate inserts before it deletes | The same as decision 7 |
| 17 | Subagents in their own worktrees, not agent teams ([more](#17-how-the-agents-work-together)) | They are supported, stable and cheaper on a Pro plan | Agents report to the lead and do not talk to each other |
| 18 | Task status comes from Git, not from a status file | A merged commit cannot claim work that does not exist, and branches cannot conflict over a status file | Status needs a small script |
| 19 | One image for staging and production | What was tested is what is released | Settings must all come from the environment |
| 20 | Oxlint instead of ESLint | typescript-eslint 8.77 refuses TypeScript 7 | Fewer rules |
| 21 | The agent that writes the matching rules does not write the test data that grades them | Otherwise the same misunderstanding could be in both | One more handover |
| 22 | Merge commits, not squash | The small commits stay readable, and one `git revert -m 1` takes back a whole task | A longer history. `git log --first-parent` shows one line for each task |
| 23 | Pull requests are opened, commented on and merged only from Gayashan's PC | In a web session, GitHub shows an app next to the name ([more](delivery.md#who-appears-on-github)) | Work stops when the PC is off |
| 24 | The agent setup and the plan are part of the repository | Every session and worktree gets the same rules, and the way of working can be checked | Everybody can read it once the repository is public |
| 25 | A check or a review counts for one commit only, and a passed gate is a Git tag | Nobody has to believe a report, and no status can be out of date | Proof of unfinished tasks stays on one PC and may have to be made again |
| 26 | While the repository is private, checks run on pull requests and are not repeated on `main` | The free minutes are limited, and a script proves that `main` has the same files as the branch that was checked | One more thing the script has to get right. Once the repository is public, the checks run on `main` too |
| 27 | Development needs no secret. `compose.yaml` has a made-up password for a database that only answers on the PC | Agents may never read a secret, so there must not be one that they need | Nobody may use this file for a real server |
| 28 | Staging and production have separate identities for GitHub in Azure. Gayashan decided this on 1 January 2027 | With one shared identity, a workflow started from `main` could change production without an approval | One more identity to set up and to check. Both applications still share the Container Apps environment and its free amount |

## New in version 1.1

Gayashan asked on 1 January 2027 for proof of who signs in and for every gap to be closed, and gave the lead the decisions for it.

| No. | Decision | Why | What it costs |
|---|---|---|---|
| 29 | Email and password, then a code by email. It changes the accepted risk about sign-in attempts and two-step sign-in | It proves that the person owns the address. An authenticator app or passkey is stronger, but needs more steps to set up and to recover | Email has to work, or nobody gets in. Whoever reads the mailbox can also get a new password |
| 30 | Accounts by invitation only, no open registration | The accounts belong to one company, and an open form on a public address could be used to send emails to strangers | The first administrator comes from a setting |
| 31 | The demo accounts take the same steps, and the screen shows the code | One path in the code, and nothing to get around | One more click for a visitor |
| 32 | Our own controller for the steps, with the building blocks of Spring Security, not `oneTimeTokenLogin` | Spring Security 7 can ask for a one-time token after a password. But it redirects between pages, and it has no counted tries and no limits. The screens here need JSON answers, five tries and limits | More code of our own, so more tests |
| 33 | Sessions in PostgreSQL. It changes the cost named in decision 6 | The application sleeps after five quiet minutes, and everybody was signed out then | At least two more queries for each request |
| 34 | SMTP and not the API of one provider | The provider can change with four settings, and a local mail catcher can stand in for it | No list of delivered and refused emails |
| 35 | An administrator reads everything and changes no record | The person who gives out accounts must not also import or approve | A company needs three people |

## 2. One lock and a run number

Approving has to survive two approvers at once, a retry, and an import that finishes while someone is reading. These were compared:

| Option | Would it be right? | Why it was not chosen |
|---|---|---|
| **One row lock, plus the last run that changed each result** | Yes. Tested with two sessions on PostgreSQL 18 | Chosen: one line of SQL, one number for the browser to send |
| A version number on every record (`@Version`) | Yes, if the browser sends all 5,000 versions | More data to send, and an approval needs 5,000 single updates |
| `SERIALIZABLE` isolation | Yes, if every failed transaction is tried again | The failure appears at commit, and needs a retry loop that is harder to test |
| Locking only the selected records | Only partly. An import can change which record an invoice belongs to by touching other rows | Easy to get deadlocks |
| `REPEATABLE READ` with the row lock | **No.** After waiting for the lock it still sees the old data. A test showed it | It would approve records twice, stopped only by the unique constraint |

The idempotency key is a unique column. A retry with the same key finds the saved approval and returns it. The hash of the user, the run and the sorted ids shows whether it is really the same request.

## What became of decisions 7 and 16

When the documents were compared with the code on 1 January 2027, the code used plain SQL through `JdbcTemplate` everywhere, and Hibernate nowhere. So there is only one way of reading data to learn, and the reason in decision 16 that names Hibernate does not apply. The order, deleting before inserting, is still needed. Gayashan decided on the same day to remove the unused library before the first release, and VM-71 did that. It removed Hibernate ORM and JPA. Hibernate Validator stays, because Spring Boot uses it to check requests. Only the name is the same. The comment about the sequences in migration V1 still names Hibernate, because a migration that has run is never edited. `docs/schema.sql` has the right comment.

## 10. The database refuses what must never happen

A foreign key can carry more than an id. `approval_item` points to `match_result` with the record, the invoice and the word `MATCHED`. So an approval of an unmatched record, or of a pair that was never matched, is refused by the database, and the match cannot be changed afterwards. In the same way, `approval` points to `app_user` with the word `APPROVER`.

Draft 1 left these to the Java code. Tests on PostgreSQL 18 showed that a preparer could be saved as the approver, that an approved record's result could be deleted, and that a supplier's invoice could be overwritten. All three are refused now.

## 13. Reading XML

| Option | What was found with Java 21 |
|---|---|
| DOM with `disallow-doctype-decl` | **Chosen.** Refuses every file with a DOCTYPE, which stops external files and entity bombs together |
| StAX with DTD support off | Reads a file with a DOCTYPE without complaint, and only fails if an entity is used. The file would look valid |
| Either one with Java's default settings | Reveals a local file through an external entity |
| Checking the full UBL schema | Works in tests. In the application it adds a large library and still says nothing about the fields VatMatch needs |

## 17. How the agents work together

| Option | Why |
|---|---|
| **Subagents with their own worktree** | Chosen. The lead starts them, each works on its own branch, and the result comes back to the lead |
| Agent teams | Experimental and off by default. They use far more tokens, cannot use separate worktrees, and do not resume well after a restart |
| Dynamic workflows | On a Pro plan they must be switched on in `/config`. They suit wide searches more than seven days of dependent work |
| One session that does everything | This is the fallback. The task list, checks and gates work the same way, only slower |
