---
name: checkpoint
description: Stop safely so that another session can continue. Use before a usage limit, at the end of the day, before /clear, or when Gayashan says "stop here".
---

# Stopping safely

1. Start nothing new. Ask each running engineer to commit what builds and passes, and to report in five lines.
2. What does not build is not committed. Save it in its worktree with `git stash push -u -m "VM-xx: what is half done"`.
3. Push the branches that have commits: `git push -u origin <branch>`. The Git checks run as always.
4. Write one note for each thing Git does not know: `node scripts/task.mjs note "VM-12: the lock test hangs when Docker is slow. Next: raise the timeout of the container"`.
5. Run `node scripts/task.mjs` and tell Gayashan in five lines what is merged, what is half done, and what comes next.

# Continuing

A new session needs no story. The start hook shows the state, and `/orchestrate` continues from it. For a half-done task: `git worktree list`, `git stash list`, then a new engineer with "Continue VM-xx" and the note.
