# VatMatch: Git, checks and hosting

Draft 2, 24 December 2026. The first half says how work reaches GitHub. The second half says how it reaches the internet.

## Who appears on GitHub

**Everything on GitHub is done with Gayashan's account and carries only Gayashan's name.** Claude Code writes commits, pushes, opens pull requests and merges them as a tool under Gayashan's authority, in the same way as an editor or a script would.

| Rule | How it is enforced |
|---|---|
| The author and the committer of every commit are the ones of the repository's first commit | `scripts/check-git.mjs`, run by the Git hooks on the PC and again in CI |
| No co-author line, "Generated with" line, session link, robot emoji or tool name in a commit, pull request, review, merge or release | The same script. `.claude/settings.json` also switches off the lines Claude Code adds by itself |
| No bot account and no pull requests from bots | Dependabot sends alerts only |
| Pull requests are opened and merged only from Gayashan's PC, where `gh` is signed in as Gayashan | See below |
| Real co-authors, licences and security records stay | If another person contributes, they are named |

Three limits of the platform, stated openly instead of worked around:

- **Sessions of Claude on the web** reach GitHub through the Claude GitHub App. GitHub shows that app's badge on pull requests and comments made there, and nothing can switch it off. Such a session may push a branch with the right author and a name that follows the rule below, not the name it was given. It never opens, comments on or merges a pull request.
- **A merge on GitHub** gets GitHub itself as its technical committer, as for everyone who uses the merge button. The author is Gayashan, and that is what the pages show.
- **Commits show an email address.** The repository is public, so anyone can read it.

This rule is about GitHub. It does not change what is said about how VatMatch was made: the README, the CV and interviews say that AI agents did much of the work under Gayashan's direction.

## Branches and commits

One task has one branch and one pull request. The branch is named after the task, such as `feature/VM-20-approve-records-in-bulk`, and starts from the newest `main`.

A good commit is one real change that builds and passes its tests, together with those tests.

- The subject starts with a verb and a capital letter, has at most 72 characters, and has no full stop: `Refuse XML files that contain a DOCTYPE`.
- After an empty line, the body says why, if the subject does not already. Lines have at most 72 characters.
- Dates are the real ones. Commits are never empty, never split to raise the count, and never changed after they were pushed. A mistake is fixed by a new commit.

```text
Refuse XML files that contain a DOCTYPE

A DOCTYPE can make the parser open local files or call other servers.
No supplier document needs one, so the whole file is rejected with a
clear reason instead of being cleaned up.
```

**How many commits?** As many as there are real steps. A task usually has two to six, and the plan expected roughly 100 to 150 on `main`. On 1 January 2027 there were 420 without the merges, because there were more tasks than planned. The number was never a target. For example, the pull request for reading supplier files could have these:

1. Read a supplier invoice from UBL XML
2. Refuse XML files that contain a DOCTYPE
3. Limit the depth and size of XML files
4. Read credit notes and the invoice they reduce
5. Read zip files without trusting names or sizes

**Before every push**, the Git hook checks the author, the committer and the message of each new commit. It also refuses a push to `main` and a forced push.

## Pull requests

A pull request has about 400 lines of application code or fewer, not counting tests, test data, generated files and documents. If a task grows far beyond that, the lead splits it. The title is written like a commit subject, with the task at the end: `Approve records in bulk (VM-20)`. The description follows [the template](../.github/pull_request_template.md):

```text
## What changed
Approvers can approve up to 5,000 matched records in one step. If one of
them changed since the list was opened, nothing is approved and the answer
names the record.

## Why
R13, R14 and R15. Bulk approval is only safe if it cannot use old information.

## How it was tested
- ApprovalIT: 5,000 at once, one changed record, the same key twice
- Without the lock, the test for two approvers fails, as it should
- `node scripts/task.mjs verify VM-20` passed on 3f2a9c1

## Risks
The lock makes imports wait during an approval. The wait ends after
10 seconds with 503.
```

Open one with `node scripts/task.mjs pr VM-20 <file>`. It first checks the signed-in account, every commit and the text, then pushes, opens the pull request, and reads it back to confirm who GitHub shows.

## Reviews

The `reviewer` agent, which did not write the code, checks every pull request. Its report is posted as a comment, in neutral words that do not claim that Gayashan read the code personally:

