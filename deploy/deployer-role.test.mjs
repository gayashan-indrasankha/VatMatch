// The role of the identity for GitHub may start a new image on the staging application and nothing else.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const role = JSON.parse(readFileSync(new URL('./deployer-role.json', import.meta.url), 'utf8'));

// The same rule as the final check of `azure.sh identity`, so that a bad role is found before anything is created.
export const forbidden = (action) => /delete|listsecrets|\*|^microsoft\.authorization/i.test(action);

test('the role has no forbidden action', () => {
  assert.ok(role.Actions.length > 0);
  assert.deepEqual(role.Actions.filter(forbidden), []);
});

test('the role has no wildcard, exceptions or data rights', () => {
  assert.deepEqual(role.NotActions, []);
  assert.deepEqual(role.DataActions, []);
  assert.deepEqual(role.NotDataActions, []);
  assert.ok(role.IsCustom);
});

test('the role can be given in the resource group only', () => {
  assert.deepEqual(role.AssignableScopes, ['{{RESOURCE_GROUP_SCOPE}}']);
});

test('the rule itself finds each kind of forbidden right', () => {
  for (const bad of ['Microsoft.App/containerApps/delete', 'Microsoft.App/containerApps/listSecrets/action', '*', 'Microsoft.App/containerApps/*/action',
    'Microsoft.Authorization/roleAssignments/write']) assert.ok(forbidden(bad), bad);
  assert.ok(!forbidden('Microsoft.App/containerApps/write'));
});
