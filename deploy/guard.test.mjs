// The production release may start only an image of this repository, whose label names the typed commit, and
// (unless it goes back) which staging runs now. Every refusal is shown a bad case, and the good case passes.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { problemsWith } from './guard.mjs';

const COMMIT = 'a'.repeat(40);
const OTHER = 'b'.repeat(40);
const good = {
  image: `ghcr.io/owner/vatmatch@sha256:${'c'.repeat(64)}`,
  commit: COMMIT,
  repository: 'Owner/VatMatch',
  labelCommit: COMMIT,
  stagingCommit: COMMIT,
  goingBack: false,
};

test('the image that staging runs passes', () => {
  assert.deepEqual(problemsWith(good), []);
});

test('an image of another owner or another name is refused', () => {
  assert.match(problemsWith({ ...good, image: `ghcr.io/someone-else/vatmatch@sha256:${'c'.repeat(64)}` }).join('\n'), /not an image of owner\/vatmatch/);
  assert.match(problemsWith({ ...good, image: `ghcr.io/owner/vatmatch-evil@sha256:${'c'.repeat(64)}` }).join('\n'), /not an image of owner\/vatmatch/);
});

test('an image whose label names another commit than the typed one is refused', () => {
  assert.match(problemsWith({ ...good, labelCommit: OTHER }).join('\n'), /label of the image names/);
});

test('an image that staging does not run is refused', () => {
  assert.match(problemsWith({ ...good, commit: OTHER, labelCommit: OTHER }).join('\n'), /staging runs/);
});

test('going back skips only the staging question', () => {
  assert.deepEqual(problemsWith({ ...good, commit: OTHER, labelCommit: OTHER, goingBack: true }), []);
  assert.match(problemsWith({ ...good, commit: OTHER, labelCommit: OTHER, goingBack: true, repository: 'x/y' }).join('\n'), /not an image of x\/y/);
  assert.match(problemsWith({ ...good, commit: OTHER, goingBack: true }).join('\n'), /label of the image names/);
});

test('no repository known means a refusal, not a pass', () => {
  assert.match(problemsWith({ ...good, repository: '' }).join('\n'), /GITHUB_REPOSITORY/);
});

test('release.sh asks the guard before production changes, and Release has the going-back input', () => {
  assert.match(readFileSync(new URL('./release.sh', import.meta.url), 'utf8'), /guard\.mjs/);
  const workflow = readFileSync(new URL('../.github/workflows/release.yml', import.meta.url), 'utf8');
  assert.match(workflow, /going_back:/);
  assert.match(workflow, /GOING_BACK: \$\{\{ inputs\.going_back \}\}/);
});