```text
Checked at 3f2a9c1 against the acceptance criteria of VM-20.

- Must fix: ApprovalService.java:88 counts the saved rows after the history
  event is written, so a wrong count would still leave an event.
- Should fix: the answer for an unknown run says "invalid request". Say
  which field is wrong.

Everything else in the criteria is met. The lock is taken before the first
read, and the tests fail without it.
```

A fix is a new commit. The next comment says what was fixed and where, such as `Fixed in 8b41d07: the count is checked before the event is saved.` GitHub does not let anyone approve their own pull request, so these are comments and not approvals.

## Merging

`node scripts/task.mjs merge VM-20` merges only if the checks, the review and CI all passed on the newest commit of the branch, and the branch contains the newest `main`. The merge message says what `main` has now that it did not have before:

```text
Merge VM-20: Approve records in bulk (#17)

Approvers can approve up to 5,000 matched records in one step. A selection
that changed in the meantime is refused as a whole.

Task: VM-20
```

- **Merge commits, not squash.** The small commits stay readable on `main`, and `git log --first-parent` still shows one line for each task.
- The line `Task: VM-20` is how the project knows that the task is done.
- If `main` has moved, it is merged into the branch and everything is checked again. Branches are not rebased after they were pushed.
- The lead merges tasks. Gayashan decides at the gates, and can take back any merge with `git revert -m 1 <commit>`.

## Checks on every pull request

GitHub Actions runs these at the same time. The token can only read, every action is pinned to an exact commit, and `pull_request_target` is never used.

| Job | What it runs | Fails when |
|---|---|---|
| Changes | Finds out which parts the pull request changed | It cannot tell. Backend, Matching, Frontend, Image and Browser only run when their part changed. Policy, Secrets and Dependencies always run |
| Backend | `mvnw verify` | A test, the formatter, the package rules or the schema comparison fails |
| Matching | PIT, only if `matching` changed | Fewer than 85% of its changes are noticed |
| Frontend | `npm run check` | The linter, types, tests, build or the generated API types fail |
| Image | Builds the image and starts it once, from VM-19 on | It does not start within a minute, or runs as root |
| Browser | Builds the same image again and runs `npm run e2e` against it, from VM-28 on | A user story or the accessibility check fails |
| Policy | `scripts/check-git.mjs`, `check-docs.mjs`, `check-tests.mjs` | A commit or the pull request breaks the rules above, a link is dead, or a requirement has no test |
| Secrets | gitleaks, over the whole history | Anything looks like a password or a key |
| Dependencies | osv-scanner for the libraries of both halves, and Trivy for the image from VM-19 on | A known hole of level High or Critical has a fix |

- **A check that has never failed proves nothing.** When osv-scanner was tried for this plan, it could not download its database and still ended with "0 packages affected". So VM-04 shows each check a bad example first.
- Bad examples of commit messages are only tried on the PC. They are never pushed.
- A newer push stops the run of the older one. A job with nothing to check in a pull request is skipped, and that counts as green. Both save minutes.
- `task.mjs` knows which jobs have to be there. A job that is missing is not green.
- A merge to `main` that changes the application or its release files builds the image and updates staging. The same checks also run on `main`, because minutes are free for a public repository. While it was private they were not repeated there, and `task.mjs gate` proved that `main` had the same files as the branch that was checked.

Since 1 January 2027, a rule on GitHub protects `main` (`deploy/main-ruleset.json`). It requires a pull request and the nine checks, refuses forced pushes and deletion, and nobody can bypass it. A direct push was tried and refused. While the repository was private, GitHub Free could not do this, so the Git hook and the merge script did it on the PC. They still run. The rule asks for no approval, because nobody can approve their own pull request.

## The image

One image holds everything: the React files are built first and put inside the application. It runs as a normal user, contains only a Java runtime, and gets every setting from the environment. The same image goes to staging and production. CI labels it with the commit, and `GET /api/info` shows it.

After a merge that changes the application or its release files, `publish.yml` builds the image, starts it, looks for known holes, stores it on GitHub's registry (GHCR) and puts it on staging. It can also be started by hand. It uses the token that GitHub gives to each run, so nobody signs in to the registry on the PC.

The package is public, so Azure loads it without a password. The image contains no secret.

## Where it runs

