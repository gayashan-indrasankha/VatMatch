// require_no_app in lib.sh must stop unless Azure clearly says that the application does not exist.
// A fake az (a small shell script first on the PATH) plays Azure, so nothing here touches the cloud.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync, chmodSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';

const lib = new URL('./lib.sh', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1');

function ask(fakeBody, environment = '') {
  const dir = mkdtempSync(join(tmpdir(), 'fake-az-'));
  writeFileSync(join(dir, 'az'), `#!/usr/bin/env bash\n${fakeBody}\n`);
  chmodSync(join(dir, 'az'), 0o755);
  const path = dir.replace(/\\/g, '/');
  return spawnSync('bash', ['-c', `d="${path}"; if command -v cygpath >/dev/null; then d="$(cygpath -u "$d")"; fi; export PATH="$d:$PATH"; source "${lib.replace(/\\/g, '/')}"; require_no_app g vatmatch-staging ${environment}`], { encoding: 'utf8' });
}

test('no application: the phase may go on', () => {
  assert.equal(ask('echo 0').status, 0);
});

test('an existing application stops the phase', () => {
  const r = ask('echo 1');
  assert.equal(r.status, 1);
  assert.match(r.stdout, /already exists.*release\.sh/);
});

test('an error of az stops the phase, it is not read as "does not exist"', () => {
  const r = ask('echo "ERROR: AADSTS70043 sign-in expired" >&2; exit 1');
  assert.equal(r.status, 1);
  assert.match(r.stdout, /Could not ask Azure/);
});

test('an answer that is not a number stops the phase', () => {
  const r = ask('echo "something"');
  assert.equal(r.status, 1);
  assert.match(r.stdout, /not a number/);
});

test('an empty answer stops the phase', () => {
  assert.equal(ask('true').status, 1);
});

test('the command that is printed names the environment it was run for, as text and not as a variable', () => {
  const r = ask('echo 1', 'production');
  assert.match(r.stdout, /release\.sh production /);
  assert.doesNotMatch(r.stdout, /\$\{/);
});
