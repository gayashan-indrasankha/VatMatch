#!/usr/bin/env node
// Fails when a task that is merged, or the task of this branch, covers a requirement (R) or threat (T)
// that no test names. Quality goals (Q) are measured, so they are not asked for here (Q4, Q7).
// A JUnit test names it with @Tag("R13"), a Vitest or Playwright test with [R13] in its title.
// Comments and tests that are switched off do not count: @Disabled on a method or an enclosing class, and
// it/test/describe with .skip, .todo, .fixme or .skipIf, also xit, xtest, xdescribe, around a test or on it.
//
// Not caught, because this reads text and does not parse the languages:
// - conditional switches such as @DisabledOnOs, @DisabledIf and @EnabledIf, and test.skip(condition, ...) in a body
// - @Disabled on a base class in another file, or inside a meta-annotation, and @Disabled written as a full name
// - a test or a tag that is made with a loop or a helper function, a title built from several parts,
//   and template strings with ${...} that hold a quote or a parenthesis
// - tests of other languages, and annotations that are not written as plain text
// So the check proves that a test names the number. That the test runs and can fail is shown by the tests,
// and by the review.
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

/** The text without comments. Strings are kept whole, so "http://x" is not cut. */
export const withoutComments = (text) => text.replace(
  /('(?:\\.|[^'\\\n])*'|"(?:\\.|[^"\\\n])*"|`(?:\\.|[^`\\])*`)|\/\/[^\n]*|\/\*[\s\S]*?\*\//g, (all, string) => string ?? ' ');

/** The same text, with the inside of every string blanked, so that brackets in a string do not count. */
const shape = (code) => code.replace(/'(?:\\.|[^'\\\n])*'|"(?:\\.|[^"\\\n])*"|`(?:\\.|[^`\\])*`/g, (all) => all[0] + ' '.repeat(all.length - 2) + all.at(-1));

/** The index of the bracket that closes the one at `open`, or the end of the text. */
function closing(text, open) {
  const pairs = { '(': ')', '{': '}', '[': ']' };
  const stack = [];
  for (let i = open; i < text.length; i += 1) {
    if (pairs[text[i]]) stack.push(pairs[text[i]]);
    else if (text[i] === stack.at(-1) && stack.pop() && !stack.length) return i;
  }
  return text.length;
}

/** JUnit: the tags of tests that are not disabled, on the method or on any class around it. */
function javaNames(text, add) {
  const code = withoutComments(text);
  const plain = shape(code);
  // Every class with its annotations: [from, closing brace]
  const classes = [...plain.matchAll(/\b(?:class|interface|record|enum)\s+\w+[^{;]*\{/g)].map((match) => {
    const open = match.index + match[0].length - 1;
    const from = Math.max(plain.lastIndexOf(';', match.index), plain.lastIndexOf('{', match.index), plain.lastIndexOf('}', match.index)) + 1;
    return { disabled: /@Disabled\b/.test(plain.slice(from, open)), open, close: closing(plain, open) };
  });
  for (const tag of code.matchAll(/@Tag\(\s*"([^"]*)"\s*\)/g)) {
    // The annotations and the head of the method around this tag, from the last ; { } before it to the next { or ;
    const from = Math.max(plain.lastIndexOf(';', tag.index), plain.lastIndexOf('{', tag.index), plain.lastIndexOf('}', tag.index)) + 1;
    const end = plain.slice(tag.index).search(/[{;]/);
    const head = plain.slice(from, end < 0 ? plain.length : tag.index + end);
    const inDisabledClass = classes.some((c) => c.disabled && c.open < tag.index && tag.index < c.close);
    if (!/@Disabled\b/.test(head) && !inDisabledClass) add(tag[1]);
  }
}

/** Vitest and Playwright: [R13] in the title of a test that is not switched off, itself or by a describe around it. */
function scriptNames(text, add) {
  const code = withoutComments(text);
  const plain = shape(code);
  const call = /(?:^|[^\w.$])(xit|xtest|xdescribe|it|test|describe)((?:\.\w+)*)\s*\(/g;
  // The text of every call that is switched off, with the calls that follow it, as in it.each(rows)('title', fn)
  const off = [...plain.matchAll(call)].filter((m) => /^x/.test(m[1]) || /\.(skip|todo|fixme|skipIf)\b/.test(m[2])).map((m) => {
    let end = closing(plain, m.index + m[0].length - 1);
    while (/^\s*\(/.test(plain.slice(end + 1))) end = closing(plain, end + 1 + plain.slice(end + 1).indexOf('('));
    return [m.index, end];
  });
  for (const title of code.matchAll(/(['"`])((?:\\.|(?!\1)[^\\\n])*\[(?:[RT]\d+)(?:[,\s]+[RT]\d+)*\](?:\\.|(?!\1)[^\\\n])*)\1/g)) {
    const before = plain.slice(Math.max(0, title.index - 1500), title.index);
    if (![...before.matchAll(call)].length) continue; // not the title of a test
    if (!off.some(([from, to]) => from <= title.index && title.index <= to)) add(title[2]);
  }
}

/** The numbers (R13, T4) that the text of one test file names. */
export function namedIn(file, text) {
  const found = new Set();
  const add = (list) => list.match(/[RT]\d+/g)?.forEach((id) => found.add(id));
  (file.endsWith('.java') ? javaNames : scriptNames)(text, add);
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
export const branchTask = (env, localBranch) => /(?:^|\/)(VM-\d+)-/.exec(env.GITHUB_HEAD_REF || localBranch || '')?.[1];

/** The tasks that have to have their tests: the merged ones and the task of this branch. */
export function finishedTasks(merged, env, localBranch) {
  const ids = new Set(merged);
  const current = branchTask(env, localBranch);
  if (current) ids.add(current);
  return ids;
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const top = root();
  // Without the merged tasks the check would only look at the branch's own task and pass too easily.
  if (tryGit('rev-parse', '--verify', '-q', 'origin/main') === null) {
    console.error('- origin/main cannot be read, so the merged tasks are unknown. In CI, check out the full history (fetch-depth 0). On the PC: git fetch origin');
    process.exit(1);
  }
  const plan = loadPlan(top);
  const merged = [...doneTasks().keys()];
  if (!merged.length) {
    console.error('- origin/main has no merged task, which cannot be right');
    process.exit(1);
  }
  const ids = finishedTasks(merged, process.env, tryGit('branch', '--show-current'));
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
