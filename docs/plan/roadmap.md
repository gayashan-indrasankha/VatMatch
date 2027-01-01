# VatMatch: seven days

Written on 24 December 2026, before the build started. Day 1 is the day Gayashan chooses. Every task with its files, criteria, tests and checks is in [tasks.md](tasks.md). This page has the order, the gates, and what to do when it takes longer.

**In short:** 37 tasks, about 26 hours of agent work, and about 15 hours from first to last if two engineers work side by side. That is 1 to 3 hours of running agents on most days. The time between is needed for Gayashan's gates and learning, and for usage limits. All times are estimates until Day 1 has measured them.

## Milestones and epics

| Gate | After this | Epics that finish here | User stories |
|---|---|---|---|
| G1 | Both halves build, and every pull request is checked | Foundation | |
| G2 | Files become results that can be read on a screen | Matching, Imports, Access | U1, U2, U3 |
| G3 | Records can be approved, nobody can break it, and every screen is there | Approvals, Review | U4 to U9 |
| G4 | Everything is built and proven, features are frozen | Proof, Demo, Delivery | U10 |
| G5 | It is safe and ready to be shown | | |
| G6 | Version 1.0.0 | Release | |
| G7 | Version 1.1.0: real accounts, and the gaps found after the first release are closed | Accounts, Gaps | |

## The order

Each line shows what runs side by side. `A` and `B` are the two engineers. The reviewer works on whatever was finished last. The script `task.mjs` picks the next task by itself. This table is what it picked in a simulation with the estimated sizes, so the real order can differ.

| Day | Lane A | Lane B | Agents running |
|---|---|---|---|
| 0 | VM-01 add the plan, check the PC | | 15 min |
| 1 | VM-02 backend skeleton, then VM-04 checks on each push | VM-03 frontend skeleton, then VM-05 compare numbers | 1 h 10 |
| 2 | VM-06 sign-in, then VM-08 history, then VM-10 supplier files | VM-07 matching, then VM-09 purchase files, then VM-11 month and records | 2 h 55 |
| 3 | VM-12 save and match, then VM-13 supplier documents, then VM-17 one record, then VM-19 image | VM-14 and VM-15 answers for the screens, then VM-16 uploads, then VM-18 test months | 2 h 55 |
| 4 | VM-20 approve, then VM-21 notes and supplier list, then VM-22 break approvals | VM-23 approve in the browser, then VM-24 suppliers and notes, then VM-25 four methods | 2 h 55 |
| 5 | VM-26 demo, then VM-27 attacks. VM-30 speed, alone at the end | VM-29 staging, then VM-28 browser tests | 2 h |
| 6 | VM-31 whole review, then VM-32 fixes, then VM-34 go live | VM-33 README and runbook, once VM-31 is merged | 2 h 20 |
| 7 | VM-35 documents against code, VM-36 video script, VM-37 release | | 45 min, and the rest of the day is spare |

**The longest chain** decides the end date. A delay here delays everything:

VM-01, VM-02, VM-05, VM-07, VM-12, VM-13, VM-20, VM-21, then VM-22, VM-27 or VM-28, then VM-31, VM-32, VM-34, VM-35, VM-37. Together about 10 hours.

If a lane is free early, the lead may start a task of the same gate that does not collide. A task of the next gate waits until the gate is recorded.

What each day leaves room for:

- **Integration** is on Day 3, when saving, matching and the screens meet, and again at G2, when the lead uploads the sample files in the browser.
- **Debugging** is one round of fixes in every size.
- **Security tests** are in VM-10, VM-22, VM-27 and VM-28, and in the review of the whole code base.
- **Speed and evaluation** are in VM-25 and VM-30, one day before the features are frozen.
- **Documents** are part of every task, and of VM-33 and VM-35.
- **Cloud work** starts on Day 5 and not on Day 6. The question about it is asked on Day 4.

## Gayashan's part

About two and a half hours a day. This assumes that TrafficTwin-AI leaves that much. Its deadlines were not known when this was written.

| Day | Decide or do | Learn ([notes](../learn)) |
|---|---|---|
| 0 | The list below, about an hour | Read requirements and design once |
| 1 | Read the numbers from `/usage` and choose how to continue | How an invoice number is tidied and compared |
| 2 | Look at the first screens | The three rounds. Work through three examples by hand |
| 3 | Import the sample files yourself | Reading XML safely |
| 4 | Try to approve something you should not. Yes or no to the Azure resources and to a public image. After a yes, the lead stores the image on GitHub, and you make it public in its settings there. That cannot be undone | The lock, the run number, the key |
| 5 | Type the database password into Azure when the lead asks. **G4:** what stays, what is cut | Results of the evaluation, and what they do not show |
| 6 | **G5:** public repository, public address | Trace one request from the browser to the database |
| 7 | **G6:** the release. Record the video | The first practice interview |

