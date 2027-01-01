# VatMatch: the development lifecycle

Written on 24 December 2026, before the build started. An Agentic Development Lifecycle (ADLC) has the same phases as any software project. Three things are different here:

- **Agents do most of the work, so every phase ends with something a command or a person can check.** "The agent says it is finished" is never an exit.
- **Phases overlap.** Design is fixed before code, but each task goes through building, testing, review and security by itself. Nothing waits for a big test phase at the end.
- **People decide at a few points**, listed as gates in [the roadmap](roadmap.md#gates). Between them, agents continue alone.

There are no sign-off forms, status meetings or separate documents for each phase. The file named under "Result" is the document.

## Before the seven days

| Phase | Goal | Needs | Who | Result |
|---|---|---|---|---|
| 1. Discovery and feasibility | Know that the problem is real, the tools fit together, and seven days are possible | The approved idea, draft 1, the PC | Lead | [review.md](review.md), [risks.md](risks.md) |
| 2. Requirements | Say what VatMatch must do, so that each point can be tested | Phase 1 | Lead | [requirements.md](../requirements.md) |
| 3. Product planning | Decide what comes first, what can be cut, and who does what | Phase 2 | Lead | [roadmap.md](roadmap.md), [tasks.md](tasks.md) |
| 4. Architecture | Choose the simplest structure that keeps matches and approvals right | Phase 2 | Lead | [design.md](../design.md), [decisions.md](../decisions.md) |
| 5. Database and API | Fix the promises that let agents work at the same time | Phase 4 | Lead | [schema.sql](../schema.sql), [api.yaml](../api.yaml) |
| 6. Screens | Say what each screen shows and how it behaves | Phases 2 and 5 | Lead | [Screens in design.md](../design.md#screens) |
| 7. Agent setup | Make the rules work without anybody remembering them | Phases 1 to 6 | Lead | [CLAUDE.md](../../CLAUDE.md), [team.md](team.md), `.claude/`, `scripts/` |

| Phase | Good enough when | How it is checked | Gate | Finished when |
|---|---|---|---|---|
| 1 | Every claim is checked, or marked as open | Dependencies resolved together, SQL and XML tried, documentation read | G0 | Open points have an owner and a day |
| 2 | Every requirement says when it is done, and nothing that Gayashan asked for is missing | `check-docs.mjs`: each one has a task and a test | G0 | Gayashan approves |
| 3 | No task depends on a later one, and the first things to cut are named | `check-docs.mjs`, and a simulated schedule | G0 | Gayashan approves |
| 4 | Each hard decision has an alternative and a price | The lock was tried with two sessions, the rules with 543,327 random cases | G0 | Gayashan approves |
| 5 | The database refuses what must never happen, and the contract is valid | 21 attempts to break it on PostgreSQL 18, a contract linter, generated types that compile | G0 | Changed only by the lead from now on |
| 6 | Each requirement for a screen has a place, and colours have enough contrast | Read against R5, R7 and R10 to R22, contrast measured | G0 | The frontend agent can start without questions |
| 7 | A wrong name, a foreign file and an unproven merge are refused | Tests that play a whole task, and test runs in Claude Code | G0 | The preflight passes on the PC (VM-01) |

## During the seven days

| Phase | Goal | Needs | Who | Result |
|---|---|---|---|---|
| 8. Building | Turn one task into small commits that work | Its earlier tasks, merged | Engineers | A branch with a passed check |
| 9. Automatic tests | Show each requirement and each protection, again and again | The criteria of the task | The engineer, and `qa-engineer` for the hard parts | Tests with their requirement's number |
| 10. Independent review | Find what the author cannot see | A passed check | `reviewer` | A report on the pull request |
| 11. Security | Show that each High threat is stopped | [security.md](../security.md) | `qa-engineer` attacks, `reviewer` reads | VM-10, VM-22, VM-27 and VM-28 |
| 12. CI and delivery | Repeat everything on a clean computer, and build one image | VM-02 and VM-03 | `platform-engineer`, `qa-engineer` for the browser tests | VM-04, VM-19, VM-28 and VM-29 |
| 13. Going live | Put the tested image on a public address, and be able to go back | G4, a yes from Gayashan | `platform-engineer` | VM-34, the runbook |
| 14. After the release | Keep it running, honest and understandable | G6 | Lead, Gayashan | [Watching](../delivery.md#watching-it-run), [maintenance](../delivery.md#after-the-release) |

| Phase | Good enough when | How it is checked | Gate | Finished when |
|---|---|---|---|---|
| 8 | The acceptance criteria are met inside the task's own files | `task.mjs verify` on a clean commit | Each task | The pull request is merged |
| 9 | Each promised test ran, and was seen failing without its protection | The test reports, PIT for `matching` | Each task, G4 | Every requirement has a passing test |
| 10 | Nothing under "Must fix" is open on the newest commit | `task.mjs ready` | Each task, G5 | VM-31 and VM-32 are merged |
| 11 | No High threat is without a passing test | The test check in CI, the review of the whole code base | G4, G5 | No High finding is open |
| 12 | Each check has failed once on a bad example, and staging shows the newest commit | `/api/info` | G1, G4 | Every merge reaches staging by itself |
| 13 | The main story works in public, and going back was tried | `smoke.mjs`, the drill in VM-34 | G5, G6 | `/api/info` shows the released commit |
| 14 | A stranger can run, restore and explain it | A clean copy started from the README, a restored backup | G6 | It never is. Once a month is enough |

What "ready" and "done" mean for a single task is in [quality.md](../quality.md#ready-and-done).

## When an earlier phase was wrong

It will happen, and it is cheap if it is said early:

1. The agent stops that task and describes the contradiction with an example.
2. The lead corrects the document in its own small task. If scope, architecture, cost or release changes, Gayashan decides first, and [decisions.md](../decisions.md) gets an entry.
3. Tasks that depend on it start again from the corrected document.

Code never quietly becomes the new specification.
