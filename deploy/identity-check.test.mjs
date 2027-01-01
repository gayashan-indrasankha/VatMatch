// "azure.sh identity" must fail for anything wider than one application and the shared environment for each identity.
// All names are made up.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { problemsWith } from './identity-check.mjs';

const GROUP = '/subscriptions/s/resourceGroups/g';
const ENV = `${GROUP}/providers/Microsoft.App/managedEnvironments/e`;
const app = (name) => `${GROUP}/providers/Microsoft.App/containerApps/app-${name}`;
const good = () => {
  const read = (name, subject) => ({
    assignments: [app(name), ENV].map((scope) => ({ role: 'deployer', scope })),
    credentials: [{ name: `github-${name}`, subject, issuer: 'https://token.actions.githubusercontent.com', audiences: ['api://AzureADTokenExchange'] }],
    scopes: [app(name), ENV],
  });
  return {
    role: { Name: 'deployer', Actions: ['a/read', 'a/write'] },
    definition: { actions: ['a/write', 'a/read'], notActions: [], dataActions: [], notDataActions: [], scopes: [GROUP] },
    groupScope: GROUP,
    environments: {
      staging: { identity: 'id-staging', app: 'app-staging', subject: 'main' },
      production: { identity: 'id-production', app: 'app-production', subject: 'env' },
    },
    read: { staging: read('staging', 'main'), production: read('production', 'env') },
  };
};
const give = (g, who, scope) => g.read[who].assignments.push({ role: 'deployer', scope });

test('two identities, each with its own application, the shared environment and one credential, pass', () => {
  assert.deepEqual(problemsWith(good()), []);
});

test('staging alone passes while production has no identity yet', () => {
  const g = good();
  delete g.read.production;
  assert.deepEqual(problemsWith(g), []);
});

test('fails: the identity of staging has rights on production', () => {
  const g = good();
  give(g, 'staging', app('production'));
  assert.match(problemsWith(g).join('; '), /identity of staging has rights on the application of production/);
});

test('fails: the identity of production has rights on staging', () => {
  const g = good();
  give(g, 'production', app('staging'));
  assert.match(problemsWith(g).join('; '), /identity of production has rights on the application of staging/);
});

const wider = {
  'one more action': [(g) => g.definition.actions.push('a/delete'), /actions in Azure/],
  'a data action': [(g) => g.definition.dataActions.push('x'), /dataActions is not empty/],
  'a wider assignable scope': [(g) => { g.definition.scopes = ['/subscriptions/s']; }, /outside the resource group/],
  'an assignment on the group': [(g) => give(g, 'staging', GROUP), /scopes of the identity of staging are not exactly/],
  'another role': [(g) => { g.read.production.assignments[0].role = 'Contributor'; }, /identity of production has another role/],
  'a missing assignment': [(g) => g.read.production.assignments.pop(), /scopes of the identity of production are not exactly/],
  'a second credential': [(g) => g.read.production.credentials.push({ ...g.read.staging.credentials[0] }), /credentials of the identity of production are not exactly/],
  'the branch as subject of production': [(g) => { g.read.production.credentials[0].subject = 'main'; }, /identity of production has a credential with another subject/],
  'another issuer': [(g) => { g.read.staging.credentials[0].issuer = 'https://elsewhere.invalid'; }, /another issuer/],
  'another audience': [(g) => g.read.staging.credentials[0].audiences.push('api://other'), /another audience/],
  'one identity for both': [(g) => { g.environments.production.identity = 'ID-staging'; }, /same identity/],
  'nothing at all': [(g) => { g.read = {}; }, /no identity was read/],
};
for (const [what, [change, message]] of Object.entries(wider)) {
  test(`fails: ${what}`, () => {
    const g = good();
    change(g);
    assert.match(problemsWith(g).join('; '), message);
  });
}
