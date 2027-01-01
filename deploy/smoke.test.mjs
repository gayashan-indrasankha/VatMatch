// Tests of smoke.mjs against a small fake of the application. Every check is shown a good copy and a bad one,
// because a check that has never failed proves nothing.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { fileURLToPath } from 'node:url';
import { smoke } from './smoke.mjs';

const COMMIT = 'a'.repeat(40);

// What a correct copy answers. A test breaks one thing by passing a change.
function fake(change = {}) {
  const sessions = new Map();
  const headers = {
    'content-security-policy': "default-src 'self'; frame-ancestors 'none'",
    'x-content-type-options': 'nosniff',
    'referrer-policy': 'same-origin',
    ...change.headers,
  };
  for (const [k, v] of Object.entries(headers)) if (v === null) delete headers[k];
  const accounts = [
    { username: 'p', password: 'pp', role: 'PREPARER' },
    { username: 'a', password: 'aa', role: 'APPROVER' },
  ];
  return createServer((req, res) => {
    const send = (status, body, extra = {}) => {
      res.writeHead(status, { ...headers, 'content-type': 'application/json', ...extra });
      res.end(typeof body === 'string' ? body : JSON.stringify(body));
    };
    const cookie = Object.fromEntries((req.headers.cookie ?? '').split('; ').filter(Boolean).map((p) => p.split('=')));
    const role = sessions.get(cookie.SESSION);
    let raw = '';
    req.on('data', (c) => { raw += c; });
    req.on('end', () => {
      const { method, url } = req;
      if (url === '/api/info') return send(200, { version: '1', commit: change.commit ?? COMMIT, demo: true, demoAccounts: change.noAccounts ? [] : accounts }, { 'set-cookie': 'XSRF-TOKEN=tok; Path=/' });
      if (url.startsWith('/actuator/health/')) return send(change.unhealthy ? 503 : 200, { status: 'UP' });
      if (url === '/') return send(200, change.wrongPage ? '<html>nothing</html>' : '<html><div id="root"></div></html>', { 'content-type': 'text/html' });
      if (url === '/api/login') {
        const body = JSON.parse(raw);
        const account = accounts.find((a) => a.username === body.username && a.password === body.password);
        if (!account) return send(401, { code: 'NOT_SIGNED_IN' });
        sessions.set(`s-${account.role}`, account.role);
        return send(200, { role: account.role }, { 'set-cookie': [`SESSION=s-${account.role}; Path=/`, 'XSRF-TOKEN=tok2; Path=/'] });
      }
      if (url === '/api/me') return role ? send(200, { role: change.wrongRole ?? role }) : send(change.anonymousOk ? 200 : 401, { code: 'NOT_SIGNED_IN' });
      if (url === '/api/logout') return send(204, '');
      if (method === 'POST' && req.headers['x-xsrf-token'] !== 'tok2') return send(403, { code: 'CSRF_TOKEN_MISSING' });
      if (url === '/api/approvals') { for (const id of JSON.parse(raw).recordIds) if (id >= 1 && id <= 1000000) (change.approved ??= []).push(id); }
      // As the server does: the demo's limit of history events is asked before the refusal is written into the history.
      if (url === '/api/approvals' && change.full) return send(507, { code: 'DEMO_FULL' });
      if (url === '/api/approvals') return role === 'APPROVER' || change.preparerMayApprove ? send(201, {}) : send(403, { code: 'WRONG_ROLE' });
      // A refused note is not written into the history, so only an approver who got past the role rule meets the limit here.
      if (url === '/api/records/2147483647/notes' && change.full && change.approverMayWrite) return send(507, { code: 'DEMO_FULL' });
      if (url === '/api/records/2147483647/notes') return role === 'PREPARER' || change.approverMayWrite ? send(201, {}) : send(403, { code: 'WRONG_ROLE' });
      return send(404, { code: 'NOT_FOUND' });
    });
  });
}

async function run(change, options = {}) {
  const server = fake(change);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  try {
    return await smoke({ base: `http://127.0.0.1:${server.address().port}`, wait: 0, say: () => {}, ...options });
  } finally {
    server.close();
  }
}

test('a correct copy passes', async () => {
  assert.deepEqual(await run({}), []);
});

