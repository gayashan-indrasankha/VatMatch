import assert from 'node:assert/strict';
import test from 'node:test';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { branchTask, finishedTasks, namedIn, problems } from '../check-tests.mjs';

const plan = { tasks: [
  { id: 'VM-03', covers: ['R19', 'R20'] },
  { id: 'VM-04', covers: ['Q4', 'Q7'] },
  { id: 'VM-10', covers: ['R3', 'T1', 'Q1'] },
] };

test('a JUnit tag and a title in brackets both name a number', () => {
  assert.deepEqual([...namedIn('A.java', '@Tag("R13")\n@Tag("T16") void x() {}')], ['R13', 'T16']);
  assert.deepEqual([...namedIn('a.test.tsx', "it('[R20] shows it', () => {})")], ['R20']);
  assert.deepEqual([...namedIn('a.spec.ts', "test('[R10, T4] both', () => {})")], ['R10', 'T4']);
});

test('a number in a comment or an ordinary string is not a tag', () => {
  assert.deepEqual([...namedIn('A.java', '// R13 is covered\nString s = "R13";')], []);
  assert.deepEqual([...namedIn('a.test.ts', "const r = 'R13'; // see [R13x]")], []);
});

test('a merged task whose number has no test fails', () => {
  const found = problems(plan, new Set(['VM-03']), new Set(['R20']));
  assert.equal(found.length, 1);
  assert.match(found[0], /VM-03 covers R19/);
});

test('the task of the branch fails too, and so does a threat', () => {
  const found = problems(plan, new Set(['VM-10']), new Set(['R3']));
  assert.match(found.join('\n'), /VM-10 covers T1/);
});

test('quality goals are never asked for, and tasks that are not finished are not asked', () => {
  assert.deepEqual(problems(plan, new Set(['VM-04', 'VM-10']), new Set(['R3', 'T1'])), []);
  assert.deepEqual(problems(plan, new Set(), new Set()), []);
});

test('the task of the branch comes from the pull request, or from the local branch', () => {
  assert.equal(branchTask({ GITHUB_HEAD_REF: 'build/VM-10-read-xml' }, ''), 'VM-10');
  assert.equal(branchTask({}, 'feature/VM-12-import'), 'VM-12');
  assert.equal(branchTask({ GITHUB_HEAD_REF: '' }, 'main'), undefined);
});

test('the real path: a pull request of task VM-10 is checked, although VM-10 is not merged', () => {
  const ids = finishedTasks(['VM-03'], { GITHUB_HEAD_REF: 'feature/VM-10-read-xml' }, '');
  assert.deepEqual([...ids].sort(), ['VM-03', 'VM-10']);
  assert.match(problems(plan, ids, new Set(['R19', 'R20'])).join('\n'), /VM-10 covers R3/);
  assert.deepEqual([...finishedTasks(['VM-03'], {}, 'main')], ['VM-03']);
});

test('a comment is not a tag', () => {
  assert.deepEqual([...namedIn('A.java', '// @Tag("R1")\n/* @Tag("R2") */\nclass A {}')], []);
  assert.deepEqual([...namedIn('a.test.ts', "// it('[R1] x', () => {})\n/* it('[R2] y', () => {}) */")], []);
  assert.deepEqual([...namedIn('a.test.ts', "it('[R3] see http://x.test', () => {}) // [R4]")], ['R3']);
});

test('a test that is switched off does not count', () => {
  assert.deepEqual([...namedIn('A.java', 'class A {\n @Test\n @Disabled("later")\n @Tag("R1")\n void a() {}\n @Test @Tag("R2")\n void b() {}\n}')], ['R2']);
  assert.deepEqual([...namedIn('A.java', '@Disabled\nclass A {\n @Tag("R1")\n @Test\n void a() {}\n}')], []);
  for (const call of ["it.skip('[R1] x'", "it.todo('[R1] x'", "xit('[R1] x'", "test.skip('[R1] x'", "describe.skip('[R1] x'", "test.fixme('[R1] x'", "it.skip.each([1])('[R1] x'"]) {
    assert.deepEqual([...namedIn('a.test.ts', `${call}, () => {})`)], [], call);
  }
  assert.deepEqual([...namedIn('a.spec.ts', "test('[R1] x', () => {})\nit.skip('[R2] y', () => {})")], ['R1']);
  assert.deepEqual([...namedIn('a.test.tsx', "it.each([['a', 1]])('[R20] shows %s', () => {})")], ['R20']);
});

const top = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const gate = (json, ...needed) => {
  const file = path.join(mkdtempSync(path.join(os.tmpdir(), 'osv-')), 'osv.json');
  writeFileSync(file, JSON.stringify(json));
  const result = spawnSync('node', [path.join(top, '.github/scripts/osv-gate.mjs'), file, ...needed], { encoding: 'utf8' });
  return { ok: result.status === 0, text: `${result.stdout}${result.stderr}` };
};
const scanned = (packages, path_ = '/x/package-lock.json') => ({ results: [{ source: { path: path_ }, packages }] });
const hole = (extra) => ({ package: { name: 'lodash', version: '4.17.15' }, groups: [{ ids: ['A'], ...extra.group }],
  vulnerabilities: [{ id: 'A', affected: [{ ranges: [{ events: [{ introduced: '0' }, { fixed: '4.17.21' }] }] }], ...extra.vulnerability }] });

test('the osv gate fails on a score of 7.0 or more with a fix, and passes below', () => {
  assert.equal(gate(scanned([hole({ group: { max_severity: '7.2' } })]), 'package-lock.json').ok, false);
  assert.equal(gate(scanned([hole({ group: { max_severity: '6.9' } })]), 'package-lock.json').ok, true);
});

test('the osv gate fails on a written level HIGH or CRITICAL when there is no score', () => {
  for (const severity of ['HIGH', 'CRITICAL']) {
    const bad = gate(scanned([hole({ vulnerability: { database_specific: { severity } } })]), 'package-lock.json');
    assert.equal(bad.ok, false, severity);
    assert.match(bad.text, /written HIGH or CRITICAL/);
  }
  assert.equal(gate(scanned([hole({ vulnerability: { database_specific: { severity: 'MODERATE' } } })]), 'package-lock.json').ok, true);
});

test('the osv gate ignores a hole without a fix, but not a file that was not really scanned', () => {
  const noFix = hole({ group: { max_severity: '9.8' } });
  noFix.vulnerabilities[0].affected = [{ ranges: [{ events: [{ introduced: '0' }] }] }];
  assert.equal(gate(scanned([noFix]), 'package-lock.json').ok, true);
  assert.equal(gate({ results: [] }, 'package-lock.json').ok, false);
  assert.equal(gate(scanned([{ package: { name: 'a' } }]), 'package-lock.json').ok, false, 'packages without a version prove nothing');
  assert.equal(gate(scanned([{ package: { name: 'a', version: '1' } }]), 'package-lock.json').ok, true);
});
