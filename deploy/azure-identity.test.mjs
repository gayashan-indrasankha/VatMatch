// "azure.sh identity" against a fake az and gh, which keep the identities and variables in a file. All names are made up.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, writeFileSync, chmodSync, cpSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { load } from './config.mjs';

const FAKE_AZ = `
import { readFileSync, writeFileSync } from 'node:fs';
const file = new URL('./state.json', import.meta.url);
const state = JSON.parse(readFileSync(file, 'utf8'));
const args = process.argv.slice(2);
const after = (flag) => args[args.indexOf(flag) + 1];
const words = args.join(' ');
const query = args.includes('--query') ? after('--query') : '';
const role = JSON.parse(readFileSync(new URL('./deploy/deployer-role.json', import.meta.url), 'utf8'));
const ROLE_ID = '/s/providers/Microsoft.Authorization/roleDefinitions/role-guid';
const out = (v) => console.log(typeof v === 'string' ? v : JSON.stringify(v));
const byPrincipal = (flag) => state.identities[after(flag).replace(/-principal$/, '')];
if (words.startsWith('account show')) out('made-up');
else if (words.startsWith('identity create')) state.identities[after('-n')] ??= { credentials: [], assignments: [] };
else if (words.startsWith('identity list')) for (const n of Object.keys(state.identities)) process.stdout.write(n + '\\r\\n');
else if (words.startsWith('identity show')) out(after('-n') + (query === 'principalId' ? '-principal' : '-client'));
else if (words.startsWith('identity federated-credential list')) {
  const { credentials } = state.identities[after('--identity-name')];
  const one = query.match(/name=='([^']+)'/);
  if (one) out(credentials.find((c) => c.name === one[1])?.subject ?? ''); else out(credentials);
} else if (words.startsWith('identity federated-credential create')) {
  state.identities[after('--identity-name')].credentials.push({ name: after('--name'), subject: after('--subject'), issuer: after('--issuer'), audiences: [after('--audiences')] });
} else if (words.startsWith('group show')) out('/s/rg');
else if (words.startsWith('role definition list')) {
  if (!state.role) out('');
  else out(query === '[0].id' ? ROLE_ID : query === '[0].name' ? 'role-guid' : { actions: state.role.actions, notActions: [], dataActions: [], notDataActions: [], scopes: ['/s/rg'] });
} else if (words.startsWith('role definition update')) {
  // As azure-cli 2.94.1: with an id, the update reads roleName. The whole id is what azure.sh sends, not a rule of Azure.
  const sent = JSON.parse(readFileSync(after('--role-definition'), 'utf8'));
  if (!sent.RoleName || sent.Id !== ROLE_ID) { console.error("KeyError: 'roleName'"); process.exit(1); }
  state.role = { how: 'updated', actions: sent.Actions };
} else if (words.startsWith('role definition create')) {
  const sent = JSON.parse(readFileSync(after('--role-definition'), 'utf8'));
  if (!sent.Name || sent.Id || state.role) { console.error('please provide role name'); process.exit(1); }
  state.role = { how: 'created', actions: sent.Actions };
}
else if (words.startsWith('containerapp env show')) out('/s/rg/managedEnvironments/' + after('-n'));
else if (words.startsWith('containerapp show')) {
  if (!state.apps.includes(after('-n'))) process.exit(3);
  out('/s/rg/containerApps/' + after('-n'));
} else if (words.startsWith('role assignment list')) {
  const { assignments } = byPrincipal('--assignee');
  if (args.includes('--scope')) out(assignments.includes(after('--scope')) ? 'assignment' : '');
  else out(assignments.map((scope) => ({ role: role.Name, scope })));
} else if (words.startsWith('role assignment create')) byPrincipal('--assignee-object-id').assignments.push(after('--scope'));
writeFileSync(file, JSON.stringify(state));
`;

// gh keeps what it was asked to set, and answers the two questions about a GitHub environment.
const FAKE_GH = `
import { readFileSync, writeFileSync } from 'node:fs';
const file = new URL('./state.json', import.meta.url);
const state = JSON.parse(readFileSync(file, 'utf8'));
const args = process.argv.slice(2);
const after = (flag) => args[args.indexOf(flag) + 1];
if (args[0] === 'api') {
  if (!state.github) process.exit(1);
  console.log((args[1].endsWith('deployment-branch-policies') ? state.github.branches : state.github.rules).join(' '));
} else if (args[0] === 'variable') {
  state.variables[(args.includes('--env') ? after('--env') : 'repository') + '/' + args[2]] = after('--body');
  writeFileSync(file, JSON.stringify(state));
}
`;

const ROLE = JSON.parse(readFileSync(new URL('./deployer-role.json', import.meta.url), 'utf8'));
const staging = load('staging');
const production = load('production');
const appScope = (e) => `/s/rg/containerApps/${e.app}`;
const envScope = `/s/rg/managedEnvironments/${staging.environment}`;
const credential = (name, e) => ({ name, subject: e.oidcSubject, issuer: 'https://token.actions.githubusercontent.com', audiences: ['api://AzureADTokenExchange'] });
const own = (name, e) => ({ credentials: [credential(`github-${name}`, e)], assignments: [appScope(e), envScope] });
const afterStaging = () => ({
  apps: [staging.app, production.app],
  identities: { [staging.identity]: own('staging', staging) },
  role: { how: 'from staging', actions: ROLE.Actions },
  variables: {},
  github: { rules: ['required_reviewers', 'branch_policy'], branches: ['branch:main'] },
});
const afterBoth = () => {
  const s = afterStaging();
  s.identities[production.identity] = own('production', production);
  return s;
};

