#!/usr/bin/env node
// Checks who commits and what the messages say. The rules are in docs/delivery.md.
//   message <file>        the commit-msg hook
//   push                  the pre-push hook, which sends the refs on standard input
//   range <from>..<to>    the commits in a range
//   text <file>           a review comment or a merge message
//   pull-request          in GitHub Actions: the commits, the title and the description
import { readFileSync } from 'node:fs';
import { commitProblems, git, messageProblems, owner, pullRequestProblems, stdin, textProblems, tryGit } from './lib/git.mjs';

const [command, argument] = process.argv.slice(2);
const NONE = /^0+$/;

const commands = {
  message() {
    const text = readFileSync(argument, 'utf8').replace(/\r/g, '').split(/^# -+ >8 -+$/m)[0]
      .split('\n').filter((line) => !line.startsWith('#')).join('\n').trim();
    const person = owner();
    const current = [['author', 'GIT_AUTHOR_IDENT'], ['committer', 'GIT_COMMITTER_IDENT']];
    const who = current.filter(([, name]) => !git('var', name).startsWith(`${person.name} <${person.email}>`));
    const onMain = git('branch', '--show-current') === 'main' ? ['Work goes on the branch of a task. Run: node scripts/task.mjs start VM-xx'] : [];
    return [...onMain, ...messageProblems(text), ...who.map(([role]) => `The ${role} would not be ${person.name} <${person.email}>`)];
  },
  push() {
    return stdin().split('\n').filter(Boolean).flatMap((line) => {
      const [, local, remoteRef, remote] = line.split(' ');
      if (remoteRef === 'refs/heads/main') return ['main only changes through a pull request'];
      if (NONE.test(local)) return [];
      if (!NONE.test(remote) && tryGit('merge-base', '--is-ancestor', remote, local) === null) {
        return [`${remoteRef} has commits that this push would remove. Fetch and merge them, never force`];
      }
      const type = git('cat-file', '-t', local);
      const tag = type === 'tag' ? textProblems(git('cat-file', '-p', local)) : [];
      return [...tag, ...commitProblems([local, '--not', '--remotes=origin'])];
    });
  },
  range: () => commitProblems(argument),
  text: () => textProblems(readFileSync(argument, 'utf8')),
  'pull-request'() {
    const { pull_request: request } = JSON.parse(readFileSync(process.env.GITHUB_EVENT_PATH, 'utf8'));
    return [...pullRequestProblems(request.title, request.body ?? ''), ...commitProblems(`${request.base.sha}..${request.head.sha}`)];
  },
};

if (!commands[command]) {
  console.error('Use: check-git.mjs message <file> | push | range <from>..<to> | text <file> | pull-request');
  process.exit(2);
}
const problems = commands[command]();
if (problems.length) {
  console.error(`Not allowed by docs/delivery.md:\n${problems.map((problem) => `- ${problem}`).join('\n')}`);
  process.exit(1);
}
