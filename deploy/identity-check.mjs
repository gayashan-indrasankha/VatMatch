// The last step of "azure.sh identity": compares what Azure says with what each identity for GitHub is meant to have.
// Use:  node deploy/identity-check.mjs <folder> <environment>...     the environments whose identity exists
// azure.sh writes what it read into the folder: definition.json, and for each environment <name>.assignments.json,
// <name>.credentials.json and <name>.scopes (one per line). GROUP_SCOPE is the resource group.
// Anything missing and anything wider is a FAIL. An identity may reach its own application and the Container Apps environment.
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { load, names } from './config.mjs';

const same = (x, y) => JSON.stringify([...(x ?? [])].map((v) => v.toLowerCase()).sort()) === JSON.stringify([...(y ?? [])].map((v) => v.toLowerCase()).sort());

// environments: name -> { identity, app, subject } for all of environments.json. read: name -> { assignments, credentials,
// scopes } for those whose identity exists in Azure.
export function problemsWith({ role, definition, groupScope, environments, read }) {
  const found = definition ?? {};
  const problems = [];
  if (!same(found.actions, role.Actions)) problems.push(`the actions in Azure are not those of deployer-role.json: ${JSON.stringify(found.actions)}`);
  for (const k of ['notActions', 'dataActions', 'notDataActions']) if ((found[k] ?? []).length) problems.push(`${k} is not empty`);
  if (!same(found.scopes, [groupScope])) problems.push(`the role can be assigned outside the resource group: ${JSON.stringify(found.scopes)}`);
  const identities = Object.values(environments).map((e) => e.identity.toLowerCase());
  if (new Set(identities).size !== identities.length) problems.push('two environments have the same identity');
  if (!Object.keys(read).length) problems.push('no identity was read');
  for (const [name, { assignments, credentials, scopes }] of Object.entries(read)) {
    const of = `the identity of ${name}`;
    for (const r of assignments) {
      if (r.role !== role.Name) problems.push(`${of} has another role: ${r.role} on ${r.scope}`);
      for (const [other, e] of Object.entries(environments)) {
        if (other !== name && r.scope.toLowerCase().endsWith(`/containerapps/${e.app.toLowerCase()}`)) {
          problems.push(`${of} has rights on the application of ${other}`);
        }
      }
    }
    const wanted = [...new Set(scopes.map((s) => s.toLowerCase()))];
    if (!wanted.length || !same(assignments.map((r) => r.scope), wanted)) {
      problems.push(`the scopes of ${of} are not exactly its application and the environment: ${JSON.stringify(assignments.map((r) => r.scope))}`);
    }
    // A credential is a way in, so one more of them is wider too.
    if (!same(credentials.map((c) => c.name), [`github-${name}`])) {
      problems.push(`the federated credentials of ${of} are not exactly github-${name}: ${JSON.stringify(credentials.map((c) => c.name))}`);
    }
    for (const c of credentials) {
      if (c.subject !== environments[name].subject) problems.push(`${of} has a credential with another subject: ${c.subject}`);
      if (c.issuer !== 'https://token.actions.githubusercontent.com') problems.push(`${of} has a credential with another issuer: ${c.issuer}`);
      if (JSON.stringify(c.audiences) !== '["api://AzureADTokenExchange"]') problems.push(`${of} has a credential with another audience: ${JSON.stringify(c.audiences)}`);
    }
  }
  return problems;
}

function main() {
  const [folder, ...checked] = process.argv.slice(2);
  const text = (file) => readFileSync(join(folder, file), 'utf8');
  const role = JSON.parse(readFileSync(new URL('./deployer-role.json', import.meta.url), 'utf8'));
  const problems = problemsWith({
    role,
    definition: JSON.parse(text('definition.json')),
    groupScope: process.env.GROUP_SCOPE,
    environments: Object.fromEntries(names().map((n) => [n, { identity: load(n).identity, app: load(n).app, subject: load(n).oidcSubject }])),
    read: Object.fromEntries(checked.map((n) => [n, {
      assignments: JSON.parse(text(`${n}.assignments.json`)),
      credentials: JSON.parse(text(`${n}.credentials.json`)),
      scopes: text(`${n}.scopes`).split(/\r?\n/).filter(Boolean),
    }])),
  });
  if (problems.length) { console.error(`FAIL ${problems.join('; ')}`); return 1; }
  console.log(`ok exactly ${role.Name} with ${role.Actions.length} actions: ${checked.map((n) => `the identity of ${n} for ${n} only`).join(', ')}`);
  return 0;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) process.exitCode = main();
