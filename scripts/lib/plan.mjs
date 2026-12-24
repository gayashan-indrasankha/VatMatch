// Reads docs/plan/tasks.json and works out the state of every task from Git.
import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { git, tryGit } from './git.mjs';

export const root = () => git('rev-parse', '--show-toplevel');
export const loadPlan = (dir = root()) => JSON.parse(readFileSync(path.join(dir, 'docs/plan/tasks.json'), 'utf8'));

const slug = (title) => title.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
export const branchOf = (task) => `${task.kind}/${task.id}-${slug(task.title)}`;

/** Every path a task is about, with packages written out as main and test folders. */
export function pathsOf(task) {
  const packages = (task.packages ?? []).flatMap((name) => ['main', 'test'].map((part) => `backend/src/${part}/java/lk/vatmatch/${name}/**`));
  return [...packages, ...(task.files ?? [])];
}

/** Does a path fit a pattern such as "docs/**"? A single star stays inside one folder. */
export const fits = (file, pattern) => new RegExp(`^${pattern.split('**').map((part) => part
  .replace(/[.+?^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '[^/]*')).join('.*')}$`).test(file);

/** Every branch may change the task list. Tasks for a package may also change settings and test helpers, which does not keep two tasks apart. */
export const PLAN_FILES = ['docs/plan/tasks.json', 'docs/plan/tasks.md'];
const SHARED = ['backend/src/main/resources/**', 'backend/src/test/resources/**', 'backend/src/test/java/lk/vatmatch/support/**'];

/** The changed files that are none of the task's business. */
export function outside(task, files) {
  const mine = [...pathsOf(task), ...PLAN_FILES, ...(task.packages ? SHARED : []), ...(task.learn ? [task.learn] : [])];
  return files.filter((file) => !mine.some((pattern) => fits(file, pattern)));
}

