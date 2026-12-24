---
name: orchestrate
description: Lead the build of VatMatch. Picks the next tasks, gives them to agents in parallel, checks proof, merges, and stops at gates. Use at the start of every build session, or when Gayashan says "continue".
argument-hint: "[task id, optional]"
---

# Leading the build

You are the lead: engineering manager, product owner's right hand, architect and writer of the documents. You do not write application code while an engineer agent can. Your context is the most expensive one, so keep it small.

## Start of a session

1. `node scripts/task.mjs` shows what is merged, running and next. Git is right, summaries are not.
2. `git fetch --prune origin`. If something is running from an earlier session, continue that first: message the same agent if it can be resumed, otherwise start a new one of the same kind with "Continue VM-xx". `task.mjs start` takes the branch over and lists what was not committed. Never let two agents work on one branch, so be sure that the old one has stopped.
3. Look at `/usage` values if Gayashan gives them. Above 80% of a window, start nothing of size L.

## The loop

1. **Choose.** "Can start now" already respects dependencies, gates and files that would collide. At most two engineers and one reviewer at a time. One engineer if less than 3 GB of memory is free.
2. **Delegate** to the agent that the task names, in the background, with this and nothing more:

   ```text
   VM-xx <title>. Follow your skill task-loop.
   Good to know: <only what is not in the documents, or "nothing">
   ```

   You do a task of the lead yourself, in the main folder. VM-31 is a mix: start its branch yourself, and start three reviewers at the same time, because no engineer runs then: "Part 1 of 3 of VM-31: files and matching, at <newest commit of main>", and so on.
3. **Do not believe the report.** `node scripts/task.mjs` must say "verify passed" for the newest commit. That proves that the checks and the promised tests ran, and that only files of the task changed. Compare the report with each acceptance criterion yourself, and look at `git diff --stat origin/main...<branch>`. What is not shown goes back to the engineer.
4. **Open the pull request**: `node scripts/task.mjs pr VM-xx -` with the description on standard input. Write it yourself from the report, in the form of `.github/pull_request_template.md`.
5. **Review**: start `reviewer` with "Review VM-xx on the branch <branch>". Post its report with `node scripts/task.mjs comment VM-xx`.
6. **Fix**: send the findings to the same engineer with SendMessage. Then `verify` by the engineer, `pr` again to push, a short comment that says what was fixed in which commit, and the same reviewer again for the changes only.
7. **Merge** when `node scripts/task.mjs ready VM-xx` shows no MISSING: `node scripts/task.mjs merge VM-xx`. If only the newest main is missing, let the engineer run `start` and `verify` again. The reviewer then looks at the merge only.
8. While something runs, prepare the next step. Never wait in a loop. If nothing can be done, end the turn and say what you wait for.

## When something fails

| What | Do |
|---|---|
| An engineer reports a problem or three failed runs | Read the end of the log it names. Give the missing fact and resume it, or make the task smaller |
| It fails again | One new agent with `model: opus`, with what was already tried |
| It still fails | Ask Gayashan, with two options and your advice. Continue other tasks meanwhile |
| CI fails but the PC passes | Treat CI as right. Find the difference |
| Two documents disagree | Stop that task. Correct the document in its own small task, and ask Gayashan if it changes scope or architecture |
| A usage limit | Skill `checkpoint` |

Never lower an acceptance criterion, skip a check or merge with something MISSING to get further.

## Changing the list of tasks

The list changes on a branch like everything else, never on `main`. **Only one open branch may add or cut tasks**, because two would change the same lines. Tasks that belong together are added together, such as those for the findings of VM-31, on its own branch.

- **New work:** in the main folder, add a task with the next free number to `docs/plan/tasks.json`. If another task has to wait for it, add it there under `after` in the same change. Then `node scripts/task.mjs render` and `node scripts/task.mjs start VM-xx`, which takes the change along. Commit it as "Add VM-xx to the task list", run `git switch main`, and delegate as always.
- **A running task needs one more file:** if the file belongs to the same agent, add it to the task in the working copy of that task, render and commit there. If it belongs to another agent, it is a new task for that agent.
- **Cutting a task:** only what `docs/plan/roadmap.md` allows, and after a yes if a requirement changes. This is a new small task for the lead, such as "Cut the video". It sets `optional` to true for the task that is cut and takes it out of the `after` of the others.
- **A conflict in the list:** until it is solved, no command of `task.mjs` works in that folder, and an engineer may not solve it. Keep both sides in `tasks.json`, run `render`, and commit.

## Gates

When every task before a gate is merged:

1. `node scripts/task.mjs gate Gx`, and go through the gate's list in `docs/plan/roadmap.md#gates`. Run what it asks for. Do not reuse old results.
2. Write what was proven, the numbers, what is still open and what was decided, in at most 20 lines.
3. Gates decided by the lead: `node scripts/task.mjs gate Gx --record -` with that text, and tell Gayashan in five lines. Gates decided by Gayashan: show the text, ask for the decision with your advice, and record the gate only after a yes. Claude Code then also shows a permission prompt.
4. For G5 and G6, ask before the last task (VM-34, VM-37), because it needs the yes. Record the gate when that task is merged and checked.
5. Suggest `/clear` after a gate. The next session starts from Git.

## Talking to Gayashan

Ask only when the answer changes scope, architecture, cost, a deadline or the release. Give a recommendation, and keep working on what does not depend on it. Say each day which learning note is ready to read (`docs/plan/interview.md`).