Staging runs since 26 December 2026, and production since 1 January 2027: https://vatmatch-production.graystone-9cc779eb.southeastasia.azurecontainerapps.io

| | Local | Tests | Staging | Production |
|---|---|---|---|---|
| Application | `mvnw spring-boot:run`, which uses the profile `local`, and `npm run dev` | Started by the tests | Container Apps | Container Apps |
| Database | PostgreSQL 18 from `compose.yaml` | PostgreSQL 18 from Testcontainers | Neon, branch `staging` | Neon, branch `production` |
| Data | A sample month | Made for each test | The demo | The demo |
| Updated by | Hand | Each run | Every merge to `main` that changes the image or its release files | Gayashan's yes, for one tested image |

| Setting | Example | Secret |
|---|---|---|
| `SPRING_DATASOURCE_URL`, `_USERNAME` | The direct Neon address | No |
| `SPRING_DATASOURCE_PASSWORD` | | Yes |
| `VATMATCH_DEMO` | `true` | No |
| `VATMATCH_COMPANY_TIN`, `VATMATCH_COMPANY_NAME` | `999000001`, `VatMatch Demo Company` | No |
| `VATMATCH_PREPARER_HASH`, `VATMATCH_APPROVER_HASH` | BCrypt hashes, only without demo mode | Yes |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `native` on Azure, so that the application knows that the visitor uses HTTPS | No |
| `VATMATCH_COMMIT` | The commit, set when the image is built | No |

