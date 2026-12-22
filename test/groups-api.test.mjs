// The TAK Server groups API calls, against a small stand-in for TAK Server's behaviour as
// its public source describes it (SubscriptionApi, GroupsApi, OAuthAuthenticator).
// All group names are made up.
import test from 'node:test';
import assert from 'node:assert/strict';
import { fetchGroups, pushActiveGroups, checkFeedFollowsChoices } from '../plugin/src/marti-groups.js';

const group = (name, direction, active = true) => ({ name, direction, active, type: 'SYSTEM', bitpos: 1, created: '2026-01-01' });

/** @param {{oauthUseGroupCache?: boolean, admin?: boolean}} server */
function mockServer({ oauthUseGroupCache = false, admin = false } = {}) {
  const members = [group('Alpha', 'IN'), group('Alpha', 'OUT'), group('Bravo', 'IN'), group('Bravo', 'OUT')];
  const state = { saved: null, calls: [] };
  globalThis.window = { WebTAK: { user: { getUser: () => ({ clientSeed: 'web uid/1' }) } } };
  globalThis.fetch = async (url, opts = {}) => {
    const u = new URL(url, 'https://tak.example.org');
    state.calls.push({ method: opts.method || 'GET', path: u.pathname, query: u.searchParams, opts });
    if (opts.method === 'PUT') {
      state.saved = JSON.parse(opts.body);
      return new Response('', { status: 200 });
    }
    let data;
    if (admin) data = members;
    else if (u.searchParams.get('useCache') === 'true') data = state.saved || members;
    else data = (oauthUseGroupCache && state.saved ? state.saved.filter((g) => g.active) : members).filter((g) => g.direction === 'OUT');
    return Response.json({ version: '3', type: 'com.bbn.marti.remote.groups.Group', data });
  };
  return state;
}

const turnOff = async (name) => {
  const groups = (await fetchGroups('')).map((g) => ({ ...g, active: g.name !== name }));
  await pushActiveGroups('', groups);
  return groups;
};

test('fetchGroups asks for the saved choices and unwraps the envelope', async () => {
  const server = mockServer();
  assert.equal((await fetchGroups('')).length, 4);
  assert.equal(server.calls[0].path, '/Marti/api/groups/all');
  assert.equal(server.calls[0].query.get('useCache'), 'true');
  assert.equal(server.calls[0].opts.credentials, 'same-origin');
});

test('fetchGroups rejects an unexpected answer and explains a 401', async () => {
  globalThis.fetch = async () => Response.json({ data: 'nope' });
  await assert.rejects(fetchGroups(''), /Unexpected response shape/);
  globalThis.fetch = async () => new Response('', { status: 401 });
  await assert.rejects(fetchGroups(''), /Sign in to WebTAK/);
});

test('pushActiveGroups sends the whole list with WebTAK\'s uid and accepts an empty body', async () => {
  const server = mockServer();
  const groups = await turnOff('Bravo');
  const put = server.calls.at(-1);
  assert.equal(put.method, 'PUT');
  assert.equal(put.path, '/Marti/api/groups/active');
  assert.equal(put.query.get('clientUid'), 'web uid/1');
  assert.deepEqual(JSON.parse(put.opts.body), groups);
});

test('pushActiveGroups leaves clientUid out when WebTAK has none', async () => {
  const server = mockServer();
  globalThis.window = {};
  await pushActiveGroups('', []);
  assert.equal(server.calls[0].query.has('clientUid'), false);
});

test('pushActiveGroups fails on an HTTP error', async () => {
  globalThis.fetch = async () => new Response('', { status: 500 });
  await assert.rejects(pushActiveGroups('', []), /HTTP 500/);
});

test('feed check: applied when the server uses the saved choices for WebTAK', async () => {
  mockServer({ oauthUseGroupCache: true });
  assert.equal(await checkFeedFollowsChoices('', await turnOff('Bravo')), 'applied');
});

test('feed check: ignored when the server saves the choice but keeps the group in use', async () => {
  mockServer({ oauthUseGroupCache: false });
  assert.equal(await checkFeedFollowsChoices('', await turnOff('Bravo')), 'ignored');
});

test('feed check: unknown for an admin, who is always shown every group', async () => {
  mockServer({ admin: true });
  assert.equal(await checkFeedFollowsChoices('', await turnOff('Bravo')), 'unknown');
});

test('feed check: unknown when nothing the user receives is off', async () => {
  const server = mockServer();
  assert.equal(await checkFeedFollowsChoices('', [group('Alpha', 'OUT'), group('Alpha', 'IN', false)]), 'unknown');
  assert.equal(server.calls.length, 0);
});

test('feed check: unknown, not an error, when the server does not answer', async () => {
  globalThis.fetch = async () => { throw new TypeError('network'); };
  assert.equal(await checkFeedFollowsChoices('', [group('Alpha', 'OUT', false)]), 'unknown');
});
