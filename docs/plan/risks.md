# VatMatch: risks and feasibility

Written on 24 December 2026, before the build started.

## Does it fit into seven days?

| Question | Answer | Based on |
|---|---|---|
| Can it be built with these tools? | **Yes.** All libraries resolve together, the hard SQL works with two sessions, the matching rules hold in 543,327 random cases, and the agent setup runs | Tests, listed in [review.md](review.md) |
| Is there enough working time? | **Yes, if the estimates are roughly right.** About 15 hours of running agents in seven days | An estimate for each task. Nothing was measured yet |
| Is the Pro plan enough? | **Not known.** This is the biggest doubt | Limits are shared by the lead, both engineers and the reviewer |
| Does Gayashan have the time? | **Only with about two and a half hours a day.** Without them the code may be finished, but not understood | An assumption. The deadlines of TrafficTwin-AI were not known |
| Can it be public by Day 7? | **Likely**. The subscription allows `southeastasia` and `malaysiawest`. Whether Container Apps runs there is not known yet | Gayashan read the policy in the portal on 25 December 2026 |

So the honest answer is: the core is possible in seven days, and nobody can promise it before Day 1 has been measured.

**How Day 1 answers it.** Day 1 is about 9% of all agent work. Read the weekly limit in `/usage` before VM-02 and after the last task of that day:

| Day 1 used | It means | Choose |
|---|---|---|
| Less than 9% of the weekly limit | The rest probably fits into the week | Continue on Pro |
| 9% to 18% | It needs about two weekly limits | Take two weeks on Pro, or one month of Max. Max was 100 US dollars a month in December 2026, for five times the usage of Pro |
| More than 18% | Pro would take more than two weeks | One month of Max, or cut the scope as described in [the roadmap](roadmap.md#if-it-takes-longer) |

Usage credits are a third way. Set a spending limit first. All of this is Gayashan's decision, and nothing is bought without it.

## Risks

| No. | Risk | Likely? | What it would cost | What the plan does | First sign |
|---|---|---|---|---|---|
| K1 | Usage limits stop the work | High | Days | Measure on Day 1. Small tasks, `checkpoint`, one engineer instead of two | `/usage` above 80% by midday |
| K2 | The Azure subscription does not allow a useful region, or Container Apps | Medium | The public address | Look on Day 0, ask on Day 4, try on Day 5 and not on Day 6. Another region, or the image on the PC with a recorded demo | The policy page |
| K3 | The PC runs out of memory or space. 2.5 GB of memory and 14.6 GB on `C:` were free | High | Slow or failing tests | Docker on `D:` with 4 GB, other programs closed, one engineer if needed. CI repeats every test on GitHub's computers | The preflight warns |
| K4 | The scripts or hooks behave differently on Windows. They were only tested on Linux | Medium | A few hours | The preflight runs all their tests on the PC before anything is merged, and VM-01 plays the whole path once with a real pull request. Without hooks, the Git hooks and CI still check commits | A failed line in the preflight |
| K5 | Agents copy examples for older versions of Spring, Jackson or TypeScript | High | Repeated failures | Agents look up current documentation, all libraries are fixed in VM-02 and VM-03, three failures stop an agent | The same error twice |
| K6 | The code and its tests share one misunderstanding | Medium | Wrong matches that look right | Two agents, worked examples written before the code, protection removed on purpose, held-out seeds | A rule that no test can break |
| K7 | Gayashan cannot explain the code in an interview | Medium | The purpose of the project | The learning notes in [docs/learn](../learn), notes for the five hard parts, one change by hand in each, practice questions | "The agent did that" as an answer |
| K8 | The evaluation misses Q1 or Q2. In a simulation by an independent reviewer, both were met, but Q2 only by about half a percentage point | Medium | A weaker headline | Report the real number, or change the rules once and use new seeds. The rules prefer a person's decision over a wrong match | The building seeds in VM-25, before the final ones |
| K9 | Another name or app appears on GitHub | Low | Gayashan's rule is broken in public | Settings, Git hooks, CI and a look at GitHub after each step. Web sessions never open pull requests | VM-01, or the script stops |
| K10 | Work for TrafficTwin-AI takes the evenings | Medium | Days | Every merged task and gate is a safe place to stop | A gate that waits more than a day |
| K11 | The free database hours are used up, or the first visit is slow | Medium | A bad first impression | No timer keeps it awake, the README warns, a video shows the rest | The meter in Neon |
| K12 | Somebody uploads real data to the demo | Low | A privacy problem | A warning next to the button, no file contents are kept, a reset by itself | The history |
| K13 | More and more features | Medium | The end date | Features freeze at G4. New ideas go into a list | A task without a requirement |
| K14 | A secret gets into Git | Low | A replaced password and an unpleasant evening | Nothing on the PC needs a secret, scans of the whole history, sign-in to Azure without a password | gitleaks in CI |
| K15 | The 2,000 free minutes of GitHub Actions run out before the repository is public. Our own estimate is about 1,900 | Medium | Nothing can be merged any more, because CI cannot be green | Older runs are stopped, jobs without work are skipped, tests are not repeated on `main`. The lead reads the number at each gate. At 1,400 minutes it asks Gayashan: a small budget on GitHub (500 minutes cost 3 US dollars), or the repository becomes public sooner | More than 1,400 minutes used at G3 |

## What the project depends on

| Needed | For | If it is missing |
|---|---|---|
| Claude Code and the plan's limits | Everything | Wait for the reset, or work by hand from the same task list |
| GitHub | Pull requests, checks | Work continues on local branches |
| Maven Central, npm, Docker Hub | Building | What is already downloaded still works |
| Azure, Neon | The public address | Run the image on the PC |
| Gayashan | G0, G4, G5, G6, accounts and learning | Agents continue up to the next gate |

## Decisions for Gayashan

The first five are needed before the first merge. The others can wait for their day. The recommendation is what happens if the master prompt is pasted without another answer.

| No. | Question | Recommendation | Why |
|---|---|---|---|
| 1 | Are the changes in [requirements](review.md#what-changed-in-the-requirements-between-the-two-drafts) and [design](review.md#what-changed-in-the-design-between-the-two-drafts) right? | Yes | Each one comes from the brief or from a test |
| 2 | May the lead merge a task alone when checks, review and CI are all green? | Yes | Gayashan keeps the four gates, the money and the release. Any merge can be taken back |
| 3 | Should the agent setup and the plan (`CLAUDE.md`, `.claude/`, `docs/plan/`) be visible in the repository? | Yes | The README says anyway that agents were used, and directing them well is a skill to show. To keep it private, decide **before the first merge**, because history stays |
| 4 | Is it fine that the email address in the commits becomes public with the repository? | Yes, if it is the address for applications | The other way is GitHub's no-reply address, from the first new commit on |
| 5 | Which day is Day 1, and how many hours a day are realistic? | A day without a TrafficTwin-AI deadline, and two and a half hours | The gates need short answers, and learning needs quiet |
| 6 | Pro, Max or credits? | Pro, and decide after Day 1 | Measuring costs nothing |
| 7 | Creating the free Azure and Neon resources, and making the image public (VM-29) | Yes, asked on Day 4 | The biggest unknown should not wait for Day 6. The image holds the compiled application and no secret. An image that was public once cannot be made private again |
| 8 | Repository public at G5? | Yes | Recruiters can read it, checks become free, and GitHub can protect `main` |
| 9 | Naming Claude Code in the README, or only "AI coding agents"? | Gayashan's choice. Both are true | The brief asks for an accurate description, and does not ask for a product name |
| 10 | The simulated tax portal | Not in these seven days | It adds a second service and no new skill that matters more |
