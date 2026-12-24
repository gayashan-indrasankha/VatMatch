#!/usr/bin/env node
// Fails when a task that is merged, or the task of this branch, covers a requirement (R) or threat (T)
// that no test names. Quality goals (Q) are measured, so they are not asked for here (Q4, Q7).
// A JUnit test names it with @Tag("R13"), a Vitest or Playwright test with [R13] in its title.
import { readdirSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { doneTasks, loadPlan, root } from './lib/plan.mjs';
import { tryGit } from './lib/git.mjs';

const SKIP = new Set(['node_modules', '.git', 'target', 'dist', 'reports', 'worktrees', 'tools']);
const TEST_FILE = /(\.java|\.test\.tsx?|\.spec\.tsx?)$/;

/** Every file under a folder that is a test file. */
function testFiles(dir) {
  let entries;
  try { entries = readdirSync(dir, { withFileTypes: true }); } catch { return []; }
  return entries.flatMap((entry) => {
    const file = path.join(dir, entry.name);
    if (entry.isDirectory()) return SKIP.has(entry.name) ? [] : testFiles(file);
    return TEST_FILE.test(entry.name) ? [file] : [];
  });
}

/** The numbers (R13, T4) that the text of one test file names. */
export function namedIn(file, text) {
  const found = new Set();
  const add = (list) => list.match(/[RT]\d+/g)?.forEach((id) => found.add(id));
  if (file.endsWith('.java')) {
    for (const [, args] of text.matchAll(/@Tag\(\s*"([^"]*)"\s*\)/g)) add(args);
  } else {
    for (const [, list] of text.matchAll(/\[((?:[RT]\d+)(?:[,\s]+[RT]\d+)*)\]/g)) add(list);
  }
  return found;
}

/** The lines to print: one for each requirement or threat that a finished task covers and no test names. */
export function problems(plan, taskIds, named) {
  const out = [];
  for (const task of plan.tasks.filter((t) => taskIds.has(t.id))) {
    for (const id of task.covers.filter((c) => /^[RT]\d+$/.test(c))) {
      if (!named.has(id)) out.push(`${task.id} covers ${id}, but no test names it. Tag a JUnit test with @Tag("${id}") or put [${id}] in the title of a Vitest or Playwright test`);
    }
  }
  return out;
}

/** The task of the current branch. On GitHub the branch of a pull request is in GITHUB_HEAD_REF. */
const branchTask = (env) => /(?:^|\/)(VM-\d+)-/.exec(env.GITHUB_HEAD_REF || tryGit('branch', '--show-current') || '')?.[1];

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const top = root();
  const plan = loadPlan(top);
  const ids = new Set(doneTasks().keys());
  const current = branchTask(process.env);
  if (current) ids.add(current);
  const named = new Set();
  for (const dir of ['backend/src/test', 'frontend']) {
    for (const file of testFiles(path.join(top, dir))) namedIn(file, readFileSync(file, 'utf8')).forEach((id) => named.add(id));
  }
  const found = problems(plan, ids, named);
  if (found.length) {
    console.error(found.map((line) => `- ${line}`).join('\n'));
    process.exit(1);
  }
  console.log(`Every requirement and threat of ${ids.size} finished or current tasks has a test`);
}
