import { test } from 'node:test';
import assert from 'node:assert/strict';
import { load, settings, render } from './config.mjs';

const all = () => ({
  staging: {
    location: 'southeastasia',
    env: { A: 'x', B: 'line one\nname: injected' },
    secretEnv: { PASSWORD: 'db-password' },
  },
});

test('a setting that is not filled in stops everything', () => {
  const e = all().staging;
  e.env.A = null;
  assert.throws(() => settings(e), /Not filled in yet.*A/);
  assert.throws(() => render(e, 'ghcr.io/o/n@sha256:x', 'id'), /Not filled in yet/);
});

test('an unknown environment is refused', () => {
  assert.throws(() => load('prod', all()), /no environment called "prod"/);
  assert.throws(() => load('about', { about: 'x' }), /no environment/);
});

test('the secret is a reference, never a value', () => {
  assert.deepEqual(settings(all().staging), ['A=x', 'B=line one\nname: injected', 'PASSWORD=secretref:db-password']);
});

test('a value with a line break cannot add a key to the YAML', () => {
  const text = render(all().staging, 'ghcr.io/o/n@sha256:x', '/id');
  assert.ok(text.includes('value: "line one\\nname: injected"'));
  assert.ok(!/^\s*name: injected/m.test(text));
});