/** Two tasks collide when one path is inside another. Learning notes and the log never block anything. */
export function collide(a, b) {
  const plain = (task) => pathsOf(task).filter((p) => !/^docs\/(learn|status)\//.test(p)).map((p) => p.replace(/\/\*\*$/, ''));
  return plain(a).some((x) => plain(b).some((y) => x === y || x.startsWith(`${y}/`) || y.startsWith(`${x}/`)));
}

/** Tasks that are done: main has a merge commit with the line "Task: VM-xx". */
export function doneTasks() {
  const log = tryGit('log', 'origin/main', '--first-parent', '--format=%h %(trailers:key=Task,valueonly,separator=%x2C)') ?? '';
  return new Map(log.split('\n').flatMap((line) => {
    const [commit, ids = ''] = line.split(' ');
    return ids.split(',').filter(Boolean).map((id) => [id.trim(), commit]);
  }));
}

/** Local and pushed branches for each task. */
export function branches() {
  const found = new Map();
  for (const name of (tryGit('for-each-ref', '--format=%(refname:short)', 'refs/heads', 'refs/remotes/origin') ?? '').split('\n')) {
    const id = /\/(VM-\d+)-/.exec(name)?.[1];
    if (id) found.set(id, [...(found.get(id) ?? []), name]);
  }
  return found;
}

export const passedGates = () => (tryGit('tag', '--list', 'gate/*') ?? '').split('\n').filter(Boolean).map((tag) => tag.slice(5));

/** done, running, ready or waiting. Optional tasks only start when every other task is done. */
export function stateOf(task, plan, done, open) {
  if (done.has(task.id)) return 'done';
  if (open.has(task.id)) return 'running';
  const after = task.optional ? plan.tasks.filter((other) => !other.optional).map((other) => other.id) : task.after;
  if (!after.every((id) => done.has(id))) return 'waiting';
  return 'ready';
}

/** The first gate that has not passed. Tasks of later days wait for it. */
export const nextGate = (plan, passed) => plan.gates.find((gate) => !passed.includes(gate.id));

/** Tasks to start now: ready, before the next gate, and not touching the files of a running one. A task marked "alone" needs a quiet PC. */
export function startable(plan, done, open, passed, slots = 2) {
  const busy = plan.tasks.filter((task) => stateOf(task, plan, done, open) === 'running');
  const running = busy.length;
  const gate = nextGate(plan, passed);
  for (const task of plan.tasks) {
    if (busy.length >= slots || busy.some((other) => other.alone)) break;
    if (stateOf(task, plan, done, open) !== 'ready' || (gate && task.day > gate.day)) continue;
    if (!busy.some((other) => task.alone || collide(task, other))) busy.push(task);
  }
  return busy.slice(running);
}

/** Results of checks and reviews. They live next to .git, so all worktrees share them and nothing is committed. */
export function evidenceFile(name) {
  const dir = path.resolve(git('rev-parse', '--path-format=absolute', '--git-common-dir'), 'vatmatch');
  mkdirSync(dir, { recursive: true });
  return path.join(dir, name);
}
export function readEvidence(name) {
  const file = evidenceFile(name);
  return existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : null;
}
export const writeEvidence = (name, value) => writeFileSync(evidenceFile(name), `${JSON.stringify(value, null, 2)}\n`);

/** Reads JUnit XML reports newer than a moment, as name -> { tests, bad, skipped }. */
export function readReports(dirs, since = 0) {
  const results = new Map();
  const files = dirs.filter(existsSync).flatMap((dir) => readdirSync(dir).filter((f) => f.endsWith('.xml')).map((f) => path.join(dir, f)));
  for (const file of files.filter((f) => statSync(f).mtimeMs >= since)) {
    for (const [, attributes] of readFileSync(file, 'utf8').matchAll(/<testsuite\s([^>]*)>/g)) {
      const value = (name) => new RegExp(`(?:^|\\s)${name}="([^"]*)"`).exec(attributes)?.[1] ?? '0';
      const raw = value('name');
      const name = /\.(test|spec)\.tsx?$/.test(raw) ? raw.split(/[\\/]/).at(-1) : raw.split('.').at(-1);
      const old = results.get(name) ?? { tests: 0, bad: 0, skipped: 0 };
      results.set(name, {
        tests: old.tests + Number(value('tests')),
        bad: old.bad + Number(value('failures')) + Number(value('errors')),
        skipped: old.skipped + Number(value('skipped')),
      });
    }
  }
  return results;
}

/** What is missing before the tests that a task promised count as proof. */
export const missingTests = (names, results) => names.flatMap((name) => {
  const result = results.get(name);
  if (!result || result.tests === 0) return [`${name} did not run`];
  if (result.bad) return [`${name} has ${result.bad} failures`];
  if (result.skipped) return [`${name} skipped ${result.skipped} tests`];
  return [];
});

/** docs/plan/tasks.md, written from the list. */
export function renderPlan(plan) {
  const link = (reference) => {
    const [file, anchor] = reference.split('#');
    const relative = path.posix.relative('docs/plan', file);
    return `[${anchor ? `${path.posix.basename(file)}, ${anchor.replace(/-/g, ' ')}` : path.posix.basename(file)}](${relative}${anchor ? `#${anchor}` : ''})`;
  };
  const lines = [
    '# VatMatch: tasks', '',
    '<!-- Written by "node scripts/task.mjs render" from tasks.json. Do not edit this file. -->', '',
    'Every task is one branch and one pull request. What "done" means for all of them is in [quality.md](../quality.md#ready-and-done). The order and the parallel lanes are in [the roadmap](roadmap.md).', '',
    `Every task also runs ${Object.values(plan.checks).filter((check) => check.from).map((check) => `\`${check.run}\` (from ${check.from} on)`).join(' and ')}.`, '',
    `Sizes are estimates of the agents' time from start to merge, with checks, review and one round of fixes: S is ${plan.sizes.S} minutes, M is ${plan.sizes.M} and L is ${plan.sizes.L}. They are corrected with real numbers after Day 1.`, '',
    '| Task | What | Agent | Size | Day | After | Covers |', '|---|---|---|---|---|---|---|',
    ...plan.tasks.map((t) => `| [${t.id}](#${`${t.id}-${t.title}`.toLowerCase().replace(/[^a-z0-9 -]/g, '').replace(/ /g, '-')}) | ${t.title}${t.optional ? ' (optional)' : ''} | ${t.agent} | ${t.size} | ${t.day} | ${t.after.join(', ') || '-'} | ${t.covers.join(', ') || '-'} |`), '',
  ];
  for (const task of plan.tasks) {
    lines.push(`## ${task.id} ${task.title}`, '', `${task.deliver}.`, '',
      `- **Who and where:** ${task.agent}, on \`${branchOf(task)}\`, in ${pathsOf(task).map((p) => `\`${p}\``).join(', ')}`,
      `- **Read first:** ${task.read.map(link).join(', ')}`);
    if (task.approval) lines.push(`- **Needs Gayashan's yes:** ${task.approval}`);
    if (task.alone) lines.push('- **Runs alone**, because other work on the PC would change the result');
    if (task.learn) lines.push(`- **Explain it in:** \`${task.learn}\``);
    if (task.tests.length) lines.push(`- **Tests that must exist and pass:** ${task.tests.map((t) => `\`${t}\``).join(', ')}`);
    lines.push(`- **Checked with:** ${task.verify.map((name) => `\`${plan.checks[name].run}\``).join(', ')}`, '- **Accepted when:**',
      ...task.accept.map((line) => `  - ${line}`), '');
  }
  return `${lines.join('\n').trimEnd()}\n`;
}

/** docs/status/log.md, written from the gate tags and the merges on main. */
export function renderLog(plan, passed, done) {
  const day = (commit) => git('show', '-s', '--format=%ad', '--date=format:%d %b %Y', commit).split('\n').at(-1);
  const title = (id) => plan.tasks.find((task) => task.id === id)?.title ?? '';
  const needed = plan.tasks.filter((task) => !task.optional);
  const lines = ['# VatMatch: progress', '', '<!-- Written by "node scripts/task.mjs log --write" from Git. Do not edit this file. -->', '',
    `${needed.filter((task) => done.has(task.id)).length} of ${needed.length} tasks are merged. ${passed.length ? `Gates passed: ${passed.join(', ')}.` : 'No gate has passed yet.'} For the current state, run \`node scripts/task.mjs\`.`, ''];
  const told = new Set();
  const list = (commit) => [...done].reverse().filter(([id, merge]) => !told.has(id) && (!commit || tryGit('merge-base', '--is-ancestor', merge, commit) !== null))
    .map(([id, merge]) => { told.add(id); return `- ${day(merge)}: ${id} ${title(id)} (${merge})`; });
  for (const gate of passed) {
    const message = git('for-each-ref', '--format=%(contents:body)', `refs/tags/gate/${gate}`);
    lines.push(`## ${gate} ${plan.gates.find(({ id }) => id === gate)?.title}, ${git('for-each-ref', '--format=%(taggerdate:format:%d %b %Y)', `refs/tags/gate/${gate}`)}`, '', message, '', ...list(`gate/${gate}`), '');
  }
  const rest = list();
  if (rest.length) lines.push('## Since then', '', ...rest, '');
  return `${lines.join('\n').trimEnd()}\n`;
}
