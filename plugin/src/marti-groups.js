// Client for TAK Server's Marti group-membership API — the same endpoints ATAK's
// Channels manager uses under the hood:
//
//   GET /Marti/api/groups/all?useCache=true      -> every group (aka "channel") the
//                                                    user is a member of, each with an
//                                                    `active` flag from the user's saved
//                                                    choices (useCache=true is what ATAK
//                                                    and CloudTAK send).
//   PUT /Marti/api/groups/active?clientUid=<uid>  -> re-sends the (possibly modified)
//                                                    group list; the server saves each
//                                                    group's active flag for the USER.
//
// What the PUT does, from TAK Server's source (SubscriptionApi.doSetActiveGroups): it
// stores the choice per username, re-authenticates that user's streaming (ATAK-style)
// connections, and, only when `clientUid` is present, sends a "groups changed" message
// to the user's other devices, skipping the one with that clientUid. So clientUid does
// not pick which connection changes; it names the caller, as ATAK does with its device
// UID (SetActiveServerGroupsOperation). WebTAK's equivalent is
// `window.WebTAK.user.getUser().clientSeed`.
//
// WebTAK's own map feed is a web (OAuth) connection. TAK Server only filters it by
// these choices when CoreConfig's <auth> has oauthUseGroupCache="true".
//
// A "group" here is a TAK Server broadcast/data-sync group (Blue, __ANON__, a mission's
// group, etc) — this is the server-side mechanism ATAK's Channels UI toggles, distinct
// from CloudTAK "Missions". Toggling a group off stops CoT tagged with it from being
// sent/received on this connection; it does not delete or unsubscribe anything server-side.
//
// Responses are wrapped in TAK Server's generic ApiResult envelope:
//   { "version": "3", "type": "com.bbn.marti.remote.groups.Group", "data": [ ... ], "nodeId": "..." }
// but callers here always get back the plain array.

export function apiBase(base) {
  const b = (base || '').trim().replace(/\/+$/, '');
  return b || ''; // '' = relative to current origin, e.g. fetch('/Marti/api/groups/all')
}

// Returns null outside a real WebTAK page (e.g. the standalone demo), where there's no
// clientUid to send and the server-side effect being modeled doesn't apply anyway.
export function currentClientUid() {
  try {
    return (window.WebTAK && window.WebTAK.user && window.WebTAK.user.getUser().clientSeed) || null;
  } catch {
    return null;
  }
}

async function req(base, path, opts = {}) {
  const url = `${apiBase(base)}${path}`;
  const res = await fetch(url, {
    credentials: 'same-origin',
    headers: { Accept: 'application/json', ...(opts.headers || {}) },
    ...opts,
  });
  if (!res.ok) {
    if (res.status === 401 || res.status === 403) {
      throw new Error(`Not authenticated to this TAK server (HTTP ${res.status}). Sign in to WebTAK first.`);
    }
    throw new Error(`${path} -> HTTP ${res.status}`);
  }
  // PUT /Marti/api/groups/active returns 200 with an empty body on real TAK Server —
  // res.json() throws "Unexpected end of JSON input" on that, even though the request
  // succeeded. Read as text first and only parse if there's actually something there.
  const text = await res.text();
  return text ? JSON.parse(text) : null;
}

/** @returns {Promise<Array<{name:string, direction:string, type:string, bitpos:number, created:string, active:boolean}>>} */
export async function fetchGroups(base) {
  const json = await req(base, '/Marti/api/groups/all?useCache=true');
  const data = Array.isArray(json) ? json : json.data;
  if (!Array.isArray(data)) throw new Error('Unexpected response shape from /Marti/api/groups/all');
  return data;
}

/**
 * Pushes the full, updated group list back to the server so it can diff and apply the
 * new active/inactive state per group. TAK Server matches groups by (name, direction),
 * so send the complete list you got from fetchGroups() with only the flags you changed
 * — not a partial list.
 */
export async function pushActiveGroups(base, groups) {
  const clientUid = currentClientUid();
  const qs = clientUid ? `?clientUid=${encodeURIComponent(clientUid)}` : '';
  return req(base, `/Marti/api/groups/active${qs}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(groups),
  });
}
