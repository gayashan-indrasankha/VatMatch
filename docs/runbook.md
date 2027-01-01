# VatMatch: runbook

How to run VatMatch on a PC and in Azure, and what to do when something breaks. Staging exists and has been tried, except what is marked "not tried yet" below. Production was created on 1 January 2027, and [its steps](#production-the-steps-in-order) say what has been done.

## What exists

| Part | Name | Where it is described |
|---|---|---|
| Image | `ghcr.io/gayashan-indrasankha/vatmatch`, stored by `.github/workflows/publish.yml` | [delivery.md](delivery.md#the-image) |
| Staging | Container App `vatmatch-staging` in resource group `vatmatch-staging-rg`, region `southeastasia` | [delivery.md](delivery.md#azure-and-neon) |
| Production | Container App `vatmatch-production` in the same resource group and environment: https://vatmatch-production.graystone-9cc779eb.southeastasia.azurecontainerapps.io | [below](#production-the-steps-in-order) |
| Databases | One Neon project in `aws-ap-southeast-1`, branch `staging` and its child branch `production`, each with its own password | [delivery.md](delivery.md#azure-and-neon) |
| Names and settings | `deploy/environments.json`. Nothing in it is secret | |
| Scripts | `deploy/azure.sh` (create), `deploy/release.sh` (release and go back), `deploy/backup.sh` (copy and restore trial), `deploy/try-bad-release.sh` (the trial of a bad release), `deploy/smoke.mjs` (check from outside) | |

## Free limits, read on 26 December 2026

The pages below were read on 26 December 2026, before anything was created. Pages without a date of their own are marked. Staging, the Neon project and the image exist now.

**The second reading of the free limits (criterion 5).** Gayashan accepted the credit (100 of 100 US dollars, until 14 June 2027), the cost (0.00 in December) and the budget, read in the Azure portal on 26 December 2026, as enough for the second reading of the free limits. New costs can still show later. The free amount of Container Apps was checked for Gayashan by an assistant, in saved copies of two Microsoft pages: the Microsoft Learn billing page (copy of 20 December 2026) and the pricing page (copy of 27 October 2026). Both say 180,000 vCPU-seconds, 360,000 GiB-seconds and 2 million requests per subscription per month. It was not read in the portal. The budget below is the check that something costs money.

| Resource | Limit that applies | Source and its date | With 0 to 1 copies, 0.5 core and 1 GB | What would cost money |
|---|---|---|---|---|
| Container Apps, consumption plan | Free each calendar month and subscription: 180,000 vCPU-seconds, 360,000 GiB-seconds, 2 million requests. Scaled to zero, nothing is charged. Health probes are not requests | learn.microsoft.com, Billing in Azure Container Apps, updated 25 March 2026. The Azure pricing page shows the same three numbers and has no date | 0.5 core uses 180,000 / 0.5 = 360,000 s = 100 hours a month. 1 GiB uses 360,000 s = 100 hours. So about 100 hours awake are free | More than 100 hours awake in a month. A dedicated workload profile (not added). Our own virtual network (not used). The price per second is not readable on the pricing page, so the cost after the free part is not stated here |
| Container Apps environment | No charge of its own for the Consumption profile of a WorkloadProfiles environment. Express mode was refused, see below | The same billing page | Free | A dedicated workload profile bills every hour. `azure.sh foundation` adds none, and fails if one exists |
| Log Analytics | First 5 GB each month and billing account are free. 31 days of retention are included | azure.microsoft.com, Azure Monitor pricing, no date on the page. learn.microsoft.com, cost calculations, updated 21 September 2026 | A daily cap of 0.15 GB (about 4.5 GB a month) is set by `azure.sh foundation`, so ingestion stops before the free part ends | More than 5 GB in a month (impossible with the cap), retention beyond 31 days, any dedicated cluster or Sentinel |
| Managed identity (user-assigned) | No charge for the identity or its federated credential | Not found as a sentence on a page that was read. It is Microsoft's long-standing position, but it was not confirmed today | Free, not confirmed today | Nothing known |
| Role assignments, resource group | No charge | Same: not confirmed today | Free, not confirmed today | Nothing known |
| Azure registry | Not used. The image is on GHCR | [delivery.md](delivery.md#the-image) | Zero | Creating one by mistake |
| Azure for Students | 100 US dollars of credit for 12 months, no credit card. When it runs out, Azure asks to move to pay-as-you-go, and otherwise disables the subscription | azure.microsoft.com, Azure for Students, no date on the page | The credit is not used while everything above stays free. If a limit is passed, the credit pays, and a disabled subscription stops the application instead of billing a card | A move to pay-as-you-go, which Gayashan has to choose |
| Neon Free plan | 100 compute hours a project and month, up to 2 compute units. 1 GB of storage in a branch, 10 branches, suspends after 5 minutes idle. 6 hours of restore history. 5 GB of transfer a month. No card is mentioned for the plan | neon.com, Plans, updated 23 December 2026 | 0.25 compute units for 400 hours, and it sleeps when idle | Nothing without a plan change: when a limit is reached, compute is suspended and requests answer 402 until the next period or an upgrade |
| Neon region | `aws-ap-southeast-1` (AWS Asia Pacific, Singapore) is listed | neon.com, Regions, updated 21 November 2026. The page does not say which Postgres versions exist, so the console is checked for version 18 when the project is made | The same | The same |
| GitHub: container registry | Public packages are free. A private package counts against 500 MB on GitHub Free | [delivery.md](delivery.md#the-image) | Free once public | A private image over 500 MB |
| GitHub: Actions | See [delivery.md, what it costs](delivery.md#what-it-costs). Every merge that changes the image now also builds it and starts staging, which would use minutes if the repository were private | Counted on 27 December 2026 from the run list: 187 runs in December used about 1,412 job minutes, each job rounded up to a whole minute. A pull request that changes code used 19 to 20, one that changes only documents 4, and Publish with Staging 5 | A merge that changes the backend, the frontend, the Dockerfile or one of the files that `publish.yml` names under `paths` costs one checks run for each push to its pull request, and one Publish run | From 20:02 UTC on 26 December to the end of 31 December 2026 GitHub started no job: "The job was not started because recent account payments have failed or your spending limit needs to be increased." At 00:04 UTC on 1 January 2027 jobs started again. By then the month was new and the repository was public, and it is not known which of the two was the reason. If this message comes back, nothing is merged until checks run again, and Gayashan looks at the billing page |

**Stop rule.** If the portal shows a price for anything on this list, or the Azure CLI asks for a payment method, nothing more is created and Gayashan is told. `bash deploy/azure.sh cleanup` deletes the resource group with everything in it: staging, and the public demo too. It lists the applications first, and asks for the name of the group. It is the last resort, and only Gayashan decides it.

**The identities for GitHub.** There is one for staging and one for production, decided by Gayashan on 1 January 2027.

| Identity | Who can use it (its only federated credential) | Where GitHub finds its client id | Its rights |
|---|---|---|---|
| `vatmatch-staging-deployer` (exists) | A run on the branch `main` that names no GitHub environment | The repository variable `AZURE_CLIENT_ID` | The role on `vatmatch-staging` and on `vatmatch-staging-env` |
| `vatmatch-production-deployer` | A job of the GitHub environment `production`, which waits for Gayashan and takes only `main` | The variable `AZURE_CLIENT_ID` of the environment `production` | The role on `vatmatch-production` and on `vatmatch-staging-env` |

Both get the same custom role, "VatMatch staging deployer" (`deploy/deployer-role.json`). Its name still says staging. Its rights are `containerApps/read`, `containerApps/write`, `containerApps/revisions/read`, `managedEnvironments/read` and `managedEnvironments/join/action`. It has no delete, no `listSecrets`, no wildcard and no `Microsoft.Authorization` action, so it cannot remove an application, ask Azure for its secrets or change roles. The built-in role Container Apps Contributor was not used, because it allows `containerApps/*/delete` and `*/action`, which includes `listSecrets`.

**What is shared, and what each identity can do with it.** On the Container Apps environment, both have `managedEnvironments/read` and `join/action`, and nothing that changes it. The three `containerApps` rights of the role do nothing there, because an application is not a child of the environment in Azure. Neither identity has a right on the resource group, the log workspace or the other identity. So the staging identity cannot change the production application or the environment through Azure.

**What two identities do not protect against.**

- The right to write an application includes its image. Whoever can use an identity can run any code in that application, which can then read that application's database password. Staging's password differs from production's.
- The staging identity can raise the size and the number of copies of staging. That uses the free amount, and the core limit of the environment, that production shares, and can cost money. The budget alert only tells.
- Both applications run in one environment and can reach each other over its network, as any visitor can reach them.
- The production release accepts the image that staging runs, and the staging identity decides what that is. The image must still be in this repository's registry and carry the commit that was typed, and Gayashan still approves. Read the image and the commit before approving.
- The approval guards what runs from GitHub. Gayashan's own sign-in on this PC (`az`, and `gh`, which can change the rules of the environment) reaches everything, and so does an agent that uses these sessions.

`azure.sh identity` reads the role, and the assignments and federated credentials of every identity that exists, back from Azure. `deploy/identity-check.mjs` fails unless the actions are exactly those of `deploy/deployer-role.json` (held to the list of five by `deploy/deployer-role.test.mjs`), no other role is assigned, each identity has exactly its own application and the environment, and it has exactly one credential with the subject in `deploy/environments.json`. The identity phase ran for staging on 26 December 2026 and for production on 1 January 2027. The second run first stopped at the update of the role, before production had any right, because the script sent the name of the role in a field that `az` does not read. VM-72 repaired it, and the comparison passed for both identities. **Tried on 26 December 2026:** `az containerapp update --image` works with this role on staging, without `listSecrets`. The job "Staging" of the Publish runs 51935008165 (started by hand) and 51944825509 (started by the merge of VM-58) signed in as the staging identity and released the new image. No right was added. Whether the role would also work with fewer than five rights was not tried.

GitHub's rules for the two variables, read on 1 January 2027: a variable of an environment [wins over the repository variable of the same name](https://docs.github.com/en/actions/reference/workflows-and-actions/variables#configuration-variable-precedence), and is [only available to jobs that name the environment](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments#environment-variables). If the variable of `production` is missing, the production job gets staging's client id, and the sign-in fails because that identity has no credential for `production`. This was not tried.

## Staging: the steps in order

Who does each step: **Gayashan** (a sign-in, the browser, a password) or **agent** (a command from this list, after Gayashan's yes of 26 December 2026). Every command can be read before it runs: the Azure commands are all in `deploy/azure.sh`.

| # | Who | What | Command or action | Creates or costs |
|---|---|---|---|---|
| 1 | Gayashan | Install the Azure CLI | `winget install --exact --id Microsoft.AzureCLI`, then open a new terminal and run `az --version` | A program on this PC |
| 2 | Gayashan | Sign in to Azure in the browser | `az login`, then `az account show` and tell the agent that the subscription is the Azure for Students one | Nothing |
| 3 | agent | Look at the account and the providers | `bash deploy/azure.sh check` | Nothing |
| 4 | Gayashan | Neon: sign in at console.neon.com, make a project in region AWS Asia Pacific (Singapore), Postgres 18 if offered, a database called `vatmatch` and a role called `vatmatch_app`. Rename the first branch to `staging`. Check that the plan says Free. Open Connect, switch off connection pooling, and tell the agent the host name, database and role (the password is not told to anyone) | Browser | The Neon project, free |
| 5 | agent | Write the host name, database and role into `deploy/environments.json`, as `SPRING_DATASOURCE_URL` (`jdbc:postgresql://<host>/vatmatch?sslmode=require`) and `SPRING_DATASOURCE_USERNAME`, and commit | Edit and commit | Nothing |
| 6 | lead | Merge VM-29 (after staging passed `verify` and the review). The workflow cannot start from a branch, because it only stores the image of `main`. Nothing starts on this merge: the variable `DELIVERY` is not set yet | `node scripts/task.mjs merge VM-29` | Nothing |
| 7 | agent | Store the image once | `gh workflow run publish.yml --ref main`, then `gh run watch`. The digest is the last line of the step "Store it" | A private package on GHCR, free |
| 8 | Gayashan | Make the package public. **This cannot be undone**, and shows the compiled application. GitHub, your profile, Packages, `vatmatch`, Package settings, Danger Zone, Change visibility, Public | Browser | Free |
| 9 | agent | Show that the image loads without signing in | `docker logout ghcr.io`, then `docker pull ghcr.io/gayashan-indrasankha/vatmatch@sha256:<digest>` | Nothing |
| 10 | agent | The resource group, the log workspace with its cap (an existing one is reused and the cap is read back), the Container Apps environment in WorkloadProfiles mode with the Consumption profile only, and a diagnostic setting that sends the logs to the workspace. The script prints `environmentMode` and the profiles, and stops with FAIL unless the mode is WorkloadProfiles and every profile is Consumption | `bash deploy/azure.sh foundation` | Free, see the table |
| 11 | agent | The application, from the pinned digest, at zero to one copies | `bash deploy/azure.sh app ghcr.io/gayashan-indrasankha/vatmatch@sha256:<digest>`. Then write the printed address as `url` in `deploy/environments.json` and commit | Free, see the table |
| 12 | Gayashan | Type the database password. Azure portal, the container app `vatmatch-staging`, Security, Secrets, `db-password`, replace the placeholder text, Save. The password comes from Neon, Connect, and goes nowhere else | Browser | Nothing |
| 13 | agent | Restart so the secret is read, then check staging from outside | `bash deploy/azure.sh restart`, then `node deploy/smoke.mjs staging --commit <commit of the image>` | Nothing |
| 14 | agent | The identity for GitHub for staging: federated credential for `main`, the custom role, its two assignments, and the repository variables `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID` (identifiers, not secrets) | `bash deploy/azure.sh identity` | Free, see the table |
| 15 | agent | Switch the delivery on. From now on every merge that changes the image reaches staging | `gh variable set DELIVERY --body on` | GitHub minutes |
| 16 | Gayashan | Cost alert. Azure portal, Cost Management, Budgets, Add: scope the subscription, amount 5 US dollars, monthly, alerts at 80% and 100% of the actual cost, your e-mail. Done as `vatmatch-monthly-5`. The second reading of the free limits is described above | Browser | Nothing. An alert tells, it does not stop anything |
| 17 | agent | The trial of a bad release, then back to the good one, timed | `bash deploy/try-bad-release.sh`, then `bash deploy/release.sh staging <image>` | Free, see the table |
| 18 | lead | The first run of the job "Staging" after the merge and step 15 shows whether the sign-in name for GitHub is right **and whether the role is enough**. Look at that run, and at `/api/info` | `gh run list --workflow publish.yml` | GitHub minutes |

If step 18 fails with "AADSTS70021" or a subject that does not match, read the subject in the message and compare it with `oidcSubject` in `deploy/environments.json`. The federated credential is changed with `az identity federated-credential update`.

## State of staging

| Step | Result |
|---|---|
| 9, the image without a sign-in | Gayashan made the package public after the checks in the pull request. The image was pulled without signing in to ghcr.io, as it must be |
| 13, restart and check | After the password was typed, the restart and `node deploy/smoke.mjs staging --commit 961d64da596317d65c74cf33421cb979f0ebdba1` passed 13 of 13 checks, with both sign-ins |
| 14, the identity | The first attempt stopped at a file path error after the identity and the federated credential were made, and before the role. It was run again after the fix. Its read-back is described above |
| 16, the budget | `vatmatch-monthly-5`: 5 US dollars a month, alerts at 80 and 100 percent of the actual cost. It was read back with `az consumption budget list` |
| 17, the trial of a bad release | Two runs, below |
| 15, delivery on | `DELIVERY` is `on` since 26 December 2026, after the merge of VM-29 |
| 18, the first staging job | Publish run 51935008165 on 26 December 2026 (started by hand, with staging) signed in by OIDC as the identity, and `/api/info` showed commit ea274d2. The role was enough |
| A merge that reaches staging by itself | VM-58 was merged at 12:02:11 UTC on 26 December 2026 as d854ec7. Nothing was started by hand. Its push started Publish run 51944825509 (Publish 12:02:16 to 12:04:47, Staging 12:04:49 to 12:06:37). Asking `/api/info` every 15 seconds from the PC showed d854ec7 at 12:06:36 UTC, 265 seconds after the merge |

## Why the environment is made in WorkloadProfiles mode

On 26 December 2026 the first `az containerapp env create` (containerapp extension 1.3.0b6, with no mode given) made an environment whose `properties.environmentMode` was `Express`. Express was refused for three reasons: `az containerapp revision restart` does not work in it, it has no multiple revisions, and its free grant is not documented, so the zero-cost claim of the cost table would not hold. Gayashan agreed to delete that environment and the application in it. The resource group and the log workspace were kept.

Now `azure.sh foundation` always passes `--environment-mode WorkloadProfiles` (the option is in preview in the extension). That mode comes with the Consumption profile. No other profile is added, because a dedicated profile is billed for every hour. The script reads the result back and fails unless the mode is `WorkloadProfiles` and every profile has type `Consumption`. The same facts can be seen later with:

```text
az containerapp env show -n vatmatch-staging-env -g vatmatch-staging-rg --query "{mode:properties.environmentMode, profiles:properties.workloadProfiles}"
```

The application names the profile in `deploy/app.template.yaml` (`workloadProfileName: Consumption`).

**Logs without a shared key.** The environment is made with `--logs-destination azure-monitor`, and `az monitor diagnostic-settings create` sends all logs (not the metrics) to the workspace named in `deploy/environments.json`. The other way, `--logs-destination log-analytics`, needs the shared key of the workspace on the command line, which is not allowed here. The workspace `workspace-vatmatchstagingrgk3AR` already exists, with 31 days and a daily cap of 0.15 GB. The script reuses it, sets the same values again, and prints the cap after every run. Source: Learn, "Log storage and monitoring options in Azure Container Apps", updated 21 August 2026. In this mode the Logs query page of the portal is off, but the workspace can still be queried.

**Git Bash.** `azure.sh` sets `MSYS_NO_PATHCONV=1` and `MSYS2_ENV_CONV_EXCL='*'`. Without them Git Bash turned `/subscriptions/...` into `C:/Program Files/Git/subscriptions/...`, and the first creation of the application failed.

## Releasing and going back

A release starts one image, given by its digest, and waits until `/api/info` shows the commit of that image:

```text
bash deploy/release.sh staging ghcr.io/gayashan-indrasankha/vatmatch@sha256:<digest> [commit]
```

**Staging:** going back is the same command with the digest that was running before. `release.sh` takes that digest from the revision that is answering now (not from the template, which holds a failed image after a failed release), prints it first, and prints the way back when it ends, also when the update itself fails: the full command for staging, the Release workflow with its inputs for production. Azure Container Apps runs one revision at a time and moves traffic to a new revision only when its probes pass, so a revision that does not start does not get the traffic of the old one. The trial below showed that the old revision kept answering while it was awake, within about five minutes of the bad release. **Not tried:** what a visitor gets after the old revision has scaled to zero while the failed revision is the newest one. Staging sleeps most of the time, so after a failed merge the printed image to go back to is the answer, not waiting.

| Measured | Result |
|---|---|
| First run of the trial, 26 December 2026 | Checks (a) and (b) failed, and the cause was the checks, not staging. They judged `trafficWeight`, which showed 100 on the failed new revision (`vatmatch-staging--0000001`, active, Unhealthy, Failed) and 0 on the old one (`vatmatch-staging--drajg7q`, active, Healthy, RunningAtMaxScale). In single revision mode that number names the target. Azure keeps sending requests to the existing revision until the new one is ready (Learn, container-apps/revisions, zero downtime deployment). The smoke check passed 13 of 13, with both sign-ins, which need the database that only the old revision could reach. Going back took 151 seconds, by `release.sh` with the accepted image to a passing smoke check |
| Change after the first run | The checks were changed and the step is run again. (a) is now: the new revision is not Healthy, whatever its runningState, because a healthy revision can be asleep. (b) is: the old revision is active, Healthy, and Running or RunningAtMaxScale. `trafficWeight` is printed only as information |
| Second run, 26 December 2026, at 2148fb5 | All three checks passed. The revision `vatmatch-staging--0000003` (bad database address) was Unhealthy and Failed after 120 s, with `trafficWeight` 100 (information only). The revision `vatmatch-staging--0000002` stayed active, Healthy and RunningAtMaxScale. Smoke passed 13 of 13. The restore with `release.sh` and the same image passed smoke after 104 s, but with the same image that smoke may have been answered by the old revision. The new revision `vatmatch-staging--0000004` was Healthy at 07:20:28 UTC and was the only revision from 07:21:12 UTC, and smoke passed again then. A release of a new commit is judged by `smoke --commit`, which can tell the versions apart |
| Limit of check (a) | It also passes for a revision that was never started (a health state of None or Unknown). The recorded runs show Unhealthy and Failed, so Azure did start the bad revision. The check was not changed again |

**Production:** going back is the Release workflow in GitHub Actions, never a command on a PC, because the workflow waits for Gayashan's approval. Fill in the image and the commit that `release.sh` printed, and tick `going_back`. Without the tick, the workflow refuses every image that staging does not run now. With it, the owner of the image and the commit in its label are still checked. **Tried on production on 1 January 2027**, see [the measured times](#production-the-steps-in-order).

The steps of production are below. **Before release.yml is started once, the GitHub environment `production` must exist and allow only `main`** (step 6). The sign-in name `...:environment:production` has no branch in it, and GitHub creates the environment with no rules if it does not exist.

## Production: the steps in order

Gayashan said yes at gate G5 on 1 January 2027. Steps 1 to 6 were done on that day, and step 9 found the approval protected from administrators. Steps 7 and 8 were done on the same day with the image of commit 3159868, and `node deploy/smoke.mjs production` passed. Steps 9 to 14 were done on the same day too: the release of commit c1f8156 (run 53121072304), the drill (runs 53121887303, 53122019139 and 53122409025) and the daily check, started by hand (run 53119775630). For step 15, GitHub refused the push with "Changes must be made through a pull request", and `main` did not change. Gayashan did step 16 by hand. The application is created before the merge, because the check of VM-34 asks the public address. **agent** means a command that an agent runs after that yes, for exactly that step.

**What is shared with staging.** Production is a second container app, `vatmatch-production`, in the same resource group and the same Container Apps environment, with the same log workspace. It has its own identity for GitHub (see above). A second environment is not possible here: `az containerapp list-usages -l southeastasia`, read on 31 December 2026, showed a limit of 1 managed environment with 1 used. [Microsoft's quota page](https://learn.microsoft.com/en-us/azure/container-apps/quotas) (updated 16 October 2026) says that the default depends on the type of the subscription, and gives no number for students. Both applications share the free 180,000 vCPU-seconds, so about 100 hours awake a month together, and Neon's 100 compute hours. The daily check wakes production for a few minutes, a few hours a month by estimate. A public address can also be visited by anybody, so the budget alert matters.

| # | Who | What | Command or action | Creates or costs | Can it be undone? |
|---|---|---|---|---|---|
| 1 | Gayashan | Say yes to a public deployment (G5) | | Nothing | |
| 2 | Gayashan | Neon console: a branch `production` from `staging`. Reset the password of `vatmatch_app` on the new branch, so that it differs from staging's. Open Connect, switch off connection pooling, and tell the agent the host name | Browser | Free, shares the limits above | Yes, the branch can be deleted |
| 3 | agent | In `deploy/environments.json`, under `production`: the address as `SPRING_DATASOURCE_URL`, in the form of staging's, and `url` as `https://vatmatch-production.graystone-9cc779eb.southeastasia.azurecontainerapps.io` (the name of the app before the domain of the environment; step 7 prints it, and the two must agree). Commit | Edit and commit | Nothing | Yes |
| 4 | Gayashan | Make the repository public. **Done:** GitHub showed it as public on 1 January 2027, and Gayashan confirmed it | | Free. Actions became free | **No.** It can be made private again, but what was copied stays copied |
| 5 | agent | Protect `main`: a pull request, the nine checks, no forced push, no deletion, no approval, no bypass. A job that its `if` skips reports success and does not block. `Changes` is required too, so a failure of it cannot let the jobs that it skips through | `gh api --method POST repos/gayashan-indrasankha/VatMatch/rulesets --input deploy/main-ruleset.json` | Free | Yes, in Settings, Rules |
| 6 | agent, then Gayashan | The environment `production`: reviewer Gayashan, who may approve their own run, and only the branch `main`. Then Gayashan, in Settings, Environments, `production`, clears "Allow administrators to bypass configured protection rules" | `gh api --method PUT repos/gayashan-indrasankha/VatMatch/environments/production --input deploy/production-environment.json`, then `gh api --method POST repos/gayashan-indrasankha/VatMatch/environments/production/deployment-branch-policies -f name=main -f type=branch` | Free | Yes |
| 7 | agent | Create the application from image **A**, which staging runs at that moment. It is public from this moment | `ENVIRONMENT=production bash deploy/azure.sh app <A>` | Free within the shared limits | The application can be deleted by Gayashan. What visitors saw cannot |
| 8 | Gayashan, then agent | Type the password of the Neon branch `production` into the secret `db-password` of `vatmatch-production` in the portal. Then restart and check | `ENVIRONMENT=production bash deploy/azure.sh restart`, then `node deploy/smoke.mjs production --commit <commit of A>` | Nothing | Yes |
| 9 | agent | The identity for production, `vatmatch-production-deployer`: one federated credential for the GitHub environment `production`, the role on `vatmatch-production` and on the Container Apps environment, and the variable `AZURE_CLIENT_ID` of that GitHub environment. It needs step 6, and stops if there is no reviewer, if administrators can skip the approval, or if anything but the branch `main` may deploy. The run must end with `ok exactly ... the identity of staging for staging only, the identity of production for production only` | `ENVIRONMENT=production bash deploy/azure.sh identity` | A managed identity, a credential and two assignments. Free (not confirmed, see the table) | Yes: remove its two role assignments, then the identity, then the variable (commands below the table) |
| 10 | Gayashan, then agent | Copy the database, and try the copy (see below) | `bash deploy/backup.sh dump production`, then `bash deploy/backup.sh restore <file>` | A file on this PC | Yes |
| 11 | lead | Merge the pull request of VM-34. `deploy/environments.json` changes, so Publish puts a new image on staging. Note its digest: **B** | `node scripts/task.mjs merge VM-34` | Nothing | By a revert |
| 12 | agent, then Gayashan | Release image B by the workflow. Gayashan approves it on the run's page | `gh workflow run release.yml --ref main -f image=<B> -f commit=<commit of B>` | Free | By step 13 |
| 13 | agent, then Gayashan | The drill, below | `gh workflow run release.yml ...` | Free | |
| 14 | agent | Show that the daily check works, and that the check can fail | `gh workflow run watch.yml --ref main`, then `node deploy/smoke.mjs production --commit 0000000000000000000000000000000000000000 --wait 0`, which must FAIL | GitHub minutes, free when public | |
| 15 | Gayashan | Show that a push to `main` is refused. Use a commit that is already reviewed and harmless, because if the rule is wrong it stays on `main`. `--no-verify` passes by the Git hook of the PC, so that GitHub answers | `git push --no-verify origin <commit>:main`, which GitHub must refuse with a rule violation | Nothing | **No**, if it is accepted |
| 16 | Gayashan | Do the main story on the public address by hand, then reset the demo | Browser | Nothing | |

**Undoing step 9**, only after Gayashan's yes. `az role assignment list --assignee <principalId> --all` shows its two assignments, and `az role assignment delete --ids <id of the first> <id of the second>` removes them. List them again: nothing may be left. Then `az identity delete -n vatmatch-production-deployer -g vatmatch-staging-rg` removes the identity with its credential. The principal id is shown by `az identity show` with the same two names, so read it first. Then `gh variable delete AZURE_CLIENT_ID --env production`. These commands have not been run.

**The drill of going back** (step 13). Each run waits for Gayashan's approval.

1. Start the Release workflow with image A and **without** `going_back`. It must fail, because staging runs B. This shows that the guard works.
2. Start it with image A and `-f going_back=true`. Time it twice: from the start of the run to "All checks passed" (with the wait for the approval), and from the approval to that line.
3. `node deploy/smoke.mjs production --commit <commit of A>` must pass.
4. Start it with image B and without `going_back`, and check with `--commit <commit of B>`.

| Measured on production | Result |
|---|---|
| Going back from c1f8156 to 3159868, start to passing check | 3 min 30 s on 1 January 2027, with the wait for the approval |
| The same, approval to passing check | 1 min 46 s |
| The old image without `going_back` | Refused: "Staging runs c1f8156..., not 3159868..." |
| Copy of the Neon database, restored and compared | 1 January 2027: 17 tables, every row count the same |

**The copy before a release.** Before every release to production, Gayashan runs `bash deploy/backup.sh dump production` in a terminal and types the database password when asked. A workflow cannot do this without the password stored in GitHub, so nothing forces this step. The copy and its row counts are written to `vatmatch-backups` in the home folder of this PC (or the folder in `VATMATCH_BACKUPS`). There is no second copy elsewhere. It holds the password hashes, so it stays out of the repository. `bash deploy/backup.sh restore <file>` restores it into a PostgreSQL container without a network, compares the rows of every table with SQL, and removes the container. No application touches that database, so the demo reset cannot empty it first. Both commands were run for production on 1 January 2027.

## Checks on a running copy

`node deploy/smoke.mjs staging` signs in with both demo accounts, checks that each is refused what the other role may do, looks at the security headers, and shows the commit. It writes one refusal into the history of the demo, the refused approval. A refused note is not kept. Its own tests (`node --test deploy/smoke.test.mjs`) run against a fake of the application, and each check has been shown a bad example.

## The upload of the High finding, with the limits of staging

Finding 1.1 of the review (docs/status/findings.md) was a purchase file in which every row has the same record number. It was repeated on 27 December 2026 on the PC, in a container started as `deploy/check-image.mjs` starts it: 0.5 CPU, 1 GB of memory and no swap, demo mode, its own PostgreSQL. The file had 10,000 rows with the record number PV-1 and was 560,088 bytes. The preparer uploaded it twice through the API.

| Commit | First upload | Second upload | Afterwards |
|---|---|---|---|
| 65c5482, main before VM-32 | No answer after 36.2 s. The memory rose from 250 MiB to 831 MiB, then the JVM stopped with exit code 3 (`-XX:+ExitOnOutOfMemoryError`) | Connection refused | The server was down |
| 3628816, the branch of VM-32 | 201 in 0.7 s, 10,000 rows refused | 201 in 0.4 s, 10,000 rows refused | Still running, 252 MiB, no restart, `/api/info` answered 200 and a new sign-in worked |

So VM-32 is what keeps the server up. **Not proven yet:** the same upload on staging itself. VM-32 was merged on 1 January 2027, and the upload was not tried there.

## Running it on a PC

[The README](../README.md#start-it-on-your-own-computer) has the commands that start the database, the server and the screens.

| To | Do |
|---|---|
| Stop | Ctrl+C in both terminals, then `docker compose stop` in the main folder |
| Start again | The same commands as in the README. If the last reset is less than 20 hours old, the data is still there. **If it is older, the server empties the data and loads the sample month**, because the PC runs in demo mode too |
| Begin with an empty database | `docker compose down --volumes`, then start again. **This deletes the local data for good.** The sample month is loaded again |

## Restoring a copy of the database

Neon can go back up to 6 hours by itself. For anything older, a copy made with `pg_dump` is restored into an **empty** database, never over the damaged one. The names `db` and `empty-db` stand for two PostgreSQL 18 containers.

```text
mkdir -p reports
docker exec db pg_dump -U vatmatch -d vatmatch --format=custom --no-owner --no-privileges > reports/vatmatch.dump
docker exec -i empty-db pg_restore -U vatmatch -d vatmatch --no-owner --no-privileges --exit-on-error --single-transaction < reports/vatmatch.dump
```

Run them in Git Bash in the main folder. Windows PowerShell 5.1 changes the bytes of a file written with `>`, and has no `<`. Git ignores `reports/`, which matters because the copy holds the password hashes. With `--single-transaction`, the restore brings back everything or nothing.

**Do not start the application in demo mode on a copy whose last reset is more than 20 hours old.** It empties the restored data at once and loads the sample month. So check the copy in this order:

1. Compare the number of rows of every table in both databases with SQL, before any application uses the new one.
2. To look at the data on the screens, start the application with `VATMATCH_DEMO=false`, and with BCrypt hashes in `VATMATCH_PREPARER_HASH` and `VATMATCH_APPROVER_HASH`. Nothing is reset then. The accounts are called `preparer` and `approver`, and they stay in the database.
3. The public demo has demo mode on, so there an old copy only lives until the next start. Restoring one is useful to look at what happened, not to keep the data in the demo.

| Tried on the PC on 31 December 2026 | Result |
|---|---|
| A copy with the sample month, the October samples and one approval of 4 records | 233,931 bytes. All 17 tables had the same number of rows, and the sequences, triggers, constraints and indexes were the same. Started in demo mode a few minutes after the reset, the application showed the 4 approved records with Rs 18,540.00 |
| The same copy again, into the database that was now filled | Refused with an error, as it should be |
| The same copy with every time in the history moved back by 21 hours, started in demo mode | The application reset the demo at start. None of the 4 approved records was left |
| The same old copy, started with `VATMATCH_DEMO=false` and two hashes | No reset. The 4 approved records were there with Rs 18,540.00 |

The application was a local trial merge of main with VM-32, 33, 61, 62, 63 and 65.

**A copy of a Neon database** is made and tried with `deploy/backup.sh` (see "Production: the steps in order"). To put a copy back into Neon, make a new branch and in it a new, empty database (Neon console, Databases), then run these two in Git Bash in the main folder. Each asks for the password in the terminal, and the copy is mounted and named by its path. **Neither has been run.**

```text
MSYS_NO_PATHCONV=1 docker run --rm -it -e PGSSLMODE=require -v "C:/Users/<name>/vatmatch-backups:/backup:ro" postgres:18 pg_restore -h <host> -U vatmatch_app -d <empty database> -W --no-owner --no-privileges --exit-on-error --single-transaction /backup/<file>.dump
MSYS_NO_PATHCONV=1 docker run --rm -it -e PGSSLMODE=require -v "$(pwd -W)/deploy:/deploy:ro" postgres:18 psql -h <host> -U vatmatch_app -d <empty database> -W -X -q -At -f /deploy/counts.sql
```

The second prints the rows of every table, which must be the lines of the `.counts` file beside the copy. Compare them before the application is pointed at the new database, and keep in mind what demo mode does to an old copy (above).

## The slowest known month, with the limits of staging

Tried on 31 December 2026 on the PC, with the image of the trial merge that is named under "Restoring a copy of the database". The server ran in a container with 1 GB of memory and no swap, demo mode, and its own PostgreSQL without limits. The month was written straight into the tables: 49,988 records and 50,000 invoices of one supplier, in the shape of the last row of [the measured months](learn/matching.md). Then `purchases.csv` with 12 records was uploaded through the API, and once more with one amount changed. Each upload matches everything again.

| Processor limit | Runs | First upload, every result new | Second upload | Processor time of one upload | Highest memory |
|---|---|---|---|---|---|
| Half a core, as on staging | 3 | 58.3, 60.3 and 56.8 s | 42.3, 43.4 and 40.2 s | 20.1 to 22.5 s (two runs) | 834 MiB |
| Four cores | 2 | 63.8 and 35.3 s | 33.2 and 24.7 s | 20.1 and 25.1 s (one run) | 851 MiB |

All uploads answered 201, and the server was never stopped for its memory. The two runs with four cores differ a lot, and the reason is not known. It is also not known why a whole upload needed only 20 to 25 s of processor time, while the matcher alone took about 30 s for numbers of the same shape on 30 December. So the slowest month can take longer than this table shows. **Not tried:** the same on staging itself, where a core may be slower and the database is further away.

## When something goes wrong

| What you see | What to do |
|---|---|
| The first visit takes 30 seconds or more | Normal after a pause. Both the application and the database wake up |
| `smoke.mjs` says the old version still answers, or `release.sh` prints FAIL and does not say that the demo is full | The new revision did not become healthy. `az containerapp logs show -n vatmatch-staging -g vatmatch-staging-rg --type system` and `--type console` show why. Go back with the command that `release.sh` printed |
| `smoke.mjs` or `release.sh` says that the demo is full, and nothing else failed | The new version answers, but the demo holds its 20,000 history events, so the check of the roles could not be made. Sign in as the preparer, press "Reset the demo", and run the `smoke.mjs` line that `release.sh` printed. This deletes what visitors uploaded. Going back is not needed |
| HSTS is reported missing on the https address | Azure's front end ends TLS, so the application only sees HTTP unless it trusts `X-Forwarded-Proto`. `SERVER_FORWARD_HEADERS_STRATEGY=native` is set for that. If the header is still missing, tell the backend engineer |
| Neon answers 402 | The free hours or transfer are used up. See [delivery.md](delivery.md#when-something-breaks) |
| Anything costs money | Look in the portal what it is, and tell Gayashan. `bash deploy/azure.sh cleanup` stops everything, but it also deletes the public demo |
