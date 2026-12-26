// Gets the signed-in WebTAK user a TAK client certificate the way ATAK enrolls, with
// the private key kept by the cert broker plugin on the TAK Server (see cert-broker.js):
//
//   1. GET  /Marti/api/tls/config            the subject fields TAK Server requires
//   2. broker "begin"                        broker makes the key pair, returns only a CSR
//   3. POST /Marti/api/tls/signClient/v2     this page asks TAK Server to sign that CSR,
//                                            as the signed-in user. TAK Server refuses
//                                            unless the CSR's CN is that user, which is
//                                            what proves to the broker who we are.
//                                            ?version= makes it add the "channels" EKU,
//                                            without which TAK Server ignores channel
//                                            choices made with the cert.
//   4. broker "complete"                     broker checks the cert, stores it, and
//                                            returns a session token kept in localStorage
//
// Step 3 first tries the WebTAK session cookie. If TAK Server wants HTTP Basic instead,
// askPassword() collects the password once; it is sent with that one request and never
// stored. The browser may show its own sign-in box instead, which works the same way.

import { brokerCall } from './cert-broker.js';
import { apiBase } from './marti-groups.js';

const SESSIONS_KEY = 'watc.cert-sessions.v1';


function scope(base, username) {
  const origin = apiBase(base) || (typeof location !== 'undefined' ? location.origin : '');
  return `${origin}|${username.toLowerCase()}`;
}

function loadSessions() {
  try { return JSON.parse(localStorage.getItem(SESSIONS_KEY) || '{}'); } catch { return {}; }
}

export function getSavedToken(base, username) {
  return loadSessions()[scope(base, username)] || null;
}

function saveToken(base, username, token) {
  const all = loadSessions();
  if (token) all[scope(base, username)] = token;
  else delete all[scope(base, username)];
  try { localStorage.setItem(SESSIONS_KEY, JSON.stringify(all)); } catch { /* private mode */ }
}

export function clearToken(base, username) {
  saveToken(base, username, null);
}

/** Parses TAK Server's <certificateConfig><nameEntries><nameEntry name= value=/>… XML. */
export function parseNameEntries(xmlText) {
  const doc = new DOMParser().parseFromString(xmlText, 'application/xml');
  if (doc.getElementsByTagName('parsererror').length) {
    throw new Error('TAK Server returned an unreadable certificate config.');
  }
  return Array.from(doc.getElementsByTagNameNS('*', 'nameEntry')).map((el) => ({
    name: el.getAttribute('name'),
    value: el.getAttribute('value'),
  }));
}

async function fetchTlsConfig(base, authHeader) {
  const res = await fetch(`${apiBase(base)}/Marti/api/tls/config`, {
    credentials: 'same-origin',
    headers: { Accept: 'application/xml', ...(authHeader ? { Authorization: authHeader } : {}) },
  });
  if (res.status === 401 || res.status === 403) return { authFailed: true };
  if (!res.ok) throw new Error(`Certificate config: HTTP ${res.status}`);
  return { entries: parseNameEntries(await res.text()) };
}

async function signClient(base, csr, clientUid, version, authHeader) {
  const qs = new URLSearchParams({ version });
  if (clientUid) qs.set('clientUid', clientUid);
  const res = await fetch(`${apiBase(base)}/Marti/api/tls/signClient/v2?${qs}`, {
    method: 'POST',
    credentials: 'same-origin',
    headers: {
      'Content-Type': 'text/plain',
      Accept: 'application/json',
      ...(authHeader ? { Authorization: authHeader } : {}),
    },
    body: csr,
  });
  if (res.status === 401 || res.status === 403) return { authFailed: true };
  if (!res.ok) {
    throw new Error(`TAK Server would not sign the certificate (HTTP ${res.status}). ` +
      'Check that the TAK username in Channels settings matches your login.');
  }
  return { signed: await res.json() };
}

function basic(username, password) {
  const bytes = new TextEncoder().encode(`${username}:${password}`);
  return `Basic ${btoa(String.fromCharCode(...bytes))}`;
}

/**
 * Returns the broker session for this user, enrolling first if there is none or the
 * certificate is within the broker's renewal window (7 days, as CloudTAK does).
 *
 * @param {object} o
 * @param {string} o.base         takServerBase ('' = same origin)
 * @param {string} o.username     the signed-in TAK username
 * @param {string} [o.clientUid]  WebTAK's clientSeed, recorded with the cert like ATAK's device UID
 * @param {string} o.version      sent as ?version=, which turns on the channels EKU
 * @param {() => Promise<string|null>} o.askPassword
 * @param {(msg: string) => void} [o.onProgress]
 * @returns {Promise<{token: string, notAfter: string, channels: boolean}>}
 */
export async function ensureCertificate({ base, username, clientUid, version, askPassword, onProgress = () => {} }) {
  const saved = getSavedToken(base, username);
  if (saved) {
    const st = await brokerCall(base, 'status', { username, token: saved });
    if (st.enrolled && !st.renewSoon) return { token: saved, notAfter: st.notAfter, channels: st.channels };
  }

  onProgress('Requesting a certificate…');
  let auth = null;
  let cfg = await fetchTlsConfig(base, null);
  if (cfg.authFailed) {
    auth = await passwordAuth(base, username, askPassword);
    cfg = await fetchTlsConfig(base, auth);
    if (cfg.authFailed) throw new Error('TAK Server did not accept that password.');
  }

  const { csr } = await brokerCall(base, 'begin', { username }, { nameEntries: cfg.entries });

  let signed = await signClient(base, csr, clientUid, version, auth);
  if (signed.authFailed && !auth) {
    auth = await passwordAuth(base, username, askPassword);
    signed = await signClient(base, csr, clientUid, version, auth);
  }
  if (signed.authFailed) throw new Error('TAK Server did not accept that password.');

  const done = await brokerCall(base, 'complete', { username }, signed.signed);
  saveToken(base, username, done.token);
  return { token: done.token, notAfter: done.notAfter, channels: done.channels };
}

// The password only ever goes to the server this page came from. takServerBase is a
// developer setting kept in localStorage, so it can't be trusted with a password.
function sameOriginAsPage(base) {
  const b = apiBase(base);
  if (!b || typeof location === 'undefined') return true;
  try { return new URL(b, location.href).origin === location.origin; } catch { return false; }
}

async function passwordAuth(base, username, askPassword) {
  if (!sameOriginAsPage(base)) {
    throw new Error('Certificates can only be requested from the TAK Server this page was loaded from.');
  }
  const password = await askPassword();
  if (!password) throw new Error('A password is needed to get a certificate.');
  return basic(username, password);
}
