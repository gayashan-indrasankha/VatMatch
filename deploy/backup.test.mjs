// backup.sh against a fake docker, on a temporary copy of deploy/ with made-up addresses. The SQL and the real
// pg_dump and pg_restore are not run here: the trial in docs/runbook.md does that.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, writeFileSync, chmodSync, cpSync, readFileSync, readdirSync, existsSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';

const COUNTS = 'app_user|2\nflyway_schema_history|1\n';

// dump: which files the fake container leaves ('both', 'counts' for a failed pg_dump, 'none').
// dumpEnds: how the container of the dump ends. restored: what the counting in the empty database prints. restoreFails: pg_restore ends with an error.
function backup(args, { dump = 'both', restored = COUNTS, counts = COUNTS, restoreFails = false, dumpEnds = 0, url = 'jdbc:postgresql://db.invalid/vatmatch?sslmode=require' } = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'fake-backup-')).replace(/\\/g, '/');
  try {
    cpSync(new URL('./', import.meta.url), `${dir}/deploy`, { recursive: true });
    const all = JSON.parse(readFileSync(`${dir}/deploy/environments.json`, 'utf8'));
    all.production.env.SPRING_DATASOURCE_URL = url;
    writeFileSync(`${dir}/deploy/environments.json`, JSON.stringify(all));
    mkdirSync(`${dir}/bin`);
    mkdirSync(`${dir}/copies`);
    writeFileSync(`${dir}/copies/old.dump`, 'x');
    writeFileSync(`${dir}/copies/old.counts`, counts);
    writeFileSync(`${dir}/restored`, restored);
    writeFileSync(`${dir}/bin/docker`, `#!/usr/bin/env bash
echo "$*" >> "${dir}/docker.log"
if [[ "$1 $2 $3" == "run --rm -it" ]]; then
  for a in "$@"; do
    [[ "$a" != DUMP=* || ${dump} != both ]] || echo x > "${dir}/copies/\${a##*/}"
    [[ "$a" != COUNTS=* || ${dump} == none ]] || echo x > "${dir}/copies/\${a##*/}"
  done
  exit ${dumpEnds}
fi
case "$*" in
  *" pg_restore "*) exit ${restoreFails ? 1 : 0} ;;
  "exec "*counts.sql) cat "${dir}/restored" ;;
esac
`);
    chmodSync(`${dir}/bin/docker`, 0o755);
    const script = `d="${dir}/bin"; if command -v cygpath >/dev/null; then d="$(cygpath -u "$d")"; fi; export PATH="$d:$PATH"
export VATMATCH_BACKUPS="${dir}/copies" TERM_PROGRAM=
bash "${dir}/deploy/backup.sh" ${args.replace('OLD', `"${dir}/copies/old.dump"`)}`;
    const result = spawnSync('bash', ['-c', script], { encoding: 'utf8' });
    const log = existsSync(`${dir}/docker.log`) ? readFileSync(`${dir}/docker.log`, 'utf8') : '';
    return { ...result, log, copies: readdirSync(`${dir}/copies`).filter((f) => !f.startsWith('old.')) };
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

test('dump: the address goes to the container, and no password goes on the command line', () => {
  const r = backup('dump production');
  assert.equal(r.status, 0, r.stdout + r.stderr);
  assert.match(r.log, /PGHOST=db\.invalid .*PGDATABASE=vatmatch .*PGUSER=vatmatch_app .*PGSSLMODE=require/);
  assert.doesNotMatch(r.log, /PGPASSWORD=|-e PGPASSWORD/);
  assert.equal(r.copies.length, 2);
});

test('dump: an environment whose address is not filled in never reaches docker', () => {
  const r = backup('dump production', { url: null });
  assert.notEqual(r.status, 0);
  assert.match(r.stderr, /Not filled in yet/);
  assert.equal(r.log, '');
});

test('dump: a failed pg_dump, or nothing at all, is a FAIL and leaves no half copy', () => {
  for (const dump of ['counts', 'none']) {
    const r = backup('dump production', { dump });
    assert.equal(r.status, 1, dump);
    assert.match(r.stdout, /No copy was made/);
    assert.deepEqual(r.copies, []);
  }
});

test('dump: a connection that is lost while the rows are counted is a FAIL, although both files exist', () => {
  const r = backup('dump production', { dumpEnds: 2 });
  assert.equal(r.status, 1, r.stdout);
  assert.match(r.stdout, /No copy was made/);
  assert.deepEqual(r.copies, []);
});

test('restore: the same counts pass, and the throwaway server has no network and is removed', () => {
  const r = backup('restore OLD');
  assert.equal(r.status, 0, r.stdout + r.stderr);
  assert.match(r.stdout, /ok the restored database/);
  assert.match(r.log, /run -d .*--network none/);
  assert.match(r.log, /rm -f -v vatmatch-restore-/);
});

test('restore: a lost row is a FAIL', () => {
  const r = backup('restore OLD', { restored: COUNTS.replace('app_user|2', 'app_user|1') });
  assert.equal(r.status, 1, r.stdout);
  assert.match(r.stdout, /row counts differ/);
  assert.match(r.log, /rm -f/);
});

test('restore: a failed pg_restore is a FAIL, and the server is still removed', () => {
  const r = backup('restore OLD', { restoreFails: true });
  assert.notEqual(r.status, 0);
  assert.doesNotMatch(r.stdout, /^ok /m);
  assert.match(r.log, /rm -f/);
});

test('restore: counts that do not list the application are a FAIL, even when both sides agree', () => {
  const r = backup('restore OLD', { counts: 'x|0\n', restored: 'x|0\n' });
  assert.equal(r.status, 1);
  assert.match(r.stdout, /does not list the tables/);
});