function identity(environment, state) {
  const dir = mkdtempSync(join(tmpdir(), 'fake-identity-')).replace(/\\/g, '/');
  try {
    cpSync(new URL('./', import.meta.url), `${dir}/deploy`, { recursive: true });
    writeFileSync(`${dir}/state.json`, JSON.stringify(state));
    writeFileSync(`${dir}/az.mjs`, FAKE_AZ);
    writeFileSync(`${dir}/gh.mjs`, FAKE_GH);
    mkdirSync(`${dir}/bin`);
    for (const name of ['az', 'gh']) {
      writeFileSync(`${dir}/bin/${name}`, `#!/usr/bin/env bash\nexec node "${dir}/${name}.mjs" "$@"\n`);
      chmodSync(`${dir}/bin/${name}`, 0o755);
    }
    const script = `d="${dir}/bin"; if command -v cygpath >/dev/null; then d="$(cygpath -u "$d")"; fi; export PATH="$d:$PATH"
ENVIRONMENT=${environment} bash "${dir}/deploy/azure.sh" identity`;
    const result = spawnSync('bash', ['-c', script], { encoding: 'utf8' });
    return { ...result, state: JSON.parse(readFileSync(`${dir}/state.json`, 'utf8')) };
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

test('production gets its own identity, with one credential, and leaves that of staging as it was', () => {
  const r = identity('production', afterStaging());
  assert.equal(r.status, 0, r.stdout + r.stderr);
  assert.match(r.stdout, /ok exactly .* the identity of staging for staging only, the identity of production for production only/);
  assert.deepEqual(r.state.identities, afterBoth().identities);
  assert.deepEqual(r.state.role, { how: 'updated', actions: ROLE.Actions });
});

test('the role is made when there is none yet, and a second run updates it', () => {
  const first = identity('production', { ...afterStaging(), role: null });
  assert.equal(first.status, 0, first.stdout + first.stderr);
  assert.equal(first.state.role.how, 'created');
  const second = identity('production', first.state);
  assert.equal(second.status, 0, second.stdout + second.stderr);
  assert.equal(second.state.role.how, 'updated');
});

test('the client id of production is a variable of its GitHub environment, and the repository variable is left alone', () => {
  const r = identity('production', { ...afterStaging(), variables: { 'repository/AZURE_CLIENT_ID': `${staging.identity}-client` } });
  assert.equal(r.status, 0, r.stdout + r.stderr);
  assert.equal(r.state.variables['production/AZURE_CLIENT_ID'], `${production.identity}-client`);
  assert.equal(r.state.variables['repository/AZURE_CLIENT_ID'], `${staging.identity}-client`);
});

test('running staging again changes nothing in Azure, before and after production, and sets only repository variables', () => {
  for (const state of [afterStaging(), afterBoth()]) {
    const r = identity('staging', state);
    assert.equal(r.status, 0, r.stdout + r.stderr);
    assert.deepEqual(r.state.identities, state.identities);
    assert.equal(r.state.variables['repository/AZURE_CLIENT_ID'], `${staging.identity}-client`);
    assert.deepEqual(Object.keys(r.state.variables).filter((k) => !k.startsWith('repository/')), []);
  }
});

test('the identity of staging with rights on production fails a run of either environment', () => {
  for (const environment of ['staging', 'production']) {
    const state = afterBoth();
    state.identities[staging.identity].assignments.push(appScope(production));
    const r = identity(environment, state);
    assert.equal(r.status, 1, r.stdout);
    assert.match(r.stderr, /identity of staging has rights on the application of production/);
  }
});

test('the identity of production with rights on staging fails a run of either environment', () => {
  for (const environment of ['staging', 'production']) {
    const state = afterBoth();
    state.identities[production.identity].assignments.push(appScope(staging));
    const r = identity(environment, state);
    assert.equal(r.status, 1, r.stdout);
    assert.match(r.stderr, /identity of production has rights on the application of staging/);
  }
});

test('without the application, no identity is made', () => {
  const r = identity('production', { ...afterStaging(), apps: [staging.app] });
  assert.notEqual(r.status, 0);
  assert.deepEqual(r.state.identities, afterStaging().identities);
});

test('without a GitHub environment that has a reviewer nobody can bypass and allows only the branch main, no identity is made', () => {
  for (const github of [null, { rules: ['branch_policy'], branches: ['branch:main'] }, { rules: ['required_reviewers'], branches: [] },
    { rules: ['required_reviewers', 'branch_policy'], branches: ['tag:main'] },
    { rules: ['required_reviewers', 'branch_policy', 'admins_may_bypass'], branches: ['branch:main'] },
    { rules: ['required_reviewers', 'branch_policy'], branches: ['branch:main', 'branch:other'] }]) {
    const r = identity('production', { ...afterStaging(), github });
    assert.notEqual(r.status, 0, JSON.stringify(github));
    assert.deepEqual(r.state.identities, afterStaging().identities, JSON.stringify(github));
  }
});
