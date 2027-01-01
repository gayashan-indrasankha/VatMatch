# VatMatch: the agent team

Written on 24 December 2026, before the build started. This says who builds VatMatch, how the work runs in parallel, and how it continues after an interruption. The instructions of each agent are in [.claude/agents](../../.claude/agents), and the way the lead works is in the skill [orchestrate](../../.claude/skills/orchestrate/SKILL.md). This document explains them and does not repeat them.

```mermaid
flowchart TB
    G([Gayashan<br/>scope, architecture, money, release]) <-->|questions, gates| L
    L[Lead<br/>the main Claude Code session]
    L -->|one task each| E1[Engineer A<br/>own worktree]
    L -->|one task each| E2[Engineer B<br/>own worktree]
    E1 & E2 -->|commits and a short report| L
    L -->|commit to check| R[Reviewer<br/>own worktree, changes nothing]
    R -->|findings| L
    L -->|pull request, merge| H[(GitHub<br/>as Gayashan)]
    H -->|checks| L
```

## What Claude Code can do here

Checked on 24 December 2026 in the official documentation, on Gayashan's PC (Claude Code 2.1.346, Pro plan) and with test runs of version 2.1.357.

| Feature | State | Used for | Without it |
|---|---|---|---|
| Subagents, each with its own worktree | Stable. Tested with these agents | The engineers and the reviewer | The lead does the tasks one after another, with the same commands |
| Resuming a finished subagent | Stable | Fixes after a review, without explaining everything again | A new agent with "Continue VM-xx" |
| Skills, also preloaded into agents | Stable. Tested | Conventions and procedures | The files are plain Markdown and can be read |
| Hooks | Stable. Tested: a refused command and a refused file really stop | Rules that must not depend on memory | The Git hooks and CI check the same rules for commits |
| Attribution settings | Stable | No signature in commits and pull requests | The Git hook refuses the signature |
| Auto mode | The normal starting mode | Fewer questions. The hooks still ask before commands that cost money or publish something | Manual mode, with more questions |
| Agent teams | Experimental, off | Not used. They need far more tokens, and cannot give each member a worktree | |
| Dynamic workflows | Must be switched on in `/config` on Pro | Not used. Seven days of dependent work suit a task list better | |

If something changes in a newer version, run `claude update` on Day 0 and then never during the build.

## The team

Thirteen roles are covered by the lead and six agents. A seventh, the auditor, was added for version 1.1. More agents would mean more handovers and the same documents read more often.

| Agent | Covers these roles | Model | May change |
|---|---|---|---|
| Lead | Orchestrator, engineering manager, product and business analyst, architect, documentation | The session's own | `docs/`, `scripts/`, `.claude/`, `README.md` |
| `backend-engineer` | Backend, database, XML and data integration | Sonnet | `backend/` except the two below |
| `matching-engineer` | The matching rules only | Sonnet | `matching` and its tests |
| `frontend-engineer` | Frontend, UI and UX design | Sonnet | `frontend/` except the browser tests |
| `qa-engineer` | QA and test automation, benchmarks, security tests | Sonnet | Tests, the test-data generator, benchmarks |
| `platform-engineer` | DevOps and cloud | Sonnet | CI, image, deployment, runbook |
| `reviewer` | Independent code and security review | Opus | Nothing |
| `auditor` | Looks for what is missing in the whole product before a new version | Opus | Nothing |

- **Tools.** Engineers may read, search, change files, run commands and look things up. The reviewer has no tools for changing files. No agent can start other agents.
- **Files.** [ownership.json](../../.claude/ownership.json) lists the paths of each agent, and a hook refuses the rest when an agent edits a file. A shell command can still change any file, so `task.mjs verify` looks at the commits and refuses every file that the task does not name. An agent that needs a change elsewhere says so in its report.
- **Input.** `node scripts/task.mjs show VM-12` prints the whole assignment: result, branch, files, what to read, acceptance criteria, tests and checks.
- **Output.** Commits on the task's branch, a passed check, and a report of at most 25 lines. The form is in the skill [task-loop](../../.claude/skills/task-loop/SKILL.md).
- **Escalation.** To the lead when a criterion cannot be met, documents disagree, a file belongs to somebody else, or three checks in a row failed. From the lead to Gayashan when scope, architecture, cost, a deadline or the release is touched.
- **Two authors on purpose.** The matching rules and the data that grades them come from different agents, and so do the approval code and the tests that attack it.

## How one task runs

```mermaid
stateDiagram-v2
    [*] --> Ready: the tasks before it are merged
    Ready --> Running: engineer starts the branch
    Running --> Checked: verify passed on a commit
    Checked --> InReview: pull request opened
    InReview --> Running: findings, new commit
    InReview --> Mergeable: review passed and CI green, same commit
    Mergeable --> Done: lead merges
    Done --> [*]
```

