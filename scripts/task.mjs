#!/usr/bin/env node
// Runs the plan. Without arguments it shows where the project stands. All commands are in docs/plan/team.md.
import { spawnSync } from 'node:child_process';
import { appendFileSync, existsSync, readFileSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { commitProblems, complaint, git, pullRequestProblems, run, section, stdin, textProblems, tryGit } from './lib/git.mjs';
import {
  branches, branchOf, doneTasks, evidenceFile, loadPlan, missingTests, nextGate, outside, passedGates, pathsOf, PLAN_FILES, readEvidence,
  readReports, renderLog, renderPlan, root, startable, stateOf, writeEvidence,
} from './lib/plan.mjs';

const [command = 'status', id, ...rest] = process.argv.slice(2);
const top = root();
const plan = readPlan();
const done = doneTasks();
const open = branches();
const passed = passedGates();
const lines = (text) => text.split('\n').filter(Boolean);
const same = (a, b) => path.resolve(a) === path.resolve(b);

// A new task is first written down on its own branch, so this folder may not know it yet.
for (const [name, [branch]] of open) {
  if (plan.tasks.some((t) => t.id === name)) continue;
  const there = JSON.parse(tryGit('show', `${branch}:docs/plan/tasks.json`) ?? '{"tasks":[]}').tasks.find((t) => t.id === name);
  if (there) plan.tasks.push(there);
}

/** GitHub's command line program. The tests put a stand-in in its place. */
const gh = (...args) => (process.env.VATMATCH_GH ? run(process.execPath, [process.env.VATMATCH_GH, ...args]) : run('gh', args));
const api = (route, ...args) => JSON.parse(gh('api', `repos/{owner}/{repo}/${route}`, ...args));

function stop(...text) {
  console.error(text.flat().join('\n'));
  process.exit(1);
}
function readPlan() {
  try { return loadPlan(top); } catch (error) {
    return stop(`docs/plan/tasks.json cannot be read: ${error.message}`, 'If main was just merged into this branch, the lead solves the conflict there and then runs: node scripts/task.mjs render');
  }
}
/** A session on the web reaches GitHub through an app, and GitHub shows the badge of that app. */
function onlyOnThePc() {
  if (process.env.CLAUDE_CODE_REMOTE === 'true') stop('This is only done on Gayashan\'s PC (docs/delivery.md). From the web, push the branch and stop');
}
function task(wanted = id) {
  return plan.tasks.find((t) => t.id === wanted) ?? stop(`There is no task ${wanted ?? '(none given)'}`);
}
/** The text of a file, or of standard input for "-". Refuses anything that must not appear on GitHub. */
function text(file, usage) {
  if (!file) stop(`Use: ${usage}`);
  const content = (file === '-' ? stdin() : readFileSync(file, 'utf8')).replace(/\r/g, '').trim();
  const problems = textProblems(content);
  if (!content) problems.push('The text is empty');
  if (problems.length) stop(problems);
  return content;
}
/** Saves a text next to .git and returns its path, for tools that only read files. */
function save(name, content) {
  writeFileSync(evidenceFile(name), `${content}\n`);
  return evidenceFile(name);
}
/** The commit a task's branch points to, in this worktree or on GitHub. */
const headOf = (t) => tryGit('rev-parse', '--verify', '-q', branchOf(t)) ?? tryGit('rev-parse', '--verify', '-q', `origin/${branchOf(t)}`);

/** Every working copy of this repository. The first one is the main folder. */
const worktrees = () => git('worktree', 'list', '--porcelain').split('\n\n').map((entry, index) => {
  const value = (name) => new RegExp(`^${name}(?: (.*))?$`, 'm').exec(entry);
  return { folder: value('worktree')[1], head: value('HEAD')?.[1], branch: value('branch')?.[1].replace('refs/heads/', ''), locked: !!value('locked'), main: index === 0 };
});

/** What GitHub Actions says about a commit: [text, is it green]. The jobs that must be there are in the plan, so a missing one is noticed. */
function ci(commit, taskId) {
  if (!commit || !tryGit('ls-tree', '--name-only', commit, '.github/workflows/')) {
    return ['CI is green (there is no workflow yet, see VM-04)', !done.has('VM-04')];
  }
  const jobs = api(`commits/${commit}/check-runs?per_page=100`).check_runs;
  const missing = Object.entries(plan.ci ?? {}).filter(([name, by]) => (by === taskId || done.has(by)) && !jobs.some((j) => j.name === name)).map(([name]) => name);
  const bad = jobs.filter((j) => j.status !== 'completed' || !['success', 'skipped', 'neutral'].includes(j.conclusion)).map((j) => j.name);
  const open_ = [...new Set([...bad, ...missing])];
  return [`CI is green (${open_.length ? `not yet: ${open_.join(', ')}` : `${jobs.length} jobs`})`, jobs.length > 0 && !open_.length];
}

/** Everything that has to be true before a task may be merged. */
function conditions(t) {
  const head = headOf(t);
  const verify = readEvidence(`${t.id}-verify.json`);
  const review = readEvidence(`${t.id}-review.json`);
  return [
    ['The tasks before it are merged', t.after.every((a) => done.has(a))],
    ['The branch is pushed', !!head && tryGit('rev-parse', '--verify', '-q', `origin/${branchOf(t)}`) === head],
    ['The branch has the newest main', !!head && tryGit('merge-base', '--is-ancestor', 'origin/main', head) !== null],
    ['The checks passed on this commit', !!verify?.ok && verify.commit === head],
    ['The review passed on this commit', review?.verdict === 'pass' && review.commit === head],
    ci(head, t.id),
    [`The explanation is written${t.learn ? ` (${t.learn})` : ' (not needed)'}`, !t.learn || (!!head && tryGit('cat-file', '-e', `${head}:${t.learn}`) !== null)],
  ];
}
const show = (list) => list.map(([what, ok]) => `${ok ? 'ok     ' : 'MISSING'}  ${what}`).join('\n');
const line = (t, extra = '') => `  ${t.id} ${t.title.padEnd(48)} ${t.agent.padEnd(18)} ${extra}`.trimEnd();

const commands = {
  status() {
    const by = (state) => plan.tasks.filter((t) => stateOf(t, plan, done, open) === state);
    const gate = nextGate(plan, passed);
    const needed = plan.tasks.filter((t) => !t.optional);
    const proof = (t) => {
      const head = headOf(t);
      const at = (kind, good) => {
        const e = readEvidence(`${t.id}-${kind}.json`);
        return !e ? `no ${kind}` : e.commit !== head ? `${kind} is out of date` : good(e) ? `${kind} passed` : `${kind} FAILED`;
      };
      return `${at('verify', (e) => e.ok)}, ${at('review', (e) => e.verdict === 'pass')}`;
    };
    console.log(`VatMatch: ${needed.filter((t) => done.has(t.id)).length} of ${needed.length} tasks are merged. Gates passed: ${passed.join(', ') || 'none'}. Next gate: ${gate ? `${gate.id}, ${gate.title}` : 'none'}.`);
    if (by('running').length) console.log(`Running\n${by('running').map((t) => line(t, proof(t))).join('\n')}`);
    const next = startable(plan, done, open, passed);
    if (next.length) console.log(`Can start now\n${next.map((t) => line(t, `size ${t.size}${t.alone ? ', runs alone' : ''}${t.approval ? `, needs a yes: ${t.approval}` : ''}`)).join('\n')}`);
    if (gate && needed.filter((t) => t.day <= gate.day).every((t) => done.has(t.id))) console.log(`Every task before ${gate.id} is merged. Run: node scripts/task.mjs gate ${gate.id}`);
    if (existsSync(evidenceFile('notes.md'))) console.log(`Last notes\n${readFileSync(evidenceFile('notes.md'), 'utf8').trim().split('\n').slice(-4).join('\n')}`);
    if (!tryGit('config', 'core.hooksPath')) console.log('The Git checks are off. Run: node scripts/preflight.mjs --setup');
  },

  show() {
    const t = task();
    console.log([
      `${t.id} ${t.title}   (${t.agent}, size ${t.size}, day ${t.day}, ${stateOf(t, plan, done, open)})`,
      `Deliver:  ${t.deliver}`, `Branch:   ${branchOf(t)}`, `Change:   ${pathsOf(t).join(', ')}`,
      `Read:     ${t.read.join(', ')}`, `Covers:   ${t.covers.join(', ') || '-'}`,
      `After:    ${t.after.map((a) => `${a} ${done.has(a) ? '(merged)' : '(NOT merged)'}`).join(', ') || '-'}`,
      ...(t.learn ? [`Explain:  ${t.learn}`] : []), ...(t.approval ? [`Needs a yes from Gayashan: ${t.approval}`] : []),
      ...(t.alone ? ['Runs alone, because other work on the PC would change the result'] : []),
      'Accepted when:', ...t.accept.map((a) => `- ${a}`),
      ...(t.tests.length ? [`Tests that must run: ${t.tests.join(', ')}`] : []),
      `Checks: ${t.verify.map((v) => `${v} (${plan.checks[v].run})`).join(', ')}`,
    ].join('\n'));
  },

  /** Creates the branch of a task, or continues it, also when an earlier agent still has it open somewhere else. */
  start() {
    const t = task();
    const branch = branchOf(t);
    const changed = lines(git('status', '--porcelain')).map((l) => l.slice(3));
    if (changed.some((file) => !PLAN_FILES.includes(file))) stop('There are uncommitted changes here. Commit them first', changed);
    tryGit('fetch', '--prune', 'origin');
    const merged = doneTasks();
    if (merged.has(t.id)) stop(`${t.id} is already merged. More work on it is a new task with the next free number`);
    const taken = (branches().get(t.id) ?? []).map((name) => name.replace(/^origin\//, '')).find((name) => name !== branch);
    if (taken) stop(`The number ${t.id} already belongs to ${taken}. Give this task the next free number`);
    const waiting = t.after.filter((a) => !merged.has(a));
    if (waiting.length) stop(`${t.id} waits for ${waiting.join(', ')}`);

    const other = worktrees().find((w) => w.branch === branch && !same(w.folder, top));
    if (other && !existsSync(other.folder)) {
      tryGit('worktree', 'unlock', other.folder);
      git('worktree', 'prune');
    } else if (other) {
      if (tryGit('-C', other.folder, 'switch', ...(other.main ? ['main'] : ['--detach'])) === null) stop(`${branch} is open in ${other.folder}, and Git cannot leave it there. Look at that folder first`);
      const unsaved = tryGit('-C', other.folder, 'status', '--porcelain');
      console.log(`Took the branch over from ${other.folder}${unsaved ? `. Unsaved files are still there:\n${unsaved}` : ''}`);
    }
    const fresh = !headOf(t);
    const problem = complaint('switch', ...(fresh ? ['--no-track', '-c', branch, 'origin/main'] : [branch]));
    if (problem) {
      stop(`Git cannot switch to ${branch}:`, problem, changed.length ? 'If the changed task list does not fit there, put it aside with "git stash", update main, and bring it back' : []);
    }
    console.log(`${fresh ? 'Started' : 'Continuing'} ${branch}`);
    if (changed.length) console.log(`The changed task list came along. Commit it first${t.agent === 'lead' ? '' : ', then run "git switch main" and give the task to its agent'}`);
    if (!fresh && tryGit('merge-base', '--is-ancestor', 'origin/main', 'HEAD') === null && tryGit('merge', 'origin/main', '-m', `Merge main into ${t.id}`) === null) {
      const files = lines(git('diff', '--name-only', '--diff-filter=U'));
      stop('The newest main does not fit without help. Solve the conflicts in these files and commit:', files,
        files.some((file) => PLAN_FILES.includes(file)) ? 'The task list belongs to the lead. An agent stops here and reports it' : []);
    }
  },

  verify() {
    const t = task();
    const commit = git('rev-parse', 'HEAD');
    if (commit !== headOf(t)) stop(`This is not the newest commit of ${branchOf(t)}. Run: node scripts/task.mjs start ${t.id}`);
    if (git('status', '--porcelain')) stop('There are uncommitted changes. Only a commit can be checked');
    const started = Date.now();
    const reports = [];
    // Some checks run for every task, from the one on that creates them.
    const always = Object.keys(plan.checks).filter((name) => plan.checks[name].from === t.id || done.has(plan.checks[name].from));
    const checks = [...new Set([...t.verify, ...always])].map((name) => {
      const { dir, run: line_, reports: folders = [] } = plan.checks[name];
      const from = Date.now();
      const result = spawnSync(line_.replace(/^mvnw/, process.platform === 'win32' ? '.\\mvnw.cmd' : './mvnw'), {
        cwd: path.join(top, dir), shell: true, encoding: 'utf8', maxBuffer: 256 * 1024 * 1024,
      });
      const output = `${result.stdout}${result.stderr}`;
      const log = evidenceFile(`${t.id}-${name}.log`);
      writeFileSync(log, output);
      reports.push(...folders.map((f) => path.join(top, dir, f)));
      const ok = result.status === 0;
      const seconds = Math.round((Date.now() - from) / 1000);
      console.log(`${ok ? 'ok    ' : 'FAILED'}  ${name} (${seconds} s)${ok ? '' : `, whole output in ${log}\n${output.trimEnd().split('\n').slice(-40).join('\n')}`}`);
      return { name, ok, seconds };
    });
    const missing = missingTests(t.tests, readReports([...new Set(reports)], started));
    if (!missing.length && t.tests.length) console.log(`ok      ran ${t.tests.join(', ')}`);
    const problems = [
      ...missing,
      ...outside(t, lines(git('diff', '--name-only', '--no-renames', 'origin/main...HEAD'))).map((file) => `${file} is not a file of this task. Undo that change, or tell the lead why it is needed`),
      ...commitProblems('origin/main..HEAD'),
    ];
    if (git('rev-parse', 'HEAD') !== commit || git('status', '--porcelain')) problems.push('Files changed while the checks ran, so the result says nothing about this commit');
    problems.forEach((problem) => console.log(`FAILED  ${problem}`));
    const ok = checks.every((c) => c.ok) && !problems.length;
    const failed = ok ? 0 : (readEvidence(`${t.id}-verify.json`)?.failed ?? 0) + 1;
    writeEvidence(`${t.id}-verify.json`, { task: t.id, commit, at: new Date().toISOString(), ok, failed, checks, problems });
    console.log(`${t.id} ${ok ? 'passed' : 'did not pass'} at ${commit.slice(0, 7)}`);
    if (failed >= 3) console.log(`Failed ${failed} times in a row. Stop here and report what you tried to the lead`);
    process.exitCode = ok ? 0 : 1;
  },

  review() {
    const t = task();
    const [verdict, file] = rest;
    if (!['pass', 'changes'].includes(verdict)) stop('Use: review <task> pass|changes <file with the report, or ->');
    const report = text(file, 'review <task> pass|changes <file with the report, or ->');
    const commit = git('rev-parse', 'HEAD');
    if (commit !== headOf(t)) stop(`You are at ${commit.slice(0, 7)}, but ${branchOf(t)} is at ${headOf(t)?.slice(0, 7)}. Review the newest commit`);
    if (git('status', '--porcelain')) stop('Something is changed here. Put it back with "git restore <file>", so that the report is about the commit');
    save(`${t.id}-review.md`, report);
    writeEvidence(`${t.id}-review.json`, { task: t.id, commit, at: new Date().toISOString(), verdict });
    console.log(`Review of ${t.id} at ${commit.slice(0, 7)}: ${verdict}`);
  },

  ready() {
    tryGit('fetch', '--prune', 'origin');
    const list = conditions(task());
    console.log(show(list));
    process.exitCode = list.every(([, ok]) => ok) ? 0 : 1;
  },

  /** Pushes the branch, and opens the pull request if there is none yet. */
  pr() {
    onlyOnThePc();
    const t = task();
    const branch = branchOf(t);
    const title = `${t.title} (${t.id})`;
    git('fetch', '--prune', 'origin');
    const owner = JSON.parse(gh('api', 'repos/{owner}/{repo}')).owner.login;
    const login = JSON.parse(gh('api', 'user')).login;
    const open_ = JSON.parse(gh('pr', 'list', '--head', branch, '--state', 'open', '--json', 'number'))[0];
    const body = open_ ? null : text(rest[0], 'pr <task> <file with the description, or ->');
    const problems = [...commitProblems(`origin/main..${headOf(t) ?? stop(`${t.id} has no branch`)}`), ...(open_ ? [] : pullRequestProblems(title, body))];
    if (login !== owner) problems.push(`gh is signed in as ${login}, not ${owner}`);
    if (problems.length) stop(problems);
    git('push', '-u', 'origin', `${branch}:${branch}`);
    const number = open_?.number ?? gh('pr', 'create', '--base', 'main', '--head', branch, '--title', title, '--body-file', save(`${t.id}-pr.md`, body)).split('/').at(-1);
    console.log(open_ ? `Pushed to pull request ${number}` : `Opened pull request ${number}`);
    who(number, login);
  },

  /** Posts the reviewer's report, or another text, on the pull request. */
  comment() {
    onlyOnThePc();
    const t = task();
    const report = rest[0] ? text(rest[0]) : text(evidenceFile(`${t.id}-review.md`));
    console.log(gh('pr', 'comment', branchOf(t), '--body-file', save(`${t.id}-comment.md`, report)));
  },

  merge() {
    onlyOnThePc();
    const t = task();
    const branch = branchOf(t);
    git('fetch', '--prune', 'origin');
    const list = conditions(t);
    if (!list.every(([, ok]) => ok)) stop(`${t.id} is not ready`, show(list));
    const head = headOf(t);
    const [request] = JSON.parse(gh('pr', 'list', '--head', branch, '--state', 'open', '--json', 'number,body,title'));
    if (!request) stop(`${t.id} has no open pull request`);
    const subject = `Merge ${t.id}: ${t.title} (#${request.number})`;
    const body = `${rest[0] ? text(rest[0]) : section(request.body.replace(/\r/g, ''), 'What changed')}\n\nTask: ${t.id}`;
    const problems = [...pullRequestProblems(request.title, request.body), ...textProblems(`${subject}\n${body}`)];
    if (problems.length) stop(problems);
    gh('pr', 'merge', String(request.number), '--merge', '--match-head-commit', head, '--subject', subject, '--body', body);
    git('fetch', '--prune', 'origin');
    console.log(`Merged ${t.id}: ${subject}`);
    who(request.number, JSON.parse(gh('api', 'user')).login);
    tidy(branch);
  },

  gate() {
    const gate = plan.gates.find((g) => g.id === id) ?? stop(`There is no gate ${id ?? '(none given)'}`);
    tryGit('fetch', '--prune', 'origin');
    // The newest merge has the same files as the branch that CI checked, if that branch contained the newest main.
    const [, , checked] = git('rev-list', '--parents', '-n', '1', 'origin/main').split(' ');
    const equal = !!checked && git('rev-parse', 'origin/main^{tree}') === git('rev-parse', `${checked}^{tree}`);
    const list = [
      ...plan.tasks.filter((t) => t.day <= gate.day && !t.optional).map((t) => [`${t.id} ${t.title}`, done.has(t.id)]),
      ['main has exactly the files of the last checked branch', equal], ci(checked),
    ];
    const complete = list.every(([, ok]) => ok);
    if (rest[0] !== '--record') {
      console.log(`${gate.id}: ${gate.title}. ${gate.decides} decides\n${show(list)}\nWhat else has to be true is in docs/plan/roadmap.md#gates`);
      process.exitCode = complete ? 0 : 1;
      return;
    }
    onlyOnThePc();
    if (!complete) stop(`${gate.id} is not complete`, show(list.filter(([, ok]) => !ok)));
    const proof = text(rest[1], 'gate <gate> --record <file with what was proven and decided, or ->');
    git('tag', '-a', `gate/${gate.id}`, 'origin/main', '-m', `${gate.id}: ${gate.title}`, '-m', proof);
    git('push', 'origin', `gate/${gate.id}`);
    console.log(`${gate.id} is recorded at ${git('rev-parse', '--short', 'origin/main')}`);
  },

  /** What a later session should know and Git does not, such as "waiting for Gayashan's answer about the region". */
  note() {
    const words = [id, ...rest].filter(Boolean).join(' ');
    if (!words) stop('Use: note <one sentence>');
    appendFileSync(evidenceFile('notes.md'), `- ${new Date().toISOString().slice(0, 16).replace('T', ' ')} UTC: ${words}\n`);
  },

  /** The story of the project so far, from Git. With --write it replaces docs/status/log.md. */
  log() {
    const content = renderLog(plan, passed, done);
    if (id !== '--write') return console.log(content);
    writeFileSync(path.join(top, 'docs/status/log.md'), content);
    return console.log('Wrote docs/status/log.md');
  },

  render() {
    writeFileSync(path.join(top, 'docs/plan/tasks.md'), renderPlan(loadPlan(top)));
    console.log('Wrote docs/plan/tasks.md');
  },
};

/** After a merge: follows main, and removes the branch and every working copy that nobody needs any more. */
function tidy(branch) {
  const own = worktrees().find((w) => w.branch === branch && !w.main && !same(w.folder, top));
  if (own) {
    tryGit('worktree', 'unlock', own.folder);
    if (tryGit('worktree', 'remove', own.folder) === null) console.log(`Not removed, because it has unsaved files or is in use: ${own.folder}`);
  }
  // Claude Code locks the working copy of an agent that runs for the first time, and Git keeps one with unsaved files.
  // An agent that continues a task may have neither, so the folder of a task that is not merged stays as well.
  const merged = doneTasks();
  for (const w of worktrees()) {
    const owner = /\/(VM-\d+)-/.exec(w.branch ?? '')?.[1];
    const old = !w.main && !w.locked && !same(w.folder, top) && w.folder.includes('.claude/worktrees/') && (!owner || merged.has(owner));
    if (old && tryGit('merge-base', '--is-ancestor', w.head, 'origin/main') !== null) tryGit('worktree', 'remove', w.folder);
  }
  if (git('branch', '--show-current') === branch) tryGit('switch', 'main');
  if (git('branch', '--show-current') === 'main' && tryGit('merge', '--ff-only', 'origin/main') === null) {
    console.log('This folder could not follow main. Commit or put aside what is changed here, then run: git merge --ff-only origin/main');
  }
  tryGit('branch', '-d', branch);
  tryGit('push', 'origin', '--delete', branch);
  for (const left of lines(tryGit('branch', '--merged', 'origin/main', '--format=%(refname:short)', '--list', 'worktree-*') ?? '')) tryGit('branch', '-d', left);
}

/** Reads a pull request back from GitHub and stops if anybody but the owner appears. */
function who(number, login) {
  const issue = api(`issues/${number}`);
  const commits = api(`pulls/${number}/commits?per_page=100`);
  const problems = [];
  if (issue.user.login !== login) problems.push(`GitHub shows ${issue.user.login} as the author of the pull request`);
  if (issue.performed_via_github_app) problems.push(`GitHub shows the app ${issue.performed_via_github_app.name}`);
  for (const c of commits) {
    for (const role of ['author', 'committer']) {
      if (c[role]?.login !== login) problems.push(`${c.sha.slice(0, 7)}: GitHub shows ${c[role]?.login ?? 'nobody'} as ${role}`);
    }
  }
  if (issue.state === 'closed') {
    const merged = api(`commits/${issue.pull_request.merged_at ? api(`pulls/${number}`).merge_commit_sha : 'main'}`);
    if (merged.author?.login !== login) problems.push(`GitHub shows ${merged.author?.login ?? 'nobody'} as the author of the merge`);
    problems.push(...textProblems(merged.commit.message));
  }
  if (problems.length) stop('STOP, and tell Gayashan. Do not try to hide it:', problems);
  console.log(`GitHub shows only ${login} on pull request ${number} and its ${commits.length} commits`);
}

(commands[command] ?? (() => stop(`Commands: ${Object.keys(commands).join(', ')}`)))();
