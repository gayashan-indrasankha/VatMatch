// What the workflows promise, read from the files, because a workflow cannot be run on this PC.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';

const read = (path) => readFileSync(new URL(`../${path}`, import.meta.url), 'utf8');

// The files of deploy/ that a release needs, written out on purpose: a new one must be a decision made in this file.
// A release is release.sh, what it starts (config.mjs, smoke.mjs, lib.sh, environments.json) and check-image.mjs of Publish.
const USED = ['check-image.mjs', 'config.mjs', 'environments.json', 'lib.sh', 'release.sh', 'smoke.mjs'];
// Only the production release uses guard.mjs, which starts by hand. A change of it alone would build an image and release it
// to staging, which does not run it.
const PRODUCTION_ONLY = ['guard.mjs'];

// Names of deploy/ files that release.sh, lib.sh, config.mjs, smoke.mjs and check-image.mjs point to.
function named() {
  const all = readdirSync(new URL('./', import.meta.url)).filter((f) => !/\.test\.mjs$/.test(f));
  const found = new Set();
  for (const file of USED.filter((f) => f !== 'environments.json')) {
    for (const m of read(`deploy/${file}`).matchAll(/(?:deploy\/|\$0"\)\/|\.\/|'\.\/)([A-Za-z0-9._-]+\.(?:sh|mjs|json))/g)) if (all.includes(m[1])) found.add(m[1]);
  }
  return [...found].sort();
}

function pathsOfPublish() {
  const block = read('.github/workflows/publish.yml').match(/push:\n\s+branches: \[main\]\n\s+paths:\n((?:\s+- .+\n)+)/);
  assert.ok(block, 'the push paths of publish.yml were not found');
  return block[1].split('\n').map((l) => l.replace(/^\s+- /, '').trim()).filter(Boolean);
}

test('a change of a file in deploy/ that a release uses starts Publish, so it reaches staging by itself', () => {
  const paths = pathsOfPublish();
  const missing = USED.map((f) => `deploy/${f}`).filter((f) => !paths.includes(f));
  assert.deepEqual(missing, []);
});

test('release.sh and its helpers name no file of deploy/ that is missing from the list above', () => {
  assert.deepEqual(named().filter((f) => !USED.includes(f) && !PRODUCTION_ONLY.includes(f)), []);
});

test('a change of a file that only production uses does not start Publish', () => {
  const paths = pathsOfPublish();
  assert.deepEqual(PRODUCTION_ONLY.filter((f) => paths.includes(`deploy/${f}`)), []);
});