| Step | Who | Command | What it proves |
|---|---|---|---|
| Start | Engineer | `task.mjs start` | The tasks before it are merged, and the branch comes from the newest `main`. A branch that a stopped agent left behind is taken over |
| Check | Engineer | `task.mjs verify` | On a clean commit, every check passed, each promised test **really ran**, and only files of the task changed |
| Pull request | Lead | `task.mjs pr` | Name, account and text are right, before and after |
| Review | Reviewer | `task.mjs review` | Somebody else compared the commit with the criteria |
| Ready? | Lead | `task.mjs ready` | All of it belongs to the newest commit, CI is green, and no expected job is missing |
| Merge | Lead | `task.mjs merge` | Nothing was missing, and GitHub shows only Gayashan. The working copies that nobody needs any more are removed |

All commands start with `node scripts/`. Their results are saved next to `.git`, together with the commit they belong to. A new commit makes them worthless, so an agent's word is never needed. The whole path, with the shortcuts refused, is played in a test (`scripts/test/task.test.mjs`).

**The list of tasks changes the same way.** New work, a file that a task did not name, and a task that is cut are changes of [tasks.json](tasks.json) on a branch. How is written in the skill [orchestrate](../../.claude/skills/orchestrate/SKILL.md#changing-the-list-of-tasks).

## What runs at the same time

At most two engineers and one reviewer. In VM-31 it is three reviewers and no engineer. The limit is the PC (2.5 GB of memory was free) and the Pro plan, not Claude Code.

| Rule | Why |
|---|---|
| A task starts when everything it depends on is merged | An unmerged promise can change |
| Two tasks run together only if their files do not overlap | No merge conflicts. `task.mjs` compares the paths |
| Screens start before the server | [api.yaml](../api.yaml) is fixed first, and the screens use made-up answers that follow it |
| The matching rules need no database, sign-in or files | They wait only for the skeleton |
| Tests for approvals start after approvals | They need the real transaction |
| One merge at a time | Each branch must contain the newest `main` |
| Speed is measured alone | Other work would change the numbers |

These wait for a person: the plan (G0), the Azure resources and the published image (VM-29), the frozen features (G4), the public address and repository (G5), and the release (G6). Everything else continues without waiting.

## What everybody knows, and where it is kept

| Kind of knowledge | Where | Survives |
|---|---|---|
| Rules for every session | [CLAUDE.md](../../CLAUDE.md), loaded by itself, also for agents | Everything |
| What and how | `docs/` | Everything |
| Tasks and dependencies | [tasks.json](tasks.json) | Everything |
| Which tasks are done | Merge commits on `main` | Everything |
| Which gates are passed, and the proof | Git tags such as `gate/G1` with a message | Everything |
| Decisions | [decisions.md](../decisions.md) | Everything |
| Check and review results, notes for the next session | Next to `.git` on the PC | Restarts, but not a new PC. They can be made again |
| What an agent was thinking | Its transcript, for 30 days | Can be resumed on the same PC |

Claude Code's own automatic memory may help, but nothing important is only there.

## Continuing after an interruption

Nothing depends on a conversation. The state is computed from Git, so it cannot be out of date or too optimistic.

| What happened | What to do |
|---|---|
| The conversation was summarized | Nothing. The start hook shows the state again, and `CLAUDE.md` says what a summary must keep |
| The session ended, or `/clear` | Start `claude` in the repository and type `/orchestrate` |
| A usage limit is close | The skill `checkpoint` commits or stashes, pushes and leaves notes. Continue after the reset |
| A usage limit came by surprise | Commits are still there. Uncommitted work is still in the agent's worktree. `/orchestrate` finds the branch, a new agent takes it over, and `task.mjs start` names the files that were not committed |
| The PC restarted | The same |
| The PC is lost | Clone the repository. Merged and pushed work is there. Checks and reviews of open tasks are run again |
| A task went wrong | Delete its branch and start it again. `main` was never touched |
| A merged task was wrong | `git revert -m 1 <merge>` as a new task. The last passed gate is a safe place to compare with: `git diff gate/G2` |

## When something fails

An agent gets three failed checks in a row, then it has to stop and report. The lead gives it the missing fact or makes the task smaller. If that fails too, one new agent tries with Opus. Then Gayashan gets two options and a recommendation, and other tasks continue. Acceptance criteria are never lowered to get past a problem.

## Spending tokens and time well

- An assignment is one line, because the agent reads the task itself. It reads the named sections and not whole documents.
- Checks print only what failed. The full output goes to a file.
- The lead reads reports and file lists. Reading the code is the reviewer's work.
- The same reviewer and engineer are resumed for fixes.
- Sonnet writes, Opus reviews. A stronger model is a second attempt and not a habit.
- `/clear` after each gate. The next session starts small.
- `/usage` is read on Day 1 before and after the first tasks. What follows from it is in [risks.md](risks.md#does-it-fit-into-seven-days).

## Limits of these safeguards

The hooks and rules catch mistakes. They do not stop somebody who tries to get around them, and a wrong setting can switch them off. The file hook, for example, does not see a file that a shell command changes, and the command hook cannot know what a script with a harmless name does. That is why the important rules are checked in more than one place: by the hook, by Git, by `verify`, by CI, and by a person at the gates. On Windows they have not run yet. The preflight on Day 0 does that first.