test('the commit must be the one that was asked for', async () => {
  assert.deepEqual(await run({}, { commit: COMMIT }), []);
  const problems = await run({ commit: 'b'.repeat(40) }, { commit: COMMIT });
  assert.match(problems.join('\n'), /not aaaaaaa/);
});

test('a commit that is not a full hash is refused', async () => {
  assert.match((await run({ commit: 'unknown' })).join('\n'), /not a full commit hash/);
});

test('a missing security header is found', async () => {
  for (const name of ['content-security-policy', 'x-content-type-options', 'referrer-policy']) {
    const problems = await run({ headers: { [name]: null } });
    assert.match(problems.join('\n'), new RegExp(`header ${name} is missing`), name);
  }
});

test('a page that is not the screens is found', async () => {
  assert.match((await run({ wrongPage: true })).join('\n'), /not the page of the screens/);
});

test('a copy that is not healthy is found', async () => {
  assert.match((await run({ unhealthy: true })).join('\n'), /liveness answers 503/);
});

test('a preparer who may approve is found', async () => {
  assert.match((await run({ preparerMayApprove: true })).join('\n'), /PREPARER on POST \/api\/approvals got 201/);
});

test('a full demo is reported as full and not as a passed role check', async () => {
  const problems = await run({ full: true });
  assert.equal(problems.length, 1, problems.join('\n'));
  assert.match(problems[0], /^The demo is full/);
  assert.match(problems[0], /not proven that PREPARER is refused/);
  assert.match(problems[0], /Reset the demo and check again/);
});

// The command itself, in its own process, because release.sh only sees its exit code.
async function exitCode(change) {
  const server = fake(change);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  try {
    const args = [fileURLToPath(new URL('./smoke.mjs', import.meta.url)), `http://127.0.0.1:${server.address().port}`, '--wait', '0'];
    return (await once(spawn(process.execPath, args, { stdio: 'ignore' }), 'exit'))[0];
  } finally {
    server.close();
  }
}

test('the exit code is 3 when a full demo is the only problem, and 1 as soon as anything else is wrong', async () => {
  assert.equal(await exitCode({}), 0);
  assert.equal(await exitCode({ full: true }), 3);
  assert.equal(await exitCode({ full: true, unhealthy: true }), 1);
  assert.equal(await exitCode({ unhealthy: true }), 1);
});

test('an approver who meets the limit of a full demo got past the role rule, and that is not taken for a full demo', async () => {
  const problems = await run({ full: true, approverMayWrite: true });
  assert.match(problems.join('\n'), /APPROVER on POST \/api\/records\/2147483647\/notes got 507 DEMO_FULL, expected 403 WRONG_ROLE/);
  assert.equal(await exitCode({ full: true, approverMayWrite: true }), 1);
});

test('the refused request of the preparer names no record that exists, so it cannot approve one even if the role check is broken', async () => {
  const change = { preparerMayApprove: true };
  await run(change);
  assert.deepEqual(change.approved ?? [], []);
});

test('an approver who may write a note is found', async () => {
  assert.match((await run({ approverMayWrite: true })).join('\n'), /APPROVER on POST \/api\/records\/2147483647\/notes got 201/);
});

test('a sign-in that gives the wrong role is found', async () => {
  assert.match((await run({ wrongRole: 'APPROVER' })).join('\n'), /PREPARER signed in, but \/api\/me says "APPROVER"/);
});

test('a page that is open without sign-in is found', async () => {
  assert.match((await run({ anonymousOk: true })).join('\n'), /without sign-in answers 200/);
});

test('missing demo accounts are reported, not skipped', async () => {
  assert.match((await run({ noAccounts: true })).join('\n'), /no demo accounts/);
});

test('a copy that does not answer fails after the wait', async () => {
  const problems = await smoke({ base: 'http://127.0.0.1:9', wait: 0, say: () => {} });
  assert.match(problems.join('\n'), /did not answer within 0 seconds/);
});

test('a wait that is not a number is refused, so smoke cannot ask for ever', async () => {
  for (const wait of [NaN, 'soon', -1, Infinity]) {
    await assert.rejects(smoke({ base: 'http://127.0.0.1:9', wait, say: () => {} }), /--wait must be a number/, String(wait));
  }
});
