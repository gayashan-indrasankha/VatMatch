// Runs before Claude Code changes a file. Keeps each agent inside its own files (.claude/ownership.json).
import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { fits } from '../../scripts/lib/plan.mjs';

const { agent_type: agent, cwd, tool_input: input } = JSON.parse(readFileSync(0, 'utf8'));
const target = path.resolve(cwd, input.file_path ?? input.notebook_path);

function answer(reason) {
  if (reason) {
    console.log(JSON.stringify({
      hookSpecificOutput: { hookEventName: 'PreToolUse', permissionDecision: 'deny', permissionDecisionReason: reason },
    }));
  }
  process.exit(0);
}

// The repository or worktree that holds the file. A file outside both is none of this hook's business.
let top = path.dirname(target);
while (!existsSync(path.join(top, '.git'))) {
  if (path.dirname(top) === top) answer();
  top = path.dirname(top);
}
const file = path.relative(top, target).split(path.sep).join('/');
if (!existsSync(path.join(top, 'docs/plan/tasks.json'))) answer();

if (/(^|\/)\.env$/.test(file)) answer('.env holds secrets. Only Gayashan changes it');
if (file === 'docs/plan/tasks.md') answer('This file is written by a script. Change docs/plan/tasks.json, then run: node scripts/task.mjs render');
if (file.startsWith('.git/')) answer('Do not change files of Git by hand');
if (/\/db\/migration\/V[^/]+\.sql$/.test(file)) {
  try {
    execFileSync('git', ['cat-file', '-e', `origin/main:${file}`], { cwd: top, stdio: 'ignore' });
    answer('This migration is merged and may already have run. Write a new one');
  } catch { /* It is not on main yet, so it may still change. */ }
}

const owners = JSON.parse(readFileSync(path.join(top, '.claude/ownership.json'), 'utf8'));
const own = owners[agent];
if (Array.isArray(own)) {
  const allowed = own.some((pattern) => fits(file, pattern)) && !own.some((pattern) => pattern.startsWith('!') && fits(file, pattern.slice(1)));
  const trying = owners.tries[agent]?.some((pattern) => fits(file, pattern));
  if (!allowed && !trying) answer(`${file} does not belong to ${agent}. Do not work around this. Finish what you can, and tell the lead what has to change there and why`);
}
