// The role of the identities for GitHub, one for each environment, may start a new image on the application it is assigned to
// and nothing else.
// The list of five is written out here on purpose: a sixth right, even a harmless looking one, must be a decision made in this file.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const role = JSON.parse(readFileSync(new URL('./deployer-role.json', import.meta.url), 'utf8'));

const ALLOWED = [
  'Microsoft.App/containerApps/read',
  'Microsoft.App/containerApps/write',
  'Microsoft.App/containerApps/revisions/read',
  'Microsoft.App/managedEnvironments/read',
  'Microsoft.App/managedEnvironments/join/action',
];

test('the role has exactly the five allowed actions', () => {
  assert.deepEqual([...role.Actions].sort(), [...ALLOWED].sort());
});

test('the role has no exceptions or data rights', () => {
  assert.deepEqual(role.NotActions, []);
  assert.deepEqual(role.DataActions, []);
  assert.deepEqual(role.NotDataActions, []);
  assert.ok(role.IsCustom);
});

test('the role can be given in the resource group only', () => {
  assert.deepEqual(role.AssignableScopes, ['{{RESOURCE_GROUP_SCOPE}}']);
});

test('none of the five is a delete, a secret, a wildcard, a restart, a change of access or a change of the environment', () => {
  for (const a of ALLOWED) assert.ok(!/delete|secret|\*|restart|authorization|getauthtoken|managedenvironments\/write/i.test(a), a);
});
