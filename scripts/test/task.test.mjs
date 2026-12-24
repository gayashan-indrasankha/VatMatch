// Plays tasks from start to merge in a throwaway repository. A small stand-in for "gh" does the work of GitHub.
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { cpSync, existsSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test, { after, before } from 'node:test';
import { fileURLToPath } from 'node:url';
import { collide, fits, missingTests, outside, readReports, startable } from '../lib/plan.mjs';

const top = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const base = realpathSync.native(mkdtempSync(path.join(os.tmpdir(), 'vatmatch-')));
const work = path.join(base, 'work');
const environment = {
  ...process.env, VATMATCH_GH: path.join(base, 'gh.cjs'), GH_STATE: path.join(base, 'gh.json'), GH_REMOTE: path.join(base, 'remote.git'),
  GIT_CONFIG_GLOBAL: path.join(base, 'gitconfig'), GIT_CONFIG_NOSYSTEM: '1', CLAUDE_CODE_REMOTE: '', TOUCH: '',
};
function sh(program, args, options = {}) {
  const result = spawnSync(program, args, { cwd: work, encoding: 'utf8', ...options, env: { ...environment, ...options.env } });
  return { ok: result.status === 0, text: `${result.stdout}${result.stderr}` };
}
const git = (...args) => { const r = sh('git', args); assert.ok(r.ok, `git ${args.join(' ')}\n${r.text}`); return r.text.trim(); };
const task = (...args) => sh('node', ['scripts/task.mjs', ...args]);
const at = (folder, ...args) => sh('node', ['scripts/task.mjs', ...args], { cwd: folder });
const passes = (result) => { assert.ok(result.ok, result.text); return result.text; };
const write = (name, text, folder = work) => { mkdirSync(path.dirname(path.join(folder, name)), { recursive: true }); writeFileSync(path.join(folder, name), text); };
const commit = (message, folder = work) => { git('-C', folder, 'add', '-A'); git('-C', folder, 'commit', '-m', message); };
const report = (name, failures = 0) => `<?xml version="1.0"?><testsuite name="lk.vatmatch.${name}" tests="3" failures="${failures}" errors="0" skipped="0"></testsuite>`;
const review = path.join(base, 'review.md');
const description = path.join(base, 'pr.md');
const agent = (name) => path.join(work, '.claude/worktrees', name);

/** What GitHub knows: who is signed in, the app that acts for them, and the jobs of the newest commit. */
const github = (changes) => writeFileSync(environment.GH_STATE, JSON.stringify({ ...JSON.parse(readFileSync(environment.GH_STATE)), ...changes }));
const job = (name, conclusion = 'success', status = 'completed') => ({ name, status, conclusion });

const common = { kind: 'feature', agent: 'backend-engineer', size: 'S', covers: [], read: [], deliver: 'x', accept: ['x'], tests: [], verify: ['docs'] };
const plan = {
  sizes: { S: 15, M: 35, L: 70 },
  gates: [{ id: 'G1', decides: 'lead', day: 1, title: 'One' }, { id: 'G2', decides: 'Gayashan', day: 2, title: 'Two' }],
  checks: { docs: { dir: '.', run: 'node -e 0' }, late: { dir: '.', run: 'node -e 0', from: 'VM-02' }, unit: { dir: '.', run: 'node make-report.mjs', reports: ['reports'] } },
  ci: { Fast: 'VM-04' },
  tasks: [
    { ...common, id: 'VM-01', title: 'Add the first thing', day: 1, after: [], files: ['a/**'], tests: ['FirstTest'], verify: ['unit'] },
    { ...common, id: 'VM-02', title: 'Add the second thing', day: 2, after: ['VM-01'], files: ['b/**'] },
    { ...common, id: 'VM-04', title: 'Run the checks', day: 2, after: ['VM-02'], files: ['.github/**'] },
  ],
};

const GH = `const { execFileSync } = require('child_process'); const fs = require('fs');
const args = process.argv.slice(2); const all = args.join(' ');
const state = JSON.parse(fs.readFileSync(process.env.GH_STATE));
const save = () => fs.writeFileSync(process.env.GH_STATE, JSON.stringify(state));
const flag = (name) => args[args.indexOf(name) + 1];
const git = (...a) => execFileSync('git', ['-C', process.env.GH_REMOTE, ...a], { encoding: 'utf8' }).trim();
const out = (value) => console.log(JSON.stringify(value));
const person = { login: 'owner' };
if (all === 'api user') out({ login: state.login });
else if (all === 'api repos/{owner}/{repo}') out({ owner: { login: 'owner' } });
else if (all.includes('/check-runs')) out({ check_runs: state.checks });
else if (all.startsWith('pr create')) { state.pr = { number: 7, title: flag('--title'), body: fs.readFileSync(flag('--body-file'), 'utf8'), state: 'open', merge: null }; save(); console.log('https://github.com/owner/repo/pull/7'); }
else if (all.startsWith('pr list')) out(state.pr && state.pr.state === 'open' ? [state.pr] : []);
else if (all.startsWith('pr comment')) { state.comment = fs.readFileSync(flag('--body-file'), 'utf8'); save(); console.log('https://github.com/owner/repo/pull/7#issuecomment-1'); }
else if (all.includes('/issues/7')) out({ user: person, state: state.pr.state, performed_via_github_app: state.app, pull_request: { merged_at: state.pr.merge } });
else if (all.includes('/pulls/7/commits')) out([{ sha: 'abcdef1234', author: state.author ?? person, committer: state.committer ?? person }]);
else if (all.includes('/pulls/7')) out({ merge_commit_sha: state.pr.merge });
else if (all.includes('/commits/')) out({ author: state.mergeAuthor ?? person, commit: { message: git('show', '-s', '--format=%B', 'main') } });
else if (all.startsWith('pr merge')) {
  const head = flag('--match-head-commit'); const tree = git('rev-parse', head + '^{tree}');
  const id = git('-c', 'user.name=Test Person', '-c', 'user.email=test@example.com', 'commit-tree', tree, '-p', 'main', '-p', head, '-m', flag('--subject'), '-m', flag('--body'));
  git('update-ref', 'refs/heads/main', id); state.pr.state = 'closed'; state.pr.merge = id; save();
} else { console.error('unexpected gh ' + all); process.exit(1); }
`;

before(() => {
  writeFileSync(environment.VATMATCH_GH, GH);
  writeFileSync(environment.GH_STATE, JSON.stringify({ login: 'owner', app: null, checks: [] }));
  writeFileSync(environment.GIT_CONFIG_GLOBAL, '[user]\n\tname = Test Person\n\temail = test@example.com\n[init]\n\tdefaultBranch = main\n[advice]\n\tdetachedHead = false\n');
  writeFileSync(review, 'Everything in the criteria is met.');
  writeFileSync(description, '## What changed\nThe first thing exists.\n\n## Why\nR1.\n\n## How it was tested\nFirstTest\n');
  sh('git', ['init', '--bare', path.join(base, 'remote.git')], { cwd: base });
  sh('git', ['clone', path.join(base, 'remote.git'), work], { cwd: base });
  for (const folder of ['scripts', '.githooks']) cpSync(path.join(top, folder), path.join(work, folder), { recursive: true });
  write('docs/plan/tasks.json', JSON.stringify(plan, null, 2));
  write('make-report.mjs', `import { appendFileSync, mkdirSync, writeFileSync } from 'node:fs';
mkdirSync('reports', { recursive: true });
writeFileSync('reports/TEST-lk.vatmatch.FirstTest.xml', ${JSON.stringify(report('FirstTest'))});
if (process.env.TOUCH) appendFileSync(process.env.TOUCH, 'changed while the checks ran');`);
  write('.gitignore', 'reports/\n.claude/worktrees/\n');
  commit('Add the plan');
  git('push', 'origin', 'main');
  git('config', 'core.hooksPath', '.githooks');
});
after(() => rmSync(base, { recursive: true, force: true, maxRetries: 5 }));

test('one task goes from start to merge, and every shortcut is refused', () => {
  assert.match(task('status').text, /0 of 3 tasks are merged[\s\S]*Can start now\n {2}VM-01/);
  assert.match(task('start', 'VM-02').text, /VM-02 waits for VM-01/);
  assert.match(sh('git', ['commit', '--allow-empty', '-m', 'Add something']).text, /goes on the branch of a task/);
  assert.match(task('start', 'VM-01').text, /Started feature\/VM-01-add-the-first-thing/);

  // The Git hooks check the message and the name.
  write('a/one.txt', '1');
  assert.match(task('verify', 'VM-01').text, /uncommitted changes/);
  git('add', '-A');
  assert.match(sh('git', ['commit', '-m', 'Added one']).text, /not a command/);
  assert.match(sh('git', ['commit', '-m', 'Add one\n\nCo-Authored-By: Claude <noreply@anthropic.com>']).text, /AI tool/);
  assert.match(sh('git', ['commit', '-m', 'Add one'], { env: { GIT_COMMITTER_NAME: 'Claude' } }).text, /committer would not be/);
  git('commit', '-m', 'Add one');

  // Nothing is ready before it was checked, reviewed and pushed.
  assert.match(task('ready', 'VM-01').text, /MISSING {2}The branch is pushed[\s\S]*MISSING {2}The checks passed/);
  const checked = passes(task('verify', 'VM-01'));
  assert.match(checked, /ran FirstTest[\s\S]*VM-01 passed/);
  assert.doesNotMatch(checked, /late/, 'a check that a later task creates does not run yet');
  passes(task('review', 'VM-01', 'pass', review));
  assert.match(task('merge', 'VM-01').text, /not ready[\s\S]*MISSING {2}The branch is pushed/);

  // Only the owner of the repository opens a pull request, from the PC.
  github({ login: 'someone' });
  assert.match(task('pr', 'VM-01', description).text, /signed in as someone, not owner/);
  github({ login: 'owner' });
  for (const args of [['pr', 'VM-01', description], ['comment', 'VM-01'], ['merge', 'VM-01'], ['gate', 'G1', '--record', review]]) {
    assert.match(sh('node', ['scripts/task.mjs', ...args], { env: { CLAUDE_CODE_REMOTE: 'true' } }).text, /only done on Gayashan's PC/, args[0]);
  }
  assert.match(passes(task('pr', 'VM-01', description)), /Opened pull request 7[\s\S]*GitHub shows only owner on pull request 7/);

  // A new commit makes the old results worthless.
  write('a/two.txt', '2');
  commit('Add two');
  assert.match(task('pr', 'VM-01').text, /Pushed to pull request 7/);
  assert.match(task('status').text, /verify is out of date, review is out of date/);
  assert.match(task('merge', 'VM-01').text, /MISSING {2}The checks passed on this commit[\s\S]*MISSING {2}The review passed/);

  // An app that acts for the owner is noticed.
  github({ app: { name: 'Some App' } });
  assert.match(task('pr', 'VM-01').text, /STOP, and tell Gayashan[\s\S]*GitHub shows the app Some App/);
  github({ app: null });

  // Another person as author or committer of a commit is noticed.
  github({ author: { login: 'someone' } });
  assert.match(task('pr', 'VM-01').text, /STOP, and tell Gayashan[\s\S]*abcdef1: GitHub shows someone as author/);
  github({ author: null, committer: { login: 'someone' } });
  assert.match(task('pr', 'VM-01').text, /STOP, and tell Gayashan[\s\S]*abcdef1: GitHub shows someone as committer/);
  github({ committer: null });

  passes(task('verify', 'VM-01'));
  passes(task('review', 'VM-01', 'pass', review));
  passes(task('comment', 'VM-01'));
  passes(task('merge', 'VM-01'));
  assert.match(git('log', '-1', '--format=%B', 'origin/main'), /^Merge VM-01: Add the first thing \(#7\)\n\nThe first thing exists\.\n\nTask: VM-01$/);
  assert.equal(git('branch', '--show-current'), 'main');
  assert.equal(git('branch', '--list', 'feature/*'), '');
  assert.match(task('status').text, /1 of 3 tasks are merged/);
  assert.match(task('start', 'VM-01').text, /VM-01 is already merged/);
});

test('later tasks wait for the gate, and a gate needs all its tasks', () => {
  assert.doesNotMatch(task('status').text, /Can start now/);
  assert.match(task('status').text, /Every task before G1 is merged/);
  assert.match(passes(task('gate', 'G1')), /ok {7}main has exactly the files of the last checked branch/);
  assert.match(task('gate', 'G2', '--record').text, /is not complete[\s\S]*MISSING {2}VM-02/);
  assert.match(task('gate', 'G1', '--record').text, /Use: gate/);
  assert.match(sh('node', ['scripts/task.mjs', 'gate', 'G1', '--record', '-'], { input: 'Written by Claude' }).text, /AI tool/);
  passes(sh('node', ['scripts/task.mjs', 'gate', 'G1', '--record', '-'], { input: 'All checks are green. The run took 4 minutes.' }));
  passes(task('note', 'Waiting', 'for', 'an', 'answer'));
  assert.match(task('status').text, /Last notes\n- .* UTC: Waiting for an answer/);
  assert.match(task('log').text, /1 of 3 tasks are merged[\s\S]*## G1 One, [\s\S]*The run took 4 minutes\.[\s\S]*VM-01 Add the first thing/);
  assert.match(task('status').text, /Gates passed: G1[\s\S]*Can start now\n {2}VM-02/);
});

test('main and pushed history are protected', () => {
  assert.match(sh('git', ['push', 'origin', 'main:main']).text, /Everything up-to-date|main only changes/);
  git('switch', '-c', 'feature/VM-02-add-the-second-thing');
  write('b/one.txt', '1');
  commit('Add the second thing');
  assert.match(sh('git', ['push', 'origin', 'HEAD:main']).text, /main only changes through a pull request/);
  git('push', '-u', 'origin', 'HEAD');
  git('commit', '--amend', '-m', 'Add something else');
  assert.match(sh('git', ['push', '--force']).text, /would remove/);
  git('reset', '--hard', 'origin/feature/VM-02-add-the-second-thing');
  git('switch', 'main');
});

test('a new agent takes over a task that an earlier one left open', () => {
  const [first, second] = [agent('first'), agent('second')];
  git('worktree', 'add', '-b', 'worktree-first', first, 'origin/main');
  git('worktree', 'add', '-b', 'worktree-second', second, 'origin/main');
  assert.match(at(first, 'start', 'VM-02').text, /Continuing feature\/VM-02/);
  write('b/half-done.txt', 'not committed', first);
  assert.match(passes(at(second, 'start', 'VM-02')), /Took the branch over from .*first\. Unsaved files are still there:\n\?\? b\/half-done\.txt[\s\S]*Continuing/);
  assert.ok(existsSync(path.join(first, 'b/half-done.txt')));
  assert.equal(git('-C', second, 'branch', '--show-current'), 'feature/VM-02-add-the-second-thing');
  // If the main folder has the branch, it goes back to main.
  git('-C', second, 'switch', '--detach');
  git('switch', 'feature/VM-02-add-the-second-thing');
  passes(at(second, 'start', 'VM-02'));
  assert.equal(git('branch', '--show-current'), 'main');
  // A folder that is gone does not keep the branch, even if its lock is still there.
  const gone = agent('gone');
  git('worktree', 'add', '--detach', gone, 'origin/main');
  passes(at(gone, 'start', 'VM-02'));
  git('worktree', 'lock', '--reason', 'left by a crash', gone);
  rmSync(gone, { recursive: true, force: true });
  assert.match(passes(at(second, 'start', 'VM-02')), /Continuing/);
  rmSync(path.join(first, 'b/half-done.txt'));
});

test('a check only counts for a clean commit with files of the task', () => {
  const second = agent('second');
  write('a/stray.txt', 'x', second);
  commit('Add a file of another task', second);
  assert.match(at(second, 'verify', 'VM-02').text, /FAILED {2}a\/stray\.txt is not a file of this task/);
  git('-C', second, 'rm', '-q', 'a/stray.txt');
  git('-C', second, 'commit', '-m', 'Remove the file of another task');
  assert.match(passes(at(second, 'verify', 'VM-02')), /ok {6}late/, 'a check runs for every task from the one on that creates it');
  // Something changes a file while the checks run.
  const plan_ = JSON.parse(readFileSync(path.join(second, 'docs/plan/tasks.json'), 'utf8'));
  plan_.tasks[1].verify = ['unit'];
  write('docs/plan/tasks.json', JSON.stringify(plan_, null, 2), second);
  commit('Check the second task with a report', second);
  const touched = sh('node', ['scripts/task.mjs', 'verify', 'VM-02'], { cwd: second, env: { TOUCH: 'b/one.txt' } });
  assert.match(touched.text, /Files changed while the checks ran[\s\S]*did not pass/);
  git('-C', second, 'restore', 'b/one.txt');
});

test('engineer and reviewer work in their own folders, and the lead merges from the main one and tidies up', () => {
  const [first, second, reviewer, busy, resumed] = ['first', 'second', 'reviewer', 'busy', 'resumed'].map(agent);
  git('worktree', 'add', '-b', 'feature/VM-04-run-the-checks', resumed, 'origin/main');
  git('worktree', 'add', '--detach', reviewer, 'origin/main');
  git('worktree', 'add', '--detach', busy, 'origin/main');
  git('worktree', 'lock', '--reason', 'an agent is running', busy);
  assert.match(at(reviewer, 'verify', 'VM-02').text, /not the newest commit/);
  passes(at(second, 'verify', 'VM-02'));
  assert.match(at(reviewer, 'review', 'VM-02', 'pass', review).text, /Review the newest commit/);
  git('-C', reviewer, 'switch', '--detach', 'feature/VM-02-add-the-second-thing');
  write('b/one.txt', 'the protection is taken away', reviewer);
  assert.match(at(reviewer, 'review', 'VM-02', 'pass', review).text, /Put it back/);
  git('-C', reviewer, 'restore', 'b/one.txt');
  passes(at(reviewer, 'review', 'VM-02', 'pass', review));
  passes(task('pr', 'VM-02', description));
  git('worktree', 'lock', '--reason', 'left by a crash', second);
  write('b/half-done.txt', 'not committed', first);
  passes(task('merge', 'VM-02'));
  const left = git('worktree', 'list');
  assert.doesNotMatch(left, /second|reviewer/, 'finished folders are removed, also a locked one that has the merged branch');
  assert.match(left, /first/, 'a folder with unsaved files stays');
  assert.match(left, /busy/, 'a folder that an agent is using stays');
  assert.match(left, /resumed/, 'so does the folder of a task that has no commit yet');
  assert.equal(git('branch', '--list', '*VM-02*', 'worktree-second'), '');
  assert.match(task('status').text, /2 of 3 tasks are merged/);
  git('worktree', 'unlock', busy);
  for (const folder of [first, busy, resumed]) git('worktree', 'remove', '--force', folder);
  git('branch', '-d', 'feature/VM-04-run-the-checks');
});

test('a missing, failed or unfinished job stops the merge', () => {
  passes(task('start', 'VM-04'));
  write('.github/workflows/checks.yml', 'name: Checks\n');
  commit('Run the checks on each push');
  passes(task('verify', 'VM-04'));
  passes(task('review', 'VM-04', 'pass', review));
  passes(task('pr', 'VM-04', description));
  const ready = (checks) => { github({ checks }); return task('ready', 'VM-04').text; };
  assert.match(ready([]), /MISSING {2}CI is green \(not yet: Fast\)/);
  assert.match(ready([job('Other')]), /MISSING {2}CI is green \(not yet: Fast\)/);
  assert.match(ready([job('Fast', 'failure'), job('Other')]), /MISSING {2}CI is green \(not yet: Fast\)/);
  assert.match(ready([job('Fast'), job('Slow', null, 'in_progress')]), /MISSING {2}CI is green \(not yet: Slow\)/);
  assert.match(task('merge', 'VM-04').text, /VM-04 is not ready/);
  assert.match(ready([job('Fast'), job('Other', 'skipped')]), /ok {7}CI is green \(2 jobs\)/);
  passes(task('merge', 'VM-04'));
  github({ checks: [job('Fast', 'failure')] });
  assert.match(task('gate', 'G2').text, /MISSING {2}CI is green/);
  github({ checks: [job('Fast')] });
  passes(task('gate', 'G2'));
});

test('a new task is written down on its own branch, and other folders find it there', () => {
  const list = JSON.parse(readFileSync(path.join(work, 'docs/plan/tasks.json'), 'utf8'));
  list.tasks.push({ ...common, id: 'VM-05', title: 'Correct the second thing', day: 2, after: ['VM-02'], files: ['b/**'] });
  write('docs/plan/tasks.json', JSON.stringify(list, null, 2));
  write('b/one.txt', 'changed');
  assert.match(task('start', 'VM-05').text, /uncommitted changes here/);
  git('restore', 'b/one.txt');
  assert.match(passes(task('start', 'VM-05')), /Started feature\/VM-05[\s\S]*changed task list came along[\s\S]*git switch main/);
  commit('Add VM-05 to the task list');
  git('switch', 'main');
  assert.match(task('status').text, /Running\n {2}VM-05 Correct the second thing/);
  // The next new task cannot take the same number.
  list.tasks.at(-1).title = 'Correct the first thing';
  write('docs/plan/tasks.json', JSON.stringify(list, null, 2));
  assert.match(task('start', 'VM-05').text, /VM-05 already belongs to feature\/VM-05-correct-the-second-thing/);
  git('restore', '.');
  const engineer = agent('engineer');
  git('worktree', 'add', '-b', 'worktree-engineer', engineer, 'origin/main');
  assert.match(at(engineer, 'show', 'VM-05').text, /VM-05 Correct the second thing/);
  assert.match(passes(at(engineer, 'start', 'VM-05')), /Continuing feature\/VM-05/);
  write('b/one.txt', 'corrected', engineer);
  commit('Correct the second thing', engineer);
  passes(at(engineer, 'verify', 'VM-05'));
});

test('when main has moved, it is merged into the branch, and conflicts are named', () => {
  const engineer = agent('engineer');
  const other = path.join(base, 'other');
  sh('git', ['clone', '-q', path.join(base, 'remote.git'), other], { cwd: base });
  write('b/one.txt', 'changed on main', other);
  commit('Change the same line on main', other);
  git('-C', other, 'push', '-q', 'origin', 'main');
  const conflict = at(engineer, 'start', 'VM-05');
  assert.ok(!conflict.ok);
  assert.match(conflict.text, /Solve the conflicts in these files and commit:\nb\/one\.txt/);
  assert.match(task('gate', 'G2').text, /MISSING {2}main has exactly the files/, 'a commit on main that did not come from a checked branch is noticed');
  write('b/one.txt', 'both', engineer);
  commit('Merge main into VM-05', engineer);
  passes(at(engineer, 'verify', 'VM-05'));
  // A conflict in the task list itself is explained, because no command works until it is solved.
  const good = readFileSync(path.join(engineer, 'docs/plan/tasks.json'), 'utf8');
  write('docs/plan/tasks.json', `<<<<<<< HEAD\n${good}`, engineer);
  assert.match(at(engineer, 'show', 'VM-05').text, /cannot be read[\s\S]*the lead solves the conflict there/);
  write('docs/plan/tasks.json', good, engineer);
});

test('three failed checks in a row stop the agent', () => {
  const engineer = agent('engineer');
  const broken = JSON.parse(readFileSync(path.join(engineer, 'docs/plan/tasks.json'), 'utf8'));
  broken.checks.docs.run = 'node -e "console.log(1);process.exit(3)"';
  write('docs/plan/tasks.json', JSON.stringify(broken, null, 2), engineer);
  commit('Break the check on purpose', engineer);
  assert.match(at(engineer, 'verify', 'VM-05').text, /FAILED {2}docs/);
  at(engineer, 'verify', 'VM-05');
  assert.match(at(engineer, 'verify', 'VM-05').text, /Failed 3 times in a row/);
});

test('promised tests must really have run', () => {
  const dir = path.join(base, 'reports');
  mkdirSync(dir, { recursive: true });
  writeFileSync(path.join(dir, 'a.xml'), report('XmlAttackTest'));
  writeFileSync(path.join(dir, 'b.xml'), report('ZipAttackTest', 1));
  writeFileSync(path.join(dir, 'c.xml'), '<testsuites><testsuite name="src/month/MonthScreen.test.tsx" tests="2" failures="0" errors="0" skipped="1"></testsuite><testsuite name="demo.spec.ts" tests="1" failures="0" skipped="0" errors="0"></testsuite></testsuites>');
  const results = readReports([dir]);
  assert.deepEqual(missingTests(['XmlAttackTest', 'demo.spec.ts'], results), []);
  assert.deepEqual(missingTests(['ZipAttackTest', 'MonthScreen.test.tsx', 'SignInIT'], results),
    ['ZipAttackTest has 1 failures', 'MonthScreen.test.tsx skipped 1 tests', 'SignInIT did not run']);
  assert.equal(readReports([dir], Date.now() + 60000).size, 0, 'old reports do not count');
});

test('tasks that touch the same files do not run together, and one that measures runs alone', () => {
  const t = (id, extra) => ({ id, day: 1, after: [], ...extra });
  assert.ok(collide(t('a', { files: ['backend/**'] }), t('b', { packages: ['matching'] })));
  assert.ok(!collide(t('a', { packages: ['imports/purchases'] }), t('b', { packages: ['imports/documents'] })));
  assert.ok(collide(t('a', { packages: ['imports'] }), t('b', { packages: ['imports/documents'] })));
  assert.ok(!collide(t('a', { files: ['docs/learn/x.md'] }), t('b', { files: ['docs/learn/x.md'] })));
  const tasks = [t('VM-1', { files: ['a/**'] }), t('VM-2', { files: ['a/b.txt'] }), t('VM-3', { files: ['c/**'] }), t('VM-4', { files: ['d/**'] })];
  const names = (list, running = []) => startable({ tasks: list, gates: [{ id: 'G1', day: 1 }] }, new Map(), new Map(running.map((id) => [id, ['x']])), []).map((x) => x.id);
  assert.deepEqual(names(tasks), ['VM-1', 'VM-3']);
  assert.deepEqual(names(tasks, ['VM-3']), ['VM-1']);
  const speed = t('VM-0', { files: ['speed/**'], alone: true });
  assert.deepEqual(names([speed, ...tasks]), ['VM-0']);
  assert.deepEqual(names([speed, ...tasks], ['VM-0']), []);
  assert.deepEqual(names([speed, ...tasks], ['VM-3']), ['VM-1']);
  assert.deepEqual(names([...tasks, speed], ['VM-1', 'VM-3']), []);
});

test('a task may change its own files, the task list, and shared settings of the backend', () => {
  const backend = { packages: ['imports'], files: ['docs/learn/imports.md'] };
  assert.deepEqual(outside(backend, [
    'backend/src/main/java/lk/vatmatch/imports/purchases/Reader.java', 'backend/src/test/java/lk/vatmatch/imports/ReaderTest.java', 'docs/learn/imports.md',
    'docs/plan/tasks.json', 'backend/src/main/resources/application.yaml', 'backend/src/test/java/lk/vatmatch/support/Database.java',
  ]), []);
  assert.deepEqual(outside(backend, ['backend/pom.xml', 'backend/src/main/java/lk/vatmatch/importsX/A.java']), ['backend/pom.xml', 'backend/src/main/java/lk/vatmatch/importsX/A.java']);
  assert.deepEqual(outside({ files: ['Dockerfile'] }, ['Dockerfile', 'backend/src/main/resources/application.yaml']), ['backend/src/main/resources/application.yaml']);
  assert.ok(fits('backend/src/main/java/lk/vatmatch/matching/a/B.java', 'backend/src/*/java/lk/vatmatch/matching/**'));
  assert.ok(!fits('backend/src/main/other/java/lk/vatmatch/matching/B.java', 'backend/src/*/java/lk/vatmatch/matching/**'));
});

test('another person as the author of the merge is noticed', () => {
  // The last test, because the stop leaves the merged branch and its folder behind.
  const engineer = agent('engineer');
  const repaired = JSON.parse(readFileSync(path.join(engineer, 'docs/plan/tasks.json'), 'utf8'));
  repaired.checks.docs.run = 'node -e 0';
  write('docs/plan/tasks.json', JSON.stringify(repaired, null, 2), engineer);
  commit('Repair the check', engineer);
  passes(at(engineer, 'verify', 'VM-05'));
  passes(at(engineer, 'review', 'VM-05', 'pass', review));
  passes(task('pr', 'VM-05', description));
  github({ mergeAuthor: { login: 'someone' } });
  assert.match(task('merge', 'VM-05').text, /STOP, and tell Gayashan[\s\S]*GitHub shows someone as the author of the merge/);
  github({ mergeAuthor: null });
});