On the PC none of them has to be set, because the profile `local` has values for the database, the demo and the company. The others are only needed without demo mode, on Azure or in the image. What the application does with them, and that it stops when one is missing, is in [design.md](design.md#when-the-application-starts).

On the PC, Docker needs care: only 2.5 GB of memory and 14.6 GB on `C:` were free when it was checked. Docker's data goes to `D:` (Settings, Resources, Advanced), and `.wslconfig` limits it to 4 GB of memory.

## Database changes

- Flyway runs when the application starts. A migration that was merged is never edited. A mistake gets a new one.
- **Add first, remove later.** While a new version starts, the old one still uses the same database. So a release may add a column or table, but only the release after it may remove what the old version needs. This is also what makes going back possible.
- `docs/schema.sql` always describes the whole result, and a test compares it with the migrations.
- Neon is used through its direct address and not the pooled one, because Flyway needs a lock that lasts for a whole session. One application instance uses the default connection pool. When nobody uses the application, its last copy stops and the connections end, so the database can sleep.

## Azure and Neon

Staging was created after Gayashan said yes (VM-29), and production after the next yes (VM-34).

| Part | Choice | Why |
|---|---|---|
| Application | Azure Container Apps, 0 to 1 copies, half a core and 1 GB | It sleeps when nobody uses it, and costs nothing then |
| Database | Neon PostgreSQL 18, Free plan | It sleeps too. Azure's own PostgreSQL runs all day |
| Region | `southeastasia` (Singapore), with Neon in `aws-ap-southeast-1` (Singapore). If Azure refuses Container Apps or its free plan in `southeastasia`, use `malaysiawest`, still with Neon in Singapore | The subscription allows only `austriaeast`, `uaenorth`, `malaysiawest`, `eastasia` and `southeastasia`, as Gayashan read in the portal on 25 December 2026. Neon has no region in India or Sri Lanka, and an import sends many small queries, so the database stays close to the application |
| Sign-in for GitHub | One managed identity for staging and a second one for production, each with one federated credential | No password is stored anywhere, and no workflow can change production without Gayashan's approval on GitHub ([decision 28](decisions.md)) |

**The regions were the biggest unknown.** An Azure for Students subscription only allows a few regions, chosen by the policy "Allowed resource deployment regions". Gayashan read them in the portal on 25 December 2026, and the region row above uses them.

**A trap that most guides miss.** GitHub changed how it names a repository in its sign-in token. Repositories created after 15 July 2026, as this one was, use names with numbers. The credential in Azure must match them exactly:

```text
staging      repo:gayashan-indrasankha@171343211/VatMatch@1508925925:ref:refs/heads/main
production   repo:gayashan-indrasankha@171343211/VatMatch@1508925925:environment:production
```

The first name belongs to the identity of staging, and the second to the identity of production. Each may change its own application and join it to the shared Container Apps environment. It can do nothing else. The client id of production is a variable of the GitHub environment `production`. The names above come from GitHub's documentation and this repository's numbers. The first name was right: the first runs on `main` after VM-29 signed in to Azure with it. The second was right too: the first release signed in with it on 1 January 2027.

## Releasing

1. The lead shows which commit is on staging, its checks, and what changed.
2. Gayashan says yes. For production, the workflow also waits for Gayashan in GitHub's `production` environment.
3. A copy of the production database is saved with `pg_dump`. Gayashan runs it, because it asks for the database password ([how](runbook.md#production-the-steps-in-order)). No workflow checks that it was done.
4. The workflow starts the image that staging already runs, by its digest. If it does not become healthy, the old version kept answering in the trial on staging, while it was awake. This was not tried after the old version had gone to sleep, so go back at once with the command that `release.sh` prints.
5. `deploy/smoke.mjs` checks the public address: the commit in `/api/info`, both sign-ins, one refused request for each role, and the security headers.
6. For a release, the lead tags the commit that is running, such as `v1.0.0`, and publishes the release notes, which were written from the merge messages and passed `node scripts/check-git.mjs text <file>`. Then the tag, the image and `/api/info` name the same commit.

**Going back** is the same workflow with the digest of the version before. It was tried on staging and on production, and the times are in [the runbook](runbook.md).

## Watching it run

| What | How |
|---|---|
| Is it alive? | `/actuator/health/liveness` and `/readiness`. They do not ask the database, so checking them does not keep it awake |
| Is it right? | A scheduled run of `deploy/smoke.mjs` once a day (`.github/workflows/watch.yml`). GitHub sends an email when it fails |
| What happened? | The log of the container, in plain text: the start, the automatic reset and unexpected errors. It has no line for each request. Who did what is on the screen History. Kept 31 days in Log Analytics |
| What does it cost? | A budget alert at 5 US dollars a month. An alert only tells. It does not stop anything |

No service is used to keep the application awake. That would use up the free database hours. The first visit after a pause is slow, and the README says so.

## When something breaks

| What | What to do |
|---|---|
| A bad release | Go back to the digest before |
| The demo is full or a mess | Press reset. When the application wakes up more than 20 hours after the last reset, it also resets by itself |
| The data is damaged | Neon can go back up to 6 hours. After that, restore the last `pg_dump` into a new branch and switch to it. In demo mode, a copy whose last reset is older than 20 hours is emptied when the application starts, so such a copy is only looked at with demo mode off. On 1 January 2027 a copy of production was restored into an empty database on the PC, with the same number of rows in every table. Restoring into a new Neon branch and switching to it was not tried |
| The free database hours are used up | Requests that need the database fail with an error, and the application cannot start, until the next month or until Gayashan agrees to a paid plan. This was not tried |
| Azure refuses the region or the subscription | Deploy from the PC with `az`, try the other region, or fall back to the image on the PC with a recorded demo |
| A dependency has a hole | Dependabot alerts. Fix it within a week if it is High, and release |

## What it costs

| Part | Free part | If it is used up |
|---|---|---|
| Container Apps | 180,000 vCPU-seconds and 360,000 GiB-seconds a month, about 100 hours awake | About 33 US dollars a month for one application that never sleeps |
| Neon | 100 compute hours a month and 1 GB for the project | The database stops until the next month |
| Log Analytics | 5 GB a month | Charged for each GB. The log of a demo stays far below |
| GitHub Actions | Free for a public repository. While it was private, use for 12 US dollars a month was free, which is 2,000 minutes on a normal Linux computer | If it became private again and the minutes were used up, no check would start and nothing could be merged until the next month |
| Images, code, Dependabot | Free | |

The expected cost is zero. These numbers were read on 23 December 2026, some from pages that are not Azure's own, and VM-29 checked them again before staging was created ([the runbook](runbook.md)). VatMatch is a portfolio demo. It has no uptime promise, no second region and no support.

## After the release

- Once a month: read the Dependabot alerts, update what is needed in one pull request, and look at the cost. GitHub switches the daily check off after 60 days without activity in a public repository, so switch it on again if that happened.
- Before an interview: open the public address, reset the demo, and read [the interview plan](plan/interview.md).
- A new feature starts the way the others did: a requirement, a decision if the design changes, a task, a pull request.
