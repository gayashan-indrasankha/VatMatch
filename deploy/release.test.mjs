// release.sh against a fake docker, az and curl (small shell scripts first on the PATH), on a temporary copy of deploy/
// that has a production entry. The names and addresses in the copy are made up, so nothing here can touch the cloud.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, writeFileSync, chmodSync, cpSync, readFileSync, existsSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawn, spawnSync } from 'node:child_process';
import { once } from 'node:events';
import { createServer } from 'node:net';

const IMAGE = `ghcr.io/owner/vatmatch@sha256:${'a'.repeat(64)}`;
const OLD = `ghcr.io/owner/vatmatch@sha256:${'b'.repeat(64)}`;
const TYPED = 'c'.repeat(40);
const LABEL = 'd'.repeat(40);
const OLD_LABEL = 'e'.repeat(40);

// oldLabel '' plays an image before whose label cannot be read: the pull fails.
// smokeExit lets the update work, and puts a smoke.mjs in the copy that only ends with this exit code.
function release(args, { repository = 'Owner/VatMatch', oldLabel = OLD_LABEL, stagingUrl = 'http://127.0.0.1:9', smokeExit } = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'fake-release-')).replace(/\\/g, '/');
  try {
    cpSync(new URL('./', import.meta.url), `${dir}/deploy`, { recursive: true });
    const all = JSON.parse(readFileSync(`${dir}/deploy/environments.json`, 'utf8'));
    all.staging = { ...all.staging, resourceGroup: 'fake-rg', app: 'fake-staging', url: stagingUrl };
    all.production = { ...all.staging, app: 'fake-prod' };
    writeFileSync(`${dir}/deploy/environments.json`, JSON.stringify(all));

    if (smokeExit !== undefined) writeFileSync(`${dir}/deploy/smoke.mjs`, `process.exitCode = ${smokeExit};\n`);

    mkdirSync(`${dir}/bin`);
    const put = (name, body) => {
      writeFileSync(`${dir}/bin/${name}`, `#!/usr/bin/env bash\n${body}\n`);
      chmodSync(`${dir}/bin/${name}`, 0o755);
    };
    put('docker', `
label=${LABEL}
[[ "\${@: -1}" != ${OLD} ]] || label="${oldLabel}"
[[ -n "$label" ]] || exit 1
[[ "$1" != inspect ]] || echo "$label"`);
    put('curl', 'exit 1');
    // Without smokeExit every update is refused, so the script never goes on to the smoke check.
    put('az', `
echo "$*" >> "${dir}/az.log"
case "$*" in
  *"extension show"*) echo 1.3.0b6 ;;
  *" update "*) exit ${smokeExit === undefined ? 1 : 0} ;;
  *latestReadyRevisionName*) echo r1 ;;
  *"containers[0].image"*) echo ${OLD} ;;
esac`);

    const script = `d="${dir}/bin"; if command -v cygpath >/dev/null; then d="$(cygpath -u "$d")"; fi; export PATH="$d:$PATH"
export AZURE_SUBSCRIPTION_ID=fake GITHUB_REPOSITORY=${repository}
bash "${dir}/deploy/release.sh" ${args}`;
    const result = spawnSync('bash', ['-c', script], { encoding: 'utf8' });
    const log = existsSync(`${dir}/az.log`) ? readFileSync(`${dir}/az.log`, 'utf8') : '';
    return { ...result, log };
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

const updated = (r) => /containerapp update /.test(r.log);

test('production: the guard gets the label of the image, not the typed commit, and its refusal ends the script before any update', () => {
  // Going back skips the question to staging, so only the owner and the label decide.
  const r = release(`production ${IMAGE} ${TYPED} --going-back`);
  assert.equal(r.status, 1, r.stdout + r.stderr);
  assert.match(r.stderr, new RegExp(`label of the image names ${LABEL}, not the commit that was given \\(${TYPED}\\)`));
  assert.ok(!updated(r), r.log);
});

test('production: an image of another owner is refused before any update', () => {
  const r = release(`production ${IMAGE} ${LABEL} --going-back`, { repository: 'someone/else' });
  assert.equal(r.status, 1, r.stdout + r.stderr);
  assert.match(r.stderr, /not an image of someone\/else/);
  assert.ok(!updated(r), r.log);
});

test('production: an image that the guard accepts reaches the update, so the refusals above are the guard', () => {
  const r = release(`production ${IMAGE} ${LABEL} --going-back`);
  assert.ok(updated(r), r.stdout + r.stderr);
});

test('a full demo ends the release as failed, and says to reset the demo and not to go back', () => {
  for (const environment of ['staging', 'production']) {
    const r = release(`${environment} ${IMAGE} ${LABEL}${environment === 'production' ? ' --going-back' : ''}`, { smokeExit: 3 });
    assert.equal(r.status, 1, r.stdout + r.stderr);
    assert.ok(updated(r), r.log);
    assert.match(r.stdout, /FAIL .* answers on \w+, but the demo is full/);
    assert.match(r.stdout, new RegExp(`node deploy/smoke\\.mjs ${environment} --commit ${LABEL}`));
    assert.doesNotMatch(r.stdout, /did not become|[Gg]o back with|Released/);
  }
});

test('any other failed check still says to go back, and a passed one says released', () => {
  const failed = release(`staging ${IMAGE} ${LABEL}`, { smokeExit: 1 });
  assert.equal(failed.status, 1, failed.stdout + failed.stderr);
  assert.match(failed.stdout, new RegExp(`go back with the image that was answering: bash deploy/release\\.sh staging ${OLD}`));
  const passed = release(`staging ${IMAGE} ${LABEL}`, { smokeExit: 0 });
  assert.equal(passed.status, 0, passed.stdout + passed.stderr);
  assert.match(passed.stdout, /^Released /m);
});

test('--going-back typed in the place of the commit does not act as the switch', () => {
  const r = release(`production ${IMAGE} --going-back`);
  assert.equal(r.status, 1, r.stdout + r.stderr);
  assert.match(r.stdout, /commit must be 40 hex digits/);
  assert.ok(!updated(r), r.log);
});

// The run block of the Release workflow, started with a release.sh that only prints its words, one in each pair of brackets.
function workflowStep(env) {
  const workflow = readFileSync(new URL('../.github/workflows/release.yml', import.meta.url), 'utf8').replace(/\r/g, '');
  const block = workflow.match(/\n {8}run: \|\n((?: {10}.*\n?)+)/)[1].replace(/^ {10}/gm, '');
  const dir = mkdtempSync(join(tmpdir(), 'fake-step-'));
  try {
    mkdirSync(join(dir, 'deploy'));
    writeFileSync(join(dir, 'deploy', 'release.sh'), 'printf "[%s]" "$@"\n');
    return spawnSync('bash', ['-eo', 'pipefail', '-c', block], { cwd: dir, encoding: 'utf8', env: { ...process.env, IMAGE, ...env } });
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

test('the Release workflow refuses a commit that is not 40 hex digits before it starts release.sh', () => {
  for (const commit of ['--going-back', '', LABEL.slice(1), `${LABEL} x`]) {
    const r = workflowStep({ COMMIT: commit, GOING_BACK: 'false' });
    assert.equal(r.status, 1, `"${commit}": ${r.stdout}${r.stderr}`);
    assert.doesNotMatch(r.stdout, /\[production\]/);
  }
});

test('the Release workflow hands "going back" to release.sh as the fourth word', () => {
  assert.equal(workflowStep({ COMMIT: LABEL, GOING_BACK: 'true' }).stdout, `[production][${IMAGE}][${LABEL}][--going-back]`);
  assert.equal(workflowStep({ COMMIT: LABEL, GOING_BACK: 'false' }).stdout, `[production][${IMAGE}][${LABEL}]`);
});

const wayBack = (r) => r.stdout.match(/To go back, if anything changed: (.*)/)?.[1];

test('the way back that is printed for production is the Release workflow, and its words get as far as the update', () => {
  const printed = wayBack(release(`production ${IMAGE} ${LABEL} --going-back`));
  const words = printed?.match(/^Actions, workflow "Release", with image (\S+), commit ([0-9a-f]{40}) and going_back ticked$/);
  assert.ok(words, printed);
  assert.deepEqual(words.slice(1), [OLD, OLD_LABEL]);
  const workflow = readFileSync(new URL('../.github/workflows/release.yml', import.meta.url), 'utf8');
  assert.match(workflow, /^name: Release\r?$/m);
  for (const input of ['image', 'commit', 'going_back']) assert.match(workflow, new RegExp(`^ {6}${input}:`, 'm'));
  // What a person types into the form, given to the step of the workflow, and the step's words given to release.sh.
  const step = workflowStep({ IMAGE: words[1], COMMIT: words[2], GOING_BACK: 'true' });
  const again = release([...step.stdout.matchAll(/\[([^\]]*)\]/g)].map((m) => m[1]).join(' '));
  assert.ok(updated(again), again.stdout + again.stderr);
});

test('a label of the image before that cannot be read does not stop the release, and the line says where to look', () => {
  const r = release(`production ${IMAGE} ${LABEL} --going-back`, { oldLabel: '' });
  assert.ok(updated(r), r.stdout + r.stderr);
  assert.match(wayBack(r), new RegExp(`with image ${OLD}, commit \\(its label could not be read: .*Packages.*\\) and going_back ticked$`));
});

test('the way back that is printed for staging is the command', () => {
  assert.equal(wayBack(release(`staging ${IMAGE} ${TYPED}`)), `bash deploy/release.sh staging ${OLD}`);
});

// A made-up staging on this PC that answers /api/info with one commit. It is its own process, because spawnSync blocks this one.
// It ends by itself after a minute, should this process be stopped before it can stop it.
async function withStaging(commit, use) {
  const code = `require('node:http').createServer((q, a) => a.end(JSON.stringify({ commit: q.url === '/api/info' ? process.argv[1] : null })))
    .listen(0, '127.0.0.1', function () { console.log(this.address().port); });
    setTimeout(() => process.exit(), 60_000);`;
  const server = spawn(process.execPath, ['-e', code, commit], { stdio: ['ignore', 'pipe', 'inherit'] });
  try {
    const [port] = await once(server.stdout, 'data', { signal: AbortSignal.timeout(20_000) });
    return use(`http://127.0.0.1:${String(port).trim()}`);
  } finally {
    server.kill();
  }
}

// A port that was free a moment ago and that nothing listens on.
async function deadAddress() {
  const server = createServer().listen(0, '127.0.0.1');
  await once(server, 'listening');
  const { port } = server.address();
  server.close();
  await once(server, 'close');
  return `http://127.0.0.1:${port}`;
}

test('production: an image that staging does not run is refused before any update', async () => {
  const r = await withStaging(TYPED, (stagingUrl) => release(`production ${IMAGE} ${LABEL}`, { stagingUrl }));
  assert.equal(r.status, 1, r.stdout + r.stderr);
  assert.match(r.stderr, new RegExp(`Staging runs ${TYPED}, not ${LABEL}`));
  assert.ok(!updated(r), r.log);
});

test('production: a staging that does not answer is a refusal before any update', async () => {
  const r = release(`production ${IMAGE} ${LABEL}`, { stagingUrl: await deadAddress() });
  assert.equal(r.status, 1, r.stdout + r.stderr);
  assert.match(r.stderr, /Staging did not answer/);
  assert.ok(!updated(r), r.log);
});

test('production: the image that staging runs reaches the update', async () => {
  const r = await withStaging(LABEL, (stagingUrl) => release(`production ${IMAGE} ${LABEL}`, { stagingUrl }));
  assert.match(r.stdout, /The image is the one that staging runs/, r.stdout + r.stderr);
  assert.ok(updated(r), r.stdout + r.stderr);
});
