// Starts the image next to a throwaway PostgreSQL, and removes both after the run.
// E2E_IMAGE names a finished image. Without it, the image is built from the Dockerfile in the folder above.
// The database and its password exist only for this run. The password is made up.
import { execFileSync, spawnSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { fileURLToPath } from 'node:url';

const POSTGRES = 'postgres:18@sha256:5bf055c7e002b432aea71501b03b09c53097f68e4456a87529efb48637fae579';
const root = fileURLToPath(new URL('../../', import.meta.url));

const docker = (...args: string[]) => execFileSync('docker', args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], maxBuffer: 64 * 1024 * 1024 }).trim();
const tryDocker = (...args: string[]) => spawnSync('docker', args, { encoding: 'utf8' });
const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

export default async function globalSetup() {
  // For work on the tests: E2E_BASE_URL points at an application that is already running.
  if (process.env.E2E_BASE_URL) return;
  const port = Number(process.env.E2E_PORT ?? 18480);
  const suffix = randomBytes(4).toString('hex');
  const network = `vatmatch-e2e-${suffix}`;
  const database = `${network}-db`;
  const app = `${network}-app`;

  const teardown = async () => {
    // Only what this run started. Images and volumes are never touched.
    tryDocker('stop', '-t', '5', app);
    tryDocker('stop', '-t', '5', database);
    tryDocker('network', 'rm', network);
  };

  let image = process.env.E2E_IMAGE;
  if (!image) {
    image = 'vatmatch-e2e:local';
    const commit = execFileSync('git', ['rev-parse', 'HEAD'], { cwd: root, encoding: 'utf8' }).trim();
    console.log(`Building ${image} for ${commit.slice(0, 7)}`);
    docker('build', '--build-arg', `COMMIT=${commit}`, '-t', image, root);
  }

  try {
    docker('network', 'create', network);
    docker('run', '-d', '--rm', '--name', database, '--network', network,
      '-e', 'POSTGRES_DB=vatmatch', '-e', 'POSTGRES_USER=vatmatch', '-e', 'POSTGRES_PASSWORD=made-up-for-e2e', POSTGRES);
    for (let i = 0; ; i++) {
      if (tryDocker('exec', database, 'pg_isready', '-U', 'vatmatch', '-d', 'vatmatch').status === 0) break;
      if (i > 60) throw new Error('The throwaway database did not start');
      await sleep(1000);
    }
    docker('run', '-d', '--rm', '--name', app, '--network', network, '-p', `127.0.0.1:${port}:8080`,
      '-e', `SPRING_DATASOURCE_URL=jdbc:postgresql://${database}:5432/vatmatch`,
      '-e', 'SPRING_DATASOURCE_USERNAME=vatmatch', '-e', 'SPRING_DATASOURCE_PASSWORD=made-up-for-e2e',
      '-e', 'VATMATCH_DEMO=true', '-e', 'VATMATCH_COMPANY_TIN=999000001', '-e', 'VATMATCH_COMPANY_NAME=VatMatch Demo Company',
      image);

    const base = `http://127.0.0.1:${port}`;
    const started = Date.now();
    for (;;) {
      if (tryDocker('inspect', '--format', '{{.State.Running}}', app).stdout.trim() !== 'true') {
        throw new Error(`The application stopped.\n${tryDocker('logs', '--tail', '40', app).stdout}`);
      }
      try {
        const r = await fetch(`${base}/actuator/health/readiness`, { signal: AbortSignal.timeout(2000) });
        if (r.ok) break;
      } catch { /* not yet */ }
      if (Date.now() - started > 120_000) throw new Error('The application was not ready within 120 seconds');
      await sleep(500);
    }
  } catch (error) {
    await teardown();
    throw error;
  }
  return teardown;
}