## Day 0, before the seven days

These need Gayashan, because they need an account, a password or a decision.

1. **Get the plan.** In PowerShell, in `D:\VatMatch`:

   ```powershell
   git fetch --prune origin
   git switch main
   git reset --keep origin/main
   git switch docs/VM-01-add-the-development-plan
   node scripts/preflight.mjs --setup
   ```

   The reset is needed once, because the first commit on GitHub was replaced on 24 December. It stops by itself if a file with unsaved work would be lost.
2. **Fix what the preflight reports.** Then run `claude update`.
3. **Give Docker room.** Move its data to `D:` (Docker Desktop, Settings, Resources, Advanced). Create `C:\Users\<you>\.wslconfig` with these lines, then run `wsl --shutdown`:

   ```ini
   [wsl2]
   memory=4GB
   processors=4
   ```

4. **Azure.** Sign in to the portal. Write down the kind of subscription and the allowed regions (Policy, Assignments, "Allowed resource deployment regions"). Create nothing.
5. **Neon.** Create a free account, but no project yet. Its region has to match Azure's.
6. **Write down `/usage`** in Claude Code.
7. **Start.** Run `claude` in `D:\VatMatch`, say yes to trusting the folder, and paste the first prompt. Pasting it means that the plan is approved.

VM-01 then opens the first pull request from the PC and checks who GitHub shows. If anything other than Gayashan appears, everything stops there.

## Gates

`node scripts/task.mjs gate G1` lists the tasks. The rest is checked fresh at the gate and not copied from earlier results.

| Gate | Who decides | What has to be true, besides merged tasks |
|---|---|---|
| **G0** The plan is approved | Gayashan | The preflight passes. The first pull request shows only Gayashan. The questions in [risks.md](risks.md#decisions-for-gayashan) are answered |
| **G1** The foundation holds | Lead | CI was green on the last merged branch, `main` has exactly its files, and each check has failed once. The share of the weekly limit that Day 1 used is written down, with what follows from it |
| **G2** Files become results | Lead | `purchases.csv` and `supplier-documents.zip`, uploaded in the browser, give the twelve results in the design, and 26OCT_COL_00190 is listed under Not in your records. PIT is above 85%. Every attack file is refused |
| **G3** Approvals are safe | Lead | C1 to C12 and C14 pass 20 times in a row. Without the lock, C3 and C7 fail. 5,000 records are approved in one request. The evaluation ran once on the held-out seeds, and Gayashan knows the numbers |
| **G4** Features are frozen | **Gayashan** | R1 to R22 have passing tests, and so has C13. The speed was measured alone. A later merge reached staging within 15 minutes without a stored password, and `/api/info` shows it. Gayashan has used the application for 20 minutes, and decided what is cut |
| **G5** Ready for the public | **Gayashan** | No High finding is open. The whole history has no secret. Pull request 44 still shows a path of a PC in its first commit, and Gayashan has decided what to do about it. README and screens promise nothing that is not there. Costs are known. After the yes, VM-34 makes the repository public, protects `main` and puts the address online |
| **G6** Version 1.0.0 | **Gayashan** | The full list in [quality.md](../quality.md#gates). After the last merge, the tag, the image and the running application are the same commit |
| **G7** Version 1.1.0 | **Gayashan** | No High or Medium gap in [the gap list](../status/gaps.md) is open without a written reason. Sign-in with a real mailbox was tried on staging. After the last merge, the tag, the image and the running application are the same commit |

The lead may pass G1 to G3 alone, because they can be undone. It tells Gayashan in a few lines.

For G0, G5 and G6, the yes comes before the last task (VM-01, VM-34, VM-37), because that task needs it. The gate is recorded when the task is merged and what it promised has been checked.

## If it takes longer

First the calendar gives way, then optional things, then small features. Never the proof.

1. **More days.** Gates are good places to stop. Two weeks with everything proven are better than seven days with excuses.
2. Cut in this order, each with a yes from Gayashan and a line in the README:
   1. The tax portal (VM-38). It is not in the seven days anyway
   2. The recorded video. The script stays
   3. Staging as a separate copy. The first production release is then tested before its address is shared
   4. Notes on mismatches (R21) and earlier versions on the screen (R22). The database keeps the history anyway
   5. Search and sorting beyond the filter by result (part of R11)
3. A cut is a small task of its own for the lead: the task that is cut becomes optional in `tasks.json`, and no other task waits for it any more. If only a part is cut, the criteria change there.
4. **Never cut:** the matching rules and their tests, all-or-nothing approval, the lock and its tests, roles, XML and zip protection, the history, the evaluation, the review, honest documents, and going back after a bad release.

A task that takes more than twice its estimate is stopped and discussed, not pushed through.
