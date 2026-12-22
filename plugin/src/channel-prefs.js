// Persists the operator's last-chosen active/inactive state per channel, so it survives
// a WebTAK reload or reconnect.
//
// TAK Server saves the choices per username, but applies them to WebTAK's session only
// when its group-cache setting is on, and an admin or another device can change them.
// This is the local memory the panel re-applies when it opens.
//
// Keyed by takServerBase (or the page origin if blank), then by channel name and
// direction: TAK Server lists a two-way channel as separate IN and OUT entries with their
// own switches, so turning one off must not turn the other off on the next refresh.

const PREFS_STORAGE_KEY = 'watc.channel-prefs.v1';

function loadPrefs() {
  try { return JSON.parse(localStorage.getItem(PREFS_STORAGE_KEY) || '{}'); }
  catch { return {}; }
}

let prefs = loadPrefs();

function scopeKey(base) {
  const origin = (base || (typeof location !== 'undefined' ? location.origin : '')).trim().replace(/\/+$/, '');
  return origin || 'default';
}

const entryKey = (name, direction) => `${name}|${(direction || '').toUpperCase()}`;
const has = (obj, key) => Object.prototype.hasOwnProperty.call(obj, key);

/** @returns {boolean|null} the saved preference, or null if the operator never toggled this channel. */
export function getSavedActive(base, name, direction) {
  const saved = prefs[scopeKey(base)] || {};
  const key = entryKey(name, direction);
  if (has(saved, key)) return saved[key];
  return has(saved, name) ? saved[name] : null;   // saved by 0.1.1 or older, name only
}

export function saveActive(base, name, direction, active) {
  const key = scopeKey(base);
  prefs = { ...prefs, [key]: { ...(prefs[key] || {}), [entryKey(name, direction)]: active } };
  try { localStorage.setItem(PREFS_STORAGE_KEY, JSON.stringify(prefs)); } catch { /* private mode / quota */ }
}
