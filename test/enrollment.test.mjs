// Certificate enrollment from the page. The servers and the user here are made up.
import test from 'node:test';
import assert from 'node:assert/strict';
import { ensureCertificate } from '../plugin/src/enrollment.js';

function setUp() {
  const calls = [];
  globalThis.location = { origin: 'https://tak.example.org', href: 'https://tak.example.org/webtak/' };
  globalThis.localStorage = { getItem: () => null, setItem: () => {} };
  globalThis.fetch = async (url, opts = {}) => {
    calls.push({ url: String(url), headers: opts.headers || {} });
    return new Response('', { status: 401 });   // every server here wants a password
  };
  return calls;
}

test('the password is never asked for, or sent, when takServerBase is another server', async () => {
  const calls = setUp();
  let asked = 0;
  await assert.rejects(
    ensureCertificate({
      base: 'https://elsewhere.example.net',
      username: 'pat',
      version: '0.0.0',
      askPassword: async () => { asked += 1; return 'made-up-password'; },
    }),
    /this page was loaded from/,
  );
  assert.equal(asked, 0);
  assert.ok(calls.every((c) => !c.headers.Authorization));
});

test('the password goes to the page\'s own server', async () => {
  const calls = setUp();
  await assert.rejects(
    ensureCertificate({ base: '', username: 'pat', version: '0.0.0', askPassword: async () => 'made-up-password' }),
    /did not accept that password/,
  );
  assert.ok(calls.some((c) => c.headers.Authorization && c.url.startsWith('/Marti/api/tls/config')));
});
