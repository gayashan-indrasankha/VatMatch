#!/usr/bin/env node
// Checks that this PC can build VatMatch and that commits will carry the right name.
//   node scripts/preflight.mjs           only looks
//   node scripts/preflight.mjs --setup   also switches on the Git checks and sets the name for this repository
import { existsSync, readFileSync, statfsSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { git, owner, run, tryGit } from './lib/git.mjs';
import { root } from './lib/plan.mjs';

const top = root();
const person = owner();
if (process.argv.includes('--setup')) {
  git('config', 'core.hooksPath', '.githooks');
  git('config', 'user.name', person.name);
  git('config', 'user.email', person.email);
  git('config', 'fetch.prune', 'true');
  git('config', 'pull.ff', 'only');
}

const attempt = (work) => { try { return work(); } catch { return null; } };
const version = (program, args, shell = false) => attempt(() => {
  const text = run(program, args, { stdio: ['ignore', 'pipe', 'pipe'], shell, timeout: 20000 });
  return /(\d+)\.(\d+)(?:\.(\d+))?/.exec(text)?.slice(0, 4).map((part, i) => (i ? Number(part ?? 0) : part));
});
const atLeast = (found, ...wanted) => {
  if (!found) return false;
  const [, ...parts] = found;
  for (let i = 0; i < wanted.length; i += 1) if (parts[i] !== wanted[i]) return parts[i] > wanted[i];
  return true;
};
const gb = (bytes) => Math.round(bytes / 2 ** 30 * 10) / 10;
const free = (folder) => attempt(() => { const disk = statfsSync(folder); return gb(disk.bavail * disk.bsize); });
const java = attempt(() => /^\w+ (\d+)/.exec(run('java', ['--version']))?.[1]);
const login = attempt(() => JSON.parse(run('gh', ['api', 'user'])).login);
const remote = tryGit('remote', 'get-url', 'origin') ?? '';
const repositoryOwner = /github\.com[/:]([^/]+)\//.exec(remote)?.[1];
const attribution = (file) => attempt(() => JSON.parse(readFileSync(file, 'utf8')).attribution);
const off = (value) => value === false || (value?.commit === '' && value?.pr === '' && value?.sessionUrl === false);
const memory = gb(os.freemem());
// Claude Code may write the folder of the hooks as a full path to the main folder when it makes a worktree.
// So the hooks of this folder and those of the main folder both count.
const hooks = tryGit('config', 'core.hooksPath');
const folder = (value) => { const full = path.resolve(top, value); return process.platform === 'win32' ? full.toLowerCase() : full; };
console.log('This can take a few minutes, because it also tests the scripts and hooks ...');

/** [what, is it fine, what was found, how to fix it, only a warning] */
const claude = version('claude', ['--version'], process.platform === 'win32');
const gitVersion = version('git', ['--version']);
const named = ['GIT_AUTHOR_IDENT', 'GIT_COMMITTER_IDENT'].every((name) => tryGit('var', name)?.startsWith(`${person.name} <${person.email}>`));
const setup = 'node scripts/preflight.mjs --setup';
const lines = [
  ['Node 22 or newer', Number(process.versions.node.split('.')[0]) >= 22, process.versions.node, 'install Node 24'],
  ['Java 21', java === '21', java ?? 'not found', 'install Temurin 21'],
  ['Git 2.40 or newer', atLeast(gitVersion, 2, 40), gitVersion?.[0] ?? 'not found', 'update Git'],
  ['Claude Code 2.1.295 or newer', atLeast(claude, 2, 1, 295), claude?.[0] ?? 'not found', 'claude update'],
  ['Docker is running', !!attempt(() => run('docker', ['info', '--format', '{{.ServerVersion}}'], { timeout: 20000 })), '', 'start Docker Desktop'],
  ['gh is signed in as the owner of the repository', !!login && login.toLowerCase() === repositoryOwner?.toLowerCase(), login ?? 'not signed in', 'gh auth login'],
  ['Commits get the name of the first commit', named, tryGit('var', 'GIT_AUTHOR_IDENT')?.replace(/ \d+ [+-]\d+$/, '') ?? 'no name', setup],
  ['The Git checks are on', !!hooks && [folder('.githooks'), folder(path.join(path.resolve(top, git('rev-parse', '--git-common-dir')), '..', '.githooks'))].includes(folder(hooks)), hooks ?? 'off', setup],
  ['The scripts and hooks work on this computer', !!attempt(() => run(process.execPath, ['--test', 'scripts/**/*.test.mjs'], { cwd: top, timeout: 600000 })), '', 'node --test "scripts/**/*.test.mjs" shows what fails'],
  ['This project adds no signature to commits', off(attribution(path.join(top, '.claude/settings.json'))), '', 'restore .claude/settings.json'],
  ['Your own settings add none either', off(attribution(path.join(os.homedir(), '.claude/settings.json'))), '', 'optional, for your other projects', true],
  ['main is the same as on GitHub', tryGit('rev-parse', 'main') === tryGit('rev-parse', 'origin/main'), '', 'git fetch origin, then git merge --ff-only origin/main', true],
  ['4 GB of memory is free', memory >= 4, `${memory} GB`, 'close other programs', true],
  ['20 GB is free for the repository and Docker', (free(top) ?? 0) >= 20, `${free(top)} GB`, 'free some space'],
  ['8 GB is free on the system disk', (free(os.homedir()) ?? 0) >= 8, `${free(os.homedir())} GB`, 'free some space, and move the data of Docker to D:'],
];
if (process.platform === 'win32') {
  const config = path.join(os.homedir(), '.wslconfig');
  lines.push(['Docker has a memory limit', existsSync(config) && /^\s*memory\s*=/m.test(readFileSync(config, 'utf8')), '', 'see Day 0 in docs/plan/roadmap.md', true]);
}
for (const [what, fine, found, fix, warning] of lines) {
  console.log(`${fine ? 'ok     ' : warning ? 'warning' : 'FAILED '}  ${what}${found ? ` (${found})` : ''}${fine ? '' : `. To fix: ${fix}`}`);
}
const failed = lines.filter(([, fine, , , warning]) => !fine && !warning).length;
console.log(failed ? `${failed} to fix before starting` : 'This PC is ready');
process.exitCode = failed ? 1 : 0;
