# VatMatch: all documents

Draft 2, 24 December 2026. **Approved by Gayashan on 24 December 2026.** The features of version 1 are built, and the demo is public. What works today is in the [README](../README.md), and what is done, running and next is shown by `node scripts/task.mjs`.

If you have half an hour, read in this order: this page, [the requirements](requirements.md), [risks and decisions](plan/risks.md), [the seven days](plan/roadmap.md).

## The project on one page

| | |
|---|---|
| **What** | A web app that checks a company's purchase records against the VAT invoices its suppliers reported, explains every mismatch, and approves the safe records in bulk |
| **Why** | To show Java, SQL, XML, careful concurrency, testing and delivery in one project that can be explained in an interview. |
| **Who decides** | Gayashan: scope, architecture, cost, public release. The lead agent decides the rest, with proof |
| **Who builds** | A lead and six specialized agents in Claude Code, two engineers at a time |
| **Two hard parts** | Matching without wrong matches, and never approving something based on old information |
| **Finished when** | R1 to R22 and Q1 to Q7 are shown by tests or measurements, version 1.0.0 runs on a public address, and Gayashan can explain the five core parts |
| **Limits** | Seven days as the goal, made-up data only, expected running cost of zero, one PC with 16 GB, and the usage limits of a Pro plan |
| **Not included** | A real tax system, AI in the matching, microservices, and [more](requirements.md#what-it-leaves-out) |

| Stage | What exists afterwards | Day | Gate |
|---|---|---|---|
| Plan | Documents, contract and agent setup | 0 | G0, Gayashan |
| Foundation | Both skeletons, and checks on every pull request | 1 | G1 |
| Files to results | Imports, matching, and screens that show the results | 2 to 3 | G2 |
| Safe approval | Bulk approval that survived every attempt to break it, all screens, and the evaluation | 4 | G3 |
| Demo and proof | Demo, staging, attacks, browser tests, speed | 5 | G4, Gayashan |
| Review | Findings fixed, README and runbook, public address | 6 | G5, Gayashan |
| Release | Version 1.0.0, a video, and documents compared with the code | 7 | G6, Gayashan |

Each stage is made of [tasks](plan/tasks.md). Each task goes through the same loop: an engineer builds it on its own branch, a script proves the checks on one commit, another agent reviews that commit, CI repeats everything, and the lead merges it. [How this works](plan/team.md#how-one-task-runs).

## The documents

Every planning document from the brief has a place. Many share a file, because separate files would repeat each other and drift apart.

| Document | Where |
|---|---|
| Project Charter | [The project on one page](#the-project-on-one-page) |
| Product Requirements Document (PRD) | [requirements.md](requirements.md) |
| Software Requirements Specification (SRS) | [requirements.md](requirements.md) for what, [design.md](design.md) for the exact behaviour |
| Functional and Non-Functional Requirements | [What it must do](requirements.md#what-it-must-do), [How good it must be](requirements.md#how-good-it-must-be) |
| User Stories and Acceptance Criteria | [User stories](requirements.md#user-stories), the "done when" columns, and the criteria of each [task](plan/tasks.md) |
| MVP Scope and Explicit Exclusions | [What it leaves out](requirements.md#what-it-leaves-out), and [what is cut first and what never](plan/roadmap.md#if-it-takes-longer) |
| Software Architecture Document | [design.md](design.md) |
| Architecture Decision Records | [decisions.md](decisions.md) |
| System Context and Component Diagrams | [In short](design.md#in-short), [Parts of the application](design.md#parts-of-the-application) |
| Database Design and ERD | [Database](design.md#database), [schema.sql](schema.sql) |
| REST API Specifications | [api.yaml](api.yaml), [API](design.md#api) |
| XML Import and Validation Specifications | [Supplier documents](design.md#supplier-documents-r3-r4-r5), [Reading XML safely](security.md#reading-xml-safely) |
| Invoice Matching Algorithm Specification | [Matching rules](design.md#matching-rules-r6-to-r9) |
| Approval and Concurrency Requirements | [Approving, step by step](design.md#approving-step-by-step-r13-to-r16), [Approving at the same time](quality.md#approving-at-the-same-time) |
| UI/UX Specifications | [Screens](design.md#screens) |
| Security Architecture and Threat Model | [security.md](security.md) |
| Testing and QA Strategy | [quality.md](quality.md) |
| Benchmark and Evaluation Plan | [Matching evaluation](quality.md#matching-evaluation-q1-q2-q6), [Speed](quality.md#speed-q3) |
| Git and Branching Strategy | [delivery.md](delivery.md#branches-and-commits) |
| DevOps and Azure Deployment Plan | [Checks](delivery.md#checks-on-every-pull-request), [Azure and Neon](delivery.md#azure-and-neon), [Releasing](delivery.md#releasing) |
| Monitoring and Maintenance Plan | [Watching it run](delivery.md#watching-it-run), [After the release](delivery.md#after-the-release) |
| Dependency and Risk Register | [risks.md](plan/risks.md), and the versions in [Technology](design.md#technology) |
| Seven-Day Implementation Roadmap | [roadmap.md](plan/roadmap.md), [tasks.md](plan/tasks.md) |
| Script of the demo video | [demo-script.md](demo-script.md) |
| Agent Architecture and Orchestration Guide | [team.md](plan/team.md) |
| Definition of Ready and Definition of Done | [Ready and done](quality.md#ready-and-done) |
| Gaps found after version 1.0.0, and what closes them | [status/gaps.md](status/gaps.md) |
| Project Progress and Decision Log | `node scripts/task.mjs`, [status/log.md](status/log.md), [decisions.md](decisions.md) |

## What the brief asked for

| No. | Result | Where |
|---|---|---|
| 1 | End-to-end blueprint | [The project on one page](#the-project-on-one-page) |
| 2 | Agentic Development Lifecycle | [lifecycle.md](plan/lifecycle.md) |
| 3 | Multi-agent architecture | [team.md](plan/team.md) |
| 4 | Responsibilities, instructions and permissions of each agent | [The team](plan/team.md#the-team), [.claude/agents](../.claude/agents), [ownership.json](../.claude/ownership.json) |
| 5 | Orchestration and parallel work | [What runs at the same time](plan/team.md#what-runs-at-the-same-time), the skill [orchestrate](../.claude/skills/orchestrate/SKILL.md) |
| 6 | Documents before development | The table above |
| 7 | Repository and Claude Code setup | [Below](#the-repository) |
| 8 | Seven-day roadmap | [roadmap.md](plan/roadmap.md), [tasks.md](plan/tasks.md) |
| 9 | Testing, security and evaluation | [quality.md](quality.md), [security.md](security.md) |
| 10 | GitHub automation and whose name appears | [delivery.md](delivery.md#who-appears-on-github) |
| 11 | CI/CD and production on Azure | [delivery.md](delivery.md#azure-and-neon) |
| 12 | Continuing after an interruption | [team.md](plan/team.md#continuing-after-an-interruption) |
| 13 | Learning and interviews | [interview.md](plan/interview.md) |
| 14 | Risks and feasibility | [risks.md](plan/risks.md) |
| 15 | Master Execution Prompt | [master-prompt.md](plan/master-prompt.md) |

What draft 1 said, what was tested, and what could not be checked is in [review.md](plan/review.md).

## The repository

```text
  CLAUDE.md                 rules that every session and agent loads
  .claude/
    settings.json           no signatures, permissions, hooks, limits
    ownership.json          which agent may change which files
    agents/                 six agents
    skills/                 orchestrate, task-loop, checkpoint, explain, two sets of conventions
    hooks/                  refuse forbidden commands and foreign files, show the state at the start
  .githooks/                check every commit and push on the PC
  .github/                  pull request template
    workflows/              checks, the image and staging after a merge, release to production, the daily check
  scripts/                  task status and proof, checks for Git and documents, preflight, their tests
  docs/                     this folder
    learn/                  notes for the five core parts
    benchmarks/             measured results
    runbook.md              running, releasing, going back and restoring
  backend/                  Java
  frontend/                 React
  deploy/                   image check, smoke test, release and Azure scripts, and their tests
  compose.yaml              PostgreSQL for the PC
  Dockerfile                the image that is tested and released
```
