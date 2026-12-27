// Builds the image (or takes one), starts it next to a throwaway database with half a core and 1 GB, and checks it.
// Use:  node deploy/check-image.mjs [--image name:tag] [--commit sha]
// With --image nothing is built, so a bad image can be tried. Nothing here is secret: the database lives only
// as long as this script, and its password is made up.
import { execFileSync, spawnSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { readFileSync } from 'node:fs';

const POSTGRES = 'postgres:18@sha256:5bf055c7e002b432aea71501b03b09c53097f68e4456a87529efb48637fae579';
const START_LIMIT_SECONDS = 60;

const args = process.argv.slice(2);
const option = (name) => (args.includes(name) ? args[args.indexOf(name) + 1] : undefined);

const docker = (...a) => execFileSync('docker', a, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();
const tryDocker = (...a) => spawnSync('docker', a, { encoding: 'utf8' });
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

const commit = option('--commit') ?? execFileSync('git', ['rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
const given = option('--image');
const image = given ?? 'vatmatch:check';
const suffix = randomBytes(4).toString('hex');
const network = `vatmatch-check-${suffix}`;
const database = `${network}-db`;
const app = `${network}-app`;
const problems = [];
const say = (line) => console.log(line);

async function main() {
  if (!given) {
    say(`Building ${image} for ${commit.slice(0, 7)}`);
    docker('build', '--build-arg', `COMMIT=${commit}`, '-t', image, '.');
  }

  docker('network', 'create', network);
  docker('run', '-d', '--rm', '--name', database, '--network', network,
    '-e', 'POSTGRES_DB=vatmatch', '-e', 'POSTGRES_USER=vatmatch', '-e', 'POSTGRES_PASSWORD=made-up-for-this-check', POSTGRES);
  for (let i = 0; ; i++) {
    if (tryDocker('exec', database, 'pg_isready', '-U', 'vatmatch', '-d', 'vatmatch').status === 0) break;
    if (i > 60) throw new Error('The throwaway database did not start');
    await sleep(1000);
  }

  const started = Date.now();
  docker('run', '-d', '--rm', '--name', app, '--network', network, '--cpus', '0.5', '--memory', '1g', '--memory-swap', '1g',
    '-p', '127.0.0.1::8080',
    '-e', `SPRING_DATASOURCE_URL=jdbc:postgresql://${database}:5432/vatmatch`,
    '-e', 'SPRING_DATASOURCE_USERNAME=vatmatch', '-e', 'SPRING_DATASOURCE_PASSWORD=made-up-for-this-check',
    '-e', 'VATMATCH_DEMO=true', '-e', 'VATMATCH_COMPANY_TIN=999000001', '-e', 'VATMATCH_COMPANY_NAME=VatMatch Demo Company',
    image);
  const port = docker('port', app, '8080/tcp').split('\n')[0].split(':').pop();
  const base = `http://127.0.0.1:${port}`;

  let ready = false;
  while ((Date.now() - started) / 1000 < START_LIMIT_SECONDS) {
    if (tryDocker('inspect', '--format', '{{.State.Running}}', app).stdout.trim() !== 'true') break;
    try {
      const r = await fetch(`${base}/actuator/health/readiness`, { signal: AbortSignal.timeout(2000) });
      if (r.ok) { ready = true; break; }
    } catch { /* not yet */ }
    await sleep(500);
  }
  const seconds = ((Date.now() - started) / 1000).toFixed(1);
  if (!ready) {
    problems.push(`The application did not start, or was not ready within ${START_LIMIT_SECONDS} seconds`);
    say(tryDocker('logs', '--tail', '40', app).stdout);
    return;
  }
  say(`Ready after ${seconds} seconds`);

  // The running user must not be able to change the application (a file it could replace would run as itself).
  // Every path under /app is looked at. One that belongs to the user or its group, or that anybody can write, is a problem.
  // A command that cannot run is a problem too, because then nothing was looked at.
  const writable = tryDocker('exec', app, 'find', '/app', '(', '-user', '10001', '-o', '-group', '10001', '-o', '-perm', '-0002', ')', '-print');
  if (writable.status !== 0) problems.push(`Could not look at the files of /app: ${(writable.stderr || 'docker exec failed').trim()}`);
  else if (writable.stdout.trim()) problems.push(`The running user could change the application. For example: ${writable.stdout.trim().split('\n').slice(0, 3).join(', ')}`);
  else say('The running user owns nothing in /app and nobody can write there');

  const user = docker('inspect', '--format', '{{.Config.User}}', image);
  const uid = docker('exec', app, 'id', '-u');
  if (!user || user === 'root' || user === '0' || uid === '0') problems.push(`The image runs as root (user "${user}", uid ${uid})`);
  else say(`Runs as user ${user}, uid ${uid}`);

  const info = await (await fetch(`${base}/api/info`)).json();
  if (info.commit !== commit) problems.push(`/api/info says commit "${info.commit}", not ${commit}`);
  else say(`/api/info shows commit ${info.commit.slice(0, 7)}`);

  // The version of the image is the one that backend/pom.xml names (the project version is the first <version> after the parent).
  const pom = readFileSync('backend/pom.xml', 'utf8');
  const expected = pom.slice(pom.indexOf('</parent>')).match(/<version>([^<]+)<\/version>/)?.[1];
  if (!expected) problems.push('The version could not be read from backend/pom.xml');
  else if (info.version !== expected) problems.push(`/api/info says version "${info.version}", but backend/pom.xml names "${expected}"`);
  else say(`/api/info shows version ${info.version}`);

  const page = await fetch(`${base}/`);
  const html = await page.text();
  if (!page.ok || !html.includes('<div id="root"')) problems.push('The screens are not inside the application: / is not the page');
  const reload = await fetch(`${base}/months/2026-01`);
  if (!reload.ok) problems.push(`A reload of a screen address answers ${reload.status}`);

  const memory = docker('stats', '--no-stream', '--format', '{{.MemUsage}} ({{.MemPerc}})', app);
  say(`Memory in use after the start: ${memory}`);
}

try {
  await main();
} catch (error) {
  problems.push(String(error.stderr || error.message || error).trim());
} finally {
  // The containers remove themselves when they stop. Images and volumes are never touched.
  tryDocker('stop', '-t', '5', app);
  tryDocker('stop', '-t', '5', database);
  tryDocker('network', 'rm', network);
}

if (problems.length) {
  for (const p of problems) console.error(`FAIL ${p}`);
  process.exit(1);
}
say('The image is good');
