// Checks a running copy of VatMatch from the outside, the way a visitor would reach it.
// Use:  node deploy/smoke.mjs staging|production|<https address> [--commit <sha>] [--wait <seconds>]
//   --commit  /api/info must show exactly this commit. Without it, any full commit hash is accepted.
//   --wait    How long to keep asking while the copy wakes up or the new version is starting (default 120).
// It signs in with the demo accounts that /api/info publishes on purpose (R19). It changes nothing,
// except that the refused approval is written to the history, as every refused approval is (security.md). The refused note is not.
import { fileURLToPath } from 'node:url';
import { load } from './config.mjs';

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

// A tiny cookie jar, because Node's fetch keeps no cookies. The session and the CSRF token travel in cookies.
class Jar {
  #cookies = new Map();
  store(response) {
    for (const line of response.headers.getSetCookie()) {
      const [pair] = line.split(';');
      const at = pair.indexOf('=');
      const name = pair.slice(0, at).trim();
      const value = pair.slice(at + 1).trim();
      if (value === '' || /;\s*max-age=0/i.test(line)) this.#cookies.delete(name);
      else this.#cookies.set(name, value);
    }
  }
  header() { return [...this.#cookies].map(([k, v]) => `${k}=${v}`).join('; '); }
  get(name) { const v = this.#cookies.get(name); return v === undefined ? undefined : decodeURIComponent(v); }
}

// How a problem starts when the only thing wrong is that the demo is full.
const FULL = 'The demo is full';

export async function smoke({ base, commit, wait = 120, say = console.log }) {
  // A wait that is not a positive number (NaN) would make the loop below ask for ever.
  if (typeof wait !== 'number' || !Number.isFinite(wait) || wait < 0) throw new Error(`--wait must be a number of seconds, 0 or more, not ${JSON.stringify(wait)}`);
  const problems = [];
  const fail = (text) => { problems.push(text); say(`FAIL ${text}`); };
  const ok = (text) => say(`ok   ${text}`);
  const secure = base.startsWith('https://');

  const request = async (jar, method, path, { body, headers = {} } = {}) => {
    const all = { ...headers };
    if (jar.header()) all.cookie = jar.header();
    const token = jar.get('XSRF-TOKEN');
    if (token && method !== 'GET') all['x-xsrf-token'] = token;
    if (body !== undefined) all['content-type'] = 'application/json';
    const response = await fetch(base + path, {
      method, headers: all, body: body === undefined ? undefined : JSON.stringify(body),
      redirect: 'manual', signal: AbortSignal.timeout(30_000),
    });
    jar.store(response);
    return response;
  };

  // 1. Which version answers? The first answer after a pause is slow, and a new version needs time to start.
  const visitor = new Jar();
  const deadline = Date.now() + wait * 1000;
  let info;
  let seen = 'nothing';
  for (;;) {
    try {
      const response = await request(visitor, 'GET', '/api/info');
      if (response.ok) {
        info = await response.json();
        seen = String(info.commit);
        if (!commit || info.commit === commit) break;
      } else seen = `status ${response.status}`;
    } catch (error) { seen = `no answer (${error.cause?.code ?? error.name})`; }
    const left = deadline - Date.now();
    if (left <= 0) break;
    await sleep(Math.min(5000, left));
  }
  if (!info) { fail(`/api/info did not answer within ${wait} seconds. Last: ${seen}`); return problems; }
  if (!/^[0-9a-f]{40}$/.test(String(info.commit))) fail(`/api/info shows "${info.commit}", which is not a full commit hash`);
  else if (commit && info.commit !== commit) fail(`/api/info shows commit ${info.commit.slice(0, 7)}, not ${commit.slice(0, 7)}. The old version is still the one that answers`);
  else ok(`/api/info shows commit ${info.commit.slice(0, 7)}`);

  // 2. Alive, and the screens are served.
  for (const probe of ['liveness', 'readiness']) {
    const r = await request(visitor, 'GET', `/actuator/health/${probe}`);
    if (r.status === 200) ok(`${probe} answers 200`); else fail(`${probe} answers ${r.status}`);
  }
  const page = await request(visitor, 'GET', '/');
  const html = await page.text();
  if (page.ok && html.includes('<div id="root"')) ok('the screens are served'); else fail(`/ is not the page of the screens (status ${page.status})`);

  // 3. Security headers (security.md). HSTS only exists on a secure address, so a plain local address is not asked for it.
  const wanted = [
    ['content-security-policy', (v) => v.includes("default-src 'self'") && v.includes("frame-ancestors 'none'")],
    ['x-content-type-options', (v) => v === 'nosniff'],
    ['referrer-policy', (v) => v === 'same-origin'],
    ...(secure ? [['strict-transport-security', (v) => /max-age=\d{7,}/.test(v)]] : []),
  ];
  for (const [name, good] of wanted) {
    const value = page.headers.get(name);
    if (value && good(value)) ok(`header ${name}`); else fail(`header ${name} is ${value ? `wrong: ${value}` : 'missing'}`);
  }

  // 4. Nobody signed in is refused.
  const anonymous = await request(new Jar(), 'GET', '/api/me');
  if (anonymous.status === 401) ok('nobody signed in gets 401'); else fail(`GET /api/me without sign-in answers ${anonymous.status}, not 401`);

  // 5. Both demo accounts sign in, and each is refused what the other role may do.
  if (!info.demo || !Array.isArray(info.demoAccounts) || info.demoAccounts.length === 0) {
    fail('/api/info shows no demo accounts, so no sign-in could be tried');
    return problems;
  }
  const refused = {
    // A run and a record that cannot exist: if the role check were ever broken, the answer is a refusal of the content and nothing is approved.
    PREPARER: ['POST', '/api/approvals', { viewedRun: 2147483647, recordIds: [2147483647] }, { 'idempotency-key': '00000000-0000-4000-8000-000000000001' }],
    APPROVER: ['POST', '/api/records/2147483647/notes', { text: 'smoke' }, {}],
  };
  for (const role of ['PREPARER', 'APPROVER']) {
    const account = info.demoAccounts.find((a) => a.role === role);
    if (!account) { fail(`/api/info lists no ${role} account`); continue; }
    const jar = new Jar();
    await request(jar, 'GET', '/api/info'); // gives the CSRF cookie before the first change
    const login = await request(jar, 'POST', '/api/login', { body: { username: account.username, password: account.password } });
    if (login.status !== 200) { fail(`${role} sign-in answers ${login.status}`); continue; }
    const me = await request(jar, 'GET', '/api/me');
    const user = me.ok ? await me.json() : {};
    if (user.role === role) ok(`${role} signs in and /api/me says ${user.role}`); else fail(`${role} signed in, but /api/me says ${JSON.stringify(user.role)}`);
    const [method, path, body, headers] = refused[role];
    const wrong = await request(jar, method, path, { body, headers });
    const problem = await wrong.json().catch(() => ({}));
    if (wrong.status === 403 && problem.code === 'WRONG_ROLE') ok(`${role} is refused ${method} ${path} with WRONG_ROLE`);
    // A refused approval is written into the history, so a demo that holds its limit of events answers 507 before it says who may approve.
    // That proves nothing about the role. A refused note is not written, so an approver who gets 507 was let through, and that is a real problem.
    else if (role === 'PREPARER' && wrong.status === 507 && problem.code === 'DEMO_FULL') fail(`${FULL} (507 DEMO_FULL), so it is not proven that ${role} is refused ${method} ${path}. Reset the demo and check again`);
    else fail(`${role} on ${method} ${path} got ${wrong.status} ${problem.code ?? ''}, expected 403 WRONG_ROLE`);
    await request(jar, 'POST', '/api/logout');
  }
  return problems;
}

async function main() {
  const args = process.argv.slice(2);
  const option = (name) => (args.includes(name) ? args[args.indexOf(name) + 1] : undefined);
  const target = args.find((a, i) => !a.startsWith('--') && !(i > 0 && args[i - 1].startsWith('--')));
  if (!target) { console.error('Use: node deploy/smoke.mjs staging|production|<address> [--commit <sha>] [--wait <seconds>]'); return 2; }
  let base = target;
  if (!/^https?:\/\//.test(target)) {
    let url;
    try { url = load(target).url; } catch (error) { console.error(`FAIL ${error.message}`); return 1; }
    if (!url) { console.error(`FAIL ${target} has no address yet (url in deploy/environments.json is null), so it has not been created`); return 1; }
    base = url;
  }
  base = base.replace(/\/+$/, '');
  const wait = option('--wait') === undefined ? 120 : Number(option('--wait'));
  if (!Number.isFinite(wait) || wait < 0) { console.error(`FAIL --wait must be a number of seconds, 0 or more, not "${option('--wait')}"`); return 2; }
  const problems = await smoke({ base, commit: option('--commit'), wait });
  if (problems.length) {
    console.error(`${problems.length} problem(s) at ${base}`);
    return problems.every((p) => p.startsWith(FULL)) ? 3 : 1; // release.sh asks for the 3
  }
  console.log(`All checks passed at ${base}`);
  return 0;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) process.exitCode = await main();
