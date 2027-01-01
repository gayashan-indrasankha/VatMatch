// Tests of smoke.mjs against a small fake of the application. Every check is shown a good copy and a bad one,
// because a check that has never failed proves nothing.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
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
      if (url === '/api/approvals') return role === 'APPROVER' || change.preparerMayApprove ? send(201, {}) : send(403, { code: 'WRONG_ROLE' });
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
