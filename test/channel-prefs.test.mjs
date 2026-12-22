import test from 'node:test';
import assert from 'node:assert/strict';

const store = new Map([
  ['watc.channel-prefs.v1', JSON.stringify({ 'https://tak.example.org': { Legacy: false } })],
]);
globalThis.localStorage = { getItem: (k) => store.get(k) ?? null, setItem: (k, v) => store.set(k, v) };
const { getSavedActive, saveActive } = await import('../plugin/src/channel-prefs.js');
const BASE = 'https://tak.example.org';

test('a channel nobody toggled has no saved choice', () => {
  assert.equal(getSavedActive(BASE, 'Alpha', 'OUT'), null);
  assert.equal(getSavedActive(BASE, 'constructor', 'OUT'), null);
});

test('turning receive off does not turn send off', () => {
  saveActive(BASE, 'Alpha', 'OUT', false);
  assert.equal(getSavedActive(BASE, 'Alpha', 'OUT'), false);
  assert.equal(getSavedActive(BASE, 'Alpha', 'IN'), null);
  assert.equal(getSavedActive('https://other.example.org', 'Alpha', 'OUT'), null);
});

test('choices saved by older versions, by name only, still apply until changed', () => {
  assert.equal(getSavedActive(BASE, 'Legacy', 'OUT'), false);
  saveActive(BASE, 'Legacy', 'OUT', true);
  assert.equal(getSavedActive(BASE, 'Legacy', 'OUT'), true);
  assert.equal(getSavedActive(BASE, 'Legacy', 'IN'), false);
});
