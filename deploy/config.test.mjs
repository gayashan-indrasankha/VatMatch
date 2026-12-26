import { test } from 'node:test';
import assert from 'node:assert/strict';
import { load, settings, render } from './config.mjs';

const all = () => ({
  staging: {
    location: 'southeastasia',
    env: { A: 'x', B: 'plain' },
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
  const e = all().staging;
  e.env.B = 'plain';
  assert.deepEqual(settings(e), ['A=x', 'B=plain', 'PASSWORD=secretref:db-password']);
});

test('a line break in a name or a value is refused, because release.sh would read a second setting', () => {
  for (const [k, v] of [['B', 'x\nSPRING_PROFILES_ACTIVE=local'], ['B', 'x\r'], ['C\nD', 'x']]) {
    const e = all().staging;
    e.env[k] = v;
    assert.throws(() => settings(e), /line break/, JSON.stringify([k, v]));
    assert.throws(() => render(e, 'ghcr.io/o/n@sha256:x', '/id'), /line break/);
  }
  const e = all().staging;
  e.secretEnv.PASSWORD = 'db\npassword';
  assert.throws(() => settings(e), /line break/);
});

test('quotes and colons in a value cannot add a key to the YAML', () => {
  const e = all().staging;
  e.env.B = 'name: injected # "x"';
  const text = render(e, 'ghcr.io/o/n@sha256:x', '/id');
  assert.ok(text.includes('value: "name: injected # \\"x\\""'));
  assert.ok(!/^\s*name: injected/m.test(text));
});
