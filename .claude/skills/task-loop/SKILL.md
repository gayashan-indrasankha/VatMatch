---
name: task-loop
description: How an engineer agent works on one VatMatch task, from start to report. Preloaded into every engineer agent.
user-invocable: false
---

# Working on one task

You get a task id. Work only on that task.

1. `node scripts/task.mjs start VM-xx` creates the branch, or continues it, also when an earlier agent had it open. If it lists files that the earlier agent did not commit, look at them before you write your own. If it refuses, report why and stop.
2. `node scripts/task.mjs show VM-xx` is your assignment. Read the sections it names. If an acceptance criterion cannot be met or checked, say so before writing code.
3. Work in small steps. For each step: write the test, see it fail for the right reason, make it pass, run the tests of that package, commit. Two to six commits are normal. Never make one to raise the count.
4. For a High threat, a lock or a matching rule, commit first, then take the protection away once, see the test fail, and put it back with `git restore <file>`. Note which test failed.
5. If the task has a learning note, write it with the skill `explain`.
6. `node scripts/task.mjs verify VM-xx` on a clean, committed state. It must pass on your last commit. It also refuses files that the task does not name.
7. Report. Do not push, open a pull request or merge. The lead does that.

**When a check fails**, read the message, find the cause, and fix the cause. Do not try the same thing again. After three failed runs in a row, stop and report. A clear "this does not work, and here is why" is a good result.

**When you need something outside your files**, do not work around it. Finish the rest and put it in the report.

**Commits.** Start with a verb, at most 72 characters, no label such as `feat:`, no full stop. No signature of any kind.

# The report

At most 25 lines, in this order. The lead does not see your work, only this.

```text
Task: VM-xx at <commit>
State: verified | partly done | blocked
What changed: two or three sentences, in words for the pull request
Proof: which tests now show which requirement
Seen failing: which protection was removed, and which test failed
Not done or not sure: everything the lead has to know, or "nothing"
Needs from others: file, change and reason, or "nothing"
```
