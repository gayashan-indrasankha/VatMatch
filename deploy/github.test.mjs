// The settings of GitHub that VM-34 applies, and the daily check. They are read from the files, because applying them is a step
// of Gayashan. A required check is named after a job: a name that no job has would leave every pull request waiting, and a
// job that is not listed would not hold a merge back.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';

const read = (path) => readFileSync(new URL(`../${path}`, import.meta.url), 'utf8').replace(/\r/g, '');
const json = (name) => JSON.parse(read(`deploy/${name}`));
const rule = (type) => json('main-ruleset.json').rules.find((r) => r.type === type);

test('main requires exactly the jobs of checks.yml, by their names', () => {
  const jobs = read('.github/workflows/checks.yml').split('\njobs:\n')[1];
  const names = [...jobs.matchAll(/^ {4}name: (.+)$/gm)].map((m) => m[1].trim());
  const required = rule('required_status_checks').parameters.required_status_checks.map((c) => c.context);
  assert.equal(names.length, [...jobs.matchAll(/^ {2}[\w-]+:$/gm)].length, 'every job has a name');
  assert.deepEqual([...required].sort(), [...names].sort());
});

test('main asks for a pull request and no approval, refuses a forced push and deletion, and nobody may bypass it', () => {
  assert.equal(rule('pull_request').parameters.required_approving_review_count, 0);
  assert.ok(rule('non_fast_forward') && rule('deletion'));
  assert.equal(json('main-ruleset.json').enforcement, 'active');
  assert.deepEqual(json('main-ruleset.json').bypass_actors, []);
});

test('production waits for a reviewer, who may approve their own run, and takes only chosen branches', () => {
  const e = json('production-environment.json');
  assert.equal(e.reviewers.length, 1);
  assert.equal(e.prevent_self_review, false);
  assert.deepEqual(e.deployment_branch_policy, { protected_branches: false, custom_branch_policies: true });
});

test('only the job that names the environment production gets its client id, and the staging job names none', () => {
  const job = (file, name) => read(`.github/workflows/${file}`).split(`\n  ${name}:\n`)[1].split(/\n {2}\S/)[0];
  assert.match(job('release.yml', 'production'), /^ {4}environment: production$/m);
  assert.doesNotMatch(job('publish.yml', 'staging'), /^ {4}environment:/m);
});

test('every action of every workflow is pinned to a commit', () => {
  const folder = '.github/workflows';
  for (const file of readdirSync(new URL(`../${folder}`, import.meta.url))) {
    for (const [, use] of read(`${folder}/${file}`).matchAll(/uses: (\S+)/g)) assert.match(use, /@[0-9a-f]{40}$/, `${file}: ${use}`);
  }
});

test('the daily check runs on a schedule, checks production, and can only read', () => {
  const watch = read('.github/workflows/watch.yml');
  assert.match(watch, /^ {2}schedule:\n(?: {4}#.*\n)* {4}- cron: '\d+ \d+ \* \* \*'$/m);
  assert.match(watch, /run: node deploy\/smoke\.mjs production /);
  assert.match(watch, /^permissions:\n {2}contents: read\n\n/m);
  assert.equal([...watch.matchAll(/permissions:/g)].length, 1);
  assert.doesNotMatch(watch, /secrets\.|vars\.|id-token/);
});
