import assert from 'node:assert/strict';
import test from 'node:test';
import { namedIn, problems } from '../check-tests.mjs';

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
