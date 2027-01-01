// try-bad-release.sh must always tell how to put the true settings back, also when it stops early.
// A fake az, curl and sleep (small shell scripts first on the PATH) play Azure, so nothing here touches the cloud.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync, chmodSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';

const script = new URL('./try-bad-release.sh', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1').replace(/\\/g, '/');
const IMAGE = `ghcr.io/o/vatmatch@sha256:${'a'.repeat(64)}`;
const COMMIT = 'c'.repeat(40);

function run(failOnRevisionListNumber) {
  const dir = mkdtempSync(join(tmpdir(), 'fake-trial-'));
  const put = (name, body) => { writeFileSync(join(dir, name), `#!/usr/bin/env bash\n${body}\n`); chmodSync(join(dir, name), 0o755); };
  const path = dir.replace(/\\/g, '/');
  put('sleep', 'exit 0');
  put('curl', `echo '{"commit":"${COMMIT}"}'`);
  put('az', `
counter="${path}/count"
case "$*" in
  *" update "*) exit 0 ;;
  *"revision list"*)
    n=$(cat "$counter" 2>/dev/null || echo 0); echo $((n+1)) > "$counter"
    if [ "$((n+1))" -ge ${failOnRevisionListNumber} ]; then echo "ERROR: sign-in expired" >&2; exit 1; fi
    echo '[{"name":"r1","active":true,"healthState":"Healthy","runningState":"Running","trafficWeight":100,"createdTime":"x"}]' ;;
  *latestRevisionName*) echo r2 ;;
  *"containers[0].image"*) echo ${IMAGE} ;;
esac`);
  return spawnSync('bash', ['-c', `d="${path}"; if command -v cygpath >/dev/null; then d="$(cygpath -u "$d")"; fi; export PATH="$d:$PATH"; export AZURE_SUBSCRIPTION_ID=fake; bash "${script}"`], { encoding: 'utf8' });
}

test('when az fails after the bad update, the command to put the true settings back is still printed', () => {
  const r = run(2);
  assert.notEqual(r.status, 0);
  assert.ok(r.stdout.includes(`bash deploy/release.sh staging ${IMAGE} ${COMMIT}`), r.stdout + r.stderr);
});

test('when az fails at the first question, nothing was changed and no command to go back is needed', () => {
  const r = run(1);
  assert.notEqual(r.status, 0);
  assert.ok(!r.stdout.includes('release.sh'), r.stdout);
});
