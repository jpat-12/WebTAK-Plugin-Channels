// Client for the WebTAK Channels Cert Broker, a TAK Server plugin (../../takserver-plugin)
// that holds a TAK client certificate per user and calls TAK Server's groups API with it
// over mutual TLS, the way CloudTAK's server does. A web page can't present a client
// certificate itself, so the certificate has to live server-side.
//
// TAK Server exposes plugins at /Marti/api/plugins/<class>/submit/result on the same
// origin as WebTAK, so this needs no extra host or proxy. The broker's session token
// goes in the query string, never the body: TAK Server logs plugin request bodies.

import { apiBase } from './marti-groups.js';

export const BROKER_CLASS = 'tak.server.plugins.channels.ChannelsCertBroker';

/** Thrown when this TAK Server has no broker plugin running, so callers fall back. */
export class BrokerUnavailableError extends Error {}


/**
 * @param {string} action  ping | begin | complete | status | groups | setGroups | forget
 * @param {object} params  username, token, clientUid (query string)
 * @param {*} body         JSON-serialisable request body
 */
export async function brokerCall(base, action, params, body = {}) {
  const qs = new URLSearchParams({ action });
  for (const [k, v] of Object.entries(params || {})) {
    if (v !== undefined && v !== null && v !== '') qs.set(k, v);
  }
  let res;
  try {
    res = await fetch(`${apiBase(base)}/Marti/api/plugins/${BROKER_CLASS}/submit/result?${qs}`, {
      method: 'PUT',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify(body),
    });
  } catch (err) {
    throw new BrokerUnavailableError(`Cert broker unreachable: ${err.message}`);
  }
  // TAK Server answers 500 "result from plugin was null" when the plugin isn't
  // installed or the plugin manager is down; anything that isn't our JSON means the same.
  let json = null;
  try { json = await res.json(); } catch { /* not JSON */ }
  if (!res.ok || !json || typeof json.ok !== 'boolean') {
    throw new BrokerUnavailableError(`Cert broker not available on this server (HTTP ${res.status}).`);
  }
  if (!json.ok) throw new Error(json.error || 'Cert broker error');
  return json;
}
