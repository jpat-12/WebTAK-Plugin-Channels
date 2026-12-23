// What the panel sends to the server and when. The page is a minimal stand-in, not a browser.
import test from 'node:test';
import assert from 'node:assert/strict';

// A choice left behind in the browser by version 0.1.1, older than the one made in ATAK since.
const store = new Map([
  ['watc.channel-prefs.v1', JSON.stringify({ 'https://tak.example.org': { Alpha: true, 'Alpha|OUT': true } })],
]);
globalThis.localStorage = { getItem: (k) => store.get(k) ?? null, setItem: (k, v) => store.set(k, v) };
globalThis.location = { origin: 'https://tak.example.org' };
const { ChannelsPanel } = await import('../plugin/src/ui.js');

const element = () => ({ innerHTML: '', textContent: '', classList: { add() {}, remove() {} } });

function openPanel(server) {
  const calls = [];
  const button = element();
  const panel = Object.assign(Object.create(ChannelsPanel.prototype), {
    host: { querySelector: () => button },
    body: element(), foot: element(), feed: element(), groups: [], filter: '',
    _render() {},
    api: {
      fetchGroups: async () => { calls.push('read'); return structuredClone(server.groups); },
      pushActiveGroups: async (groups) => { calls.push('send'); server.groups = structuredClone(groups); },
      checkFeed: async () => 'unknown',
    },
  });
  return { panel, calls };
}

const group = (name, active) => ({ name, direction: 'OUT', active });

test('opening shows the server\'s choices and sends nothing, whatever this browser saved before', async () => {
  const server = { groups: [group('Alpha', false), group('Bravo', true)] };   // Alpha turned off in ATAK
  const { panel, calls } = openPanel(server);
  await panel.refresh();
  assert.deepEqual(calls, ['read']);
  assert.deepEqual(panel.groups, [group('Alpha', false), group('Bravo', true)]);
});

test('refresh picks up a change made on another device', async () => {
  const server = { groups: [group('Alpha', true)] };
  const { panel, calls } = openPanel(server);
  await panel.refresh();
  server.groups = [group('Alpha', false)];
  await panel.refresh();
  assert.equal(panel.groups[0].active, false);
  assert.deepEqual(calls, ['read', 'read']);
});

test('flipping a switch sends the choice and keeps nothing in the browser', async () => {
  const server = { groups: [group('Alpha', true), group('Bravo', true)] };
  const { panel, calls } = openPanel(server);
  await panel.refresh();
  const before = [...store];
  await panel._toggle(panel.groups[1], element(), { checked: false });
  assert.deepEqual(calls, ['read', 'send']);
  assert.deepEqual(server.groups, [group('Alpha', true), group('Bravo', false)]);
  assert.deepEqual([...store], before);
});
