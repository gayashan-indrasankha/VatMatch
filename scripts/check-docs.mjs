#!/usr/bin/env node
// Checks the documents: links, the task list, and that every requirement and threat has a task and a test.
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import path from 'node:path';
import { fits, loadPlan, pathsOf, renderPlan, root } from './lib/plan.mjs';
import { subjectProblems } from './lib/git.mjs';

const top = root();
const problems = [];
const read = (file) => readFileSync(path.join(top, file), 'utf8').replace(/\r/g, '');
const skip = new Set(['node_modules', '.git', 'target', 'dist', 'worktrees']);

function files(dir, keep) {
  return readdirSync(path.join(top, dir), { withFileTypes: true }).flatMap((entry) => {
    const name = path.posix.join(dir, entry.name);
    if (entry.isDirectory()) return skip.has(entry.name) ? [] : files(name, keep);
    return keep(name) ? [name] : [];
  });
}

/** The anchors GitHub makes from the headings of a file. */
const anchors = new Map();
function anchorsOf(file) {
  if (!anchors.has(file)) {
    const seen = new Map();
    const text = read(file).replace(/^```[\s\S]*?^```/gm, '');
    anchors.set(file, new Set([...text.matchAll(/^#{1,6} (.+)$/gm)].map(([, title]) => {
      const plain = title.replace(/\[([^\]]*)\]\([^)]*\)/g, '$1').replace(/[`*]/g, '');
      const slug = plain.trim().toLowerCase().replace(/[^\p{L}\p{N}\s_-]/gu, '').replace(/\s/g, '-');
      const count = seen.get(slug) ?? 0;
      seen.set(slug, count + 1);
      return count ? `${slug}-${count}` : slug;
    })));
  }
  return anchors.get(file);
}
function checkLink(from, link, base) {
  const [target, anchor] = link.split('#');
  const file = target ? path.posix.normalize(path.posix.join(base, decodeURI(target))) : from;
  if (!existsSync(path.join(top, file))) problems.push(`${from}: ${link} does not exist`);
  else if (anchor && file.endsWith('.md') && !anchorsOf(file).has(anchor)) problems.push(`${from}: ${link} has no such heading`);
}

const plan = loadPlan(top);
const ids = plan.tasks.map((task) => task.id);
for (const file of files('.', (name) => name.endsWith('.md'))) {
  const text = read(file);
  for (const [, link] of text.replace(/^```[\s\S]*?^```/gm, '').replace(/`[^`\n]*`/g, '').matchAll(/\]\(([^)\s]+)\)/g)) {
    if (!/^[a-z]+:/i.test(link)) checkLink(file, link, path.posix.dirname(file));
  }
  for (const [id] of text.matchAll(/\bVM-\d+/g)) if (!ids.includes(id)) problems.push(`${file}: there is no task ${id}`);
}
for (const [job, id] of Object.entries(plan.ci)) if (!ids.includes(id)) problems.push(`tasks.json ci: the job ${job} comes with ${id}, which does not exist`);

const owners = JSON.parse(read('.claude/ownership.json'));
/** Whether an agent may change everything a path names. */
function owns(agent, wanted) {
  const inside = (list) => list.some((pattern) => pattern === wanted || fits(wanted.replace(/\*\*$/, 'x'), pattern));
  const list = owners[agent] ?? [];
  return inside(list.filter((pattern) => !pattern.startsWith('!'))) && !inside(list.filter((pattern) => pattern.startsWith('!')).map((pattern) => pattern.slice(1)));
}
const agents = new Set(['lead', ...files('.claude/agents', (name) => name.endsWith('.md')).map((name) => path.posix.basename(name, '.md'))]);
plan.tasks.forEach((task, index) => {
  const say = (problem) => problems.push(`tasks.json ${task.id}: ${problem}`);
  if (ids.indexOf(task.id) !== index) say('is there twice');
  if (!agents.has(task.agent)) say(`there is no agent ${task.agent}`);
  if (!plan.sizes[task.size]) say(`there is no size ${task.size}`);
  if (!['feature', 'fix', 'docs', 'test', 'build'].includes(task.kind)) say(`there is no kind ${task.kind}`);
  if (!task.accept.length || !task.verify.length || !task.deliver || !pathsOf(task).length) say('something is missing');
  for (const before of task.after) {
    const other = plan.tasks.find((t) => t.id === before);
    if (!other) say(`waits for ${before}, which does not exist`);
    else if (ids.indexOf(before) > index && other.day >= task.day) say(`waits for ${before}, which comes later`);
    else if (other.day > task.day) say(`waits for ${before}, which is on a later day`);
    else if (other.optional && !task.optional) say(`waits for ${before}, which is optional`);
  }
  if (owners[task.agent]?.length && !task.optional) {
    for (const wanted of [...pathsOf(task), ...(task.learn ? [task.learn] : [])]) if (!owns(task.agent, wanted)) say(`${task.agent} may not change ${wanted} (.claude/ownership.json)`);
  }
  for (const name of task.verify) if (!plan.checks[name]) say(`there is no check ${name}`);
  for (const reference of task.read) checkLink('docs/plan/tasks.json', reference, '.');
  subjectProblems(`${task.title} (${task.id})`).forEach(say);
});

/** Table rows that start with an id such as R1 or T3, as id -> whole row. */
const rows = (file, letter) => new Map([...read(file).matchAll(new RegExp(`^\\| (${letter}\\d+) \\|.*$`, 'gm'))].map(([row, id]) => [id, row]));
const requirements = [...rows('docs/requirements.md', 'R').keys(), ...rows('docs/requirements.md', 'Q').keys()];
const threats = rows('docs/security.md', 'T');
const covered = new Set(plan.tasks.flatMap((task) => task.covers));
const automatic = new Set(['T20']); // The scan in CI (VM-04) covers it, not a test.
for (const id of [...requirements, ...threats.keys()]) if (!covered.has(id) && !automatic.has(id)) problems.push(`No task covers ${id}`);
for (const id of covered) if (!requirements.includes(id) && !threats.has(id)) problems.push(`tasks.json covers ${id}, which does not exist`);

const testName = /\b[A-Z]\w+(?:Test|IT)\b|\b[a-z]\w*\.spec\.ts\b/g;
const planned = new Set(plan.tasks.flatMap((task) => task.tests));
for (const file of ['docs/quality.md', 'docs/security.md']) {
  for (const [name] of read(file).matchAll(testName)) if (!planned.has(name)) problems.push(`${file}: no task writes ${name}`);
}
for (const [, names, tests, tasks] of read('docs/quality.md').matchAll(/^\| ((?:[RQ]\d+(?:, )?)+) [^|]*\|([^|]*)\| ((?:VM-\d+(?:, )?)+) \|$/gm)) {
  const found = tasks.split(', ').map((id) => plan.tasks.find((task) => task.id === id));
  for (const id of names.split(', ')) {
    if (!found.every((task) => task?.covers.includes(id))) problems.push(`docs/quality.md: ${tasks} do not all cover ${id}`);
  }
  for (const [test] of tests.matchAll(testName)) if (!found.some((task) => task?.tests.includes(test))) problems.push(`docs/quality.md: ${tasks} do not write ${test}`);
}
if (existsSync(path.join(top, 'docs/plan/tasks.md')) && read('docs/plan/tasks.md') !== renderPlan(plan)) {
  problems.push('docs/plan/tasks.md is out of date. Run: node scripts/task.mjs render');
}
for (const file of files('docs', (name) => statSync(path.join(top, name)).size === 0)) problems.push(`${file} is empty`);

if (problems.length) {
  console.error([...new Set(problems)].map((problem) => `- ${problem}`).join('\n'));
  process.exit(1);
}
console.log(`Documents are consistent: ${plan.tasks.length} tasks, ${requirements.length} requirements, ${threats.size} threats`);
