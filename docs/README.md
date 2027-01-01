# VatMatch: the documents

What works today is in the [README](../README.md). These pages say how it works and why. They already describe version 1.1, which is being built now: accounts with a code by email (R23 to R27, T23 to T27) are not in the application yet. [The gaps after version 1.0.0](status/gaps.md) says what is planned, and [the progress page](status/log.md) what is merged.

## Start here

| Read | For | Minutes |
|---|---|---|
| [Requirements](requirements.md) | What it must do, when each part counts as done, and what it leaves out | 12 |
| [Design](design.md) | [How matching works](design.md#matching-rules-r6-to-r9), [how approving stays safe](design.md#approving-step-by-step-r13-to-r16), [how sign-in works](design.md#accounts-and-sign-in-step-by-step-r23-to-r27), and the database | 20 for these parts, 45 for all |
| [Decisions](decisions.md) | What was chosen, what else was possible, and what each choice costs | 10 |
| [Security](security.md) | The threats, what stops each one, and the test that proves it | 12 |
| [Quality](quality.md) | How it is tested, and how the matching was measured | 14 |

## For one question

| Question | Where |
|---|---|
| Which requests does the server answer? | [api.yaml](api.yaml) |
| Which rules does the database enforce by itself? | [schema.sql](schema.sql) |
| How good and how fast is it? | [Matching](benchmarks/matching.md), [speed](benchmarks/speed.md) |
| How does one part work, explained from the start? | [Matching](learn/matching.md), [approving](learn/approvals.md), [importing](learn/imports.md), [reading XML safely](learn/xml.md), [the evaluation](learn/evaluation.md) |
| How does a change reach the internet? | [delivery.md](delivery.md) |
| How is it run, released and restored? | [runbook.md](runbook.md) |
| What was found wrong, and what happened to it? | [The review of version 1](status/findings.md), [the gaps after version 1.0.0](status/gaps.md) |
| What does the demo video show? | [demo-script.md](demo-script.md) |

## How it was planned and built

VatMatch was built by AI coding agents under Gayashan's direction. These pages were written for that work. They are long, and you do not need them to understand the product.

| Page | What it has |
|---|---|
| [The team](plan/team.md) | The agents, what each one may change, and how a task goes from a branch to `main` |
| [The phases](plan/lifecycle.md) | What had to be true before the next phase could start |
| [Roadmap](plan/roadmap.md) and [tasks](plan/tasks.md) | The order of the work, the gates, and every task with its criteria |
| [Risks](plan/risks.md) | What could have gone wrong, and the decisions that were open at the start |
| [The evidence for the plan](plan/review.md) | What was tried before the build, and what changed because of it |
| [Progress](status/log.md) | The merged tasks and passed gates, written from Git before each release. `node scripts/task.mjs` shows the newest state |

## The repository

```text
backend/      Java: the server
frontend/     React: the screens, and the browser tests
deploy/       Scripts for the image, the release and Azure, with their tests
scripts/      The state of the tasks, and checks for Git, documents and tests
docs/         This folder
.github/      The checks on every pull request, the release and the daily check
.claude/      The agents, their rules and their skills
```
