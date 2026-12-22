// Chooses how the panel reads and writes channels:
//   - 'cert':    through the cert broker TAK Server plugin, with the user's own TAK
//                client certificate (the CloudTAK model; see cert-broker.js)
//   - 'session': straight to TAK Server with the WebTAK session cookie (marti-groups.js)
// Cert mode is used when the server has the broker and the user can enroll; anything
// else falls back to session mode so Channels keeps working.

// No `as` renames: build.js concatenates modules, so imports must keep their names.
import { fetchGroups, pushActiveGroups, currentClientUid, checkFeedFollowsChoices } from './marti-groups.js';
import { brokerCall, BrokerUnavailableError } from './cert-broker.js';
import { ensureCertificate, clearToken } from './enrollment.js';
import { getConfig, setConfig, PLUGIN_VERSION } from './config.js';

/** The TAK username: the settings override, else WebTAK's user model. */
export function currentUsername() {
  const { username } = getConfig();
  if (username) return username.trim();
  try {
    const u = window.WebTAK && window.WebTAK.user && window.WebTAK.user.getUser();
    return (u && (u.username || u.userName || u.name) || '').trim();
  } catch {
    return '';
  }
}

class ChannelsApi {
  constructor() {
    this.mode = null;          // 'cert' | 'session' once ready
    this.status = { kind: 'working', text: 'Checking for a certificate…' };
    this._ready = null;
    this._ui = { onStatus: () => {}, askPassword: async () => null, askUsername: async () => null };
  }

  /** The panel registers its prompts and status display here on every mount. */
  attach(ui) {
    this._ui = { ...this._ui, ...ui };
    this._ui.onStatus(this.status);
  }

  ready() {
    if (!this._ready) this._ready = this._init();
    return this._ready;
  }

  /** Forget the outcome and try cert mode again (the panel's Retry button). */
  retry() {
    this._ready = null;
    return this.ready();
  }

  _setStatus(status) {
    this.status = status;
    this._ui.onStatus(status);
  }

  async _init() {
    const { takServerBase, certMode } = getConfig();
    if (certMode === 'off') {
      this.mode = 'session';
      this._setStatus({ kind: 'session', text: 'Using your WebTAK session (certificate mode is off).' });
      return;
    }
    try {
      // Find out whether this server has the broker before asking the user anything.
      await brokerCall(takServerBase, 'ping', {});
      let username = currentUsername();
      if (!username) {
        username = ((await this._ui.askUsername()) || '').trim();
        if (username) setConfig({ username });
      }
      if (!username) throw new Error('No TAK username, so no certificate.');
      this.username = username;
      this._setStatus({ kind: 'working', text: 'Checking for a certificate…' });
      const cert = await ensureCertificate({
        base: takServerBase,
        username,
        clientUid: currentClientUid(),
        version: PLUGIN_VERSION,
        askPassword: () => this._ui.askPassword(username),
        onProgress: (text) => this._setStatus({ kind: 'working', text }),
      });
      this.token = cert.token;
      this.mode = 'cert';
      const until = new Date(cert.notAfter).toLocaleDateString();
      this._setStatus(cert.channels
        ? { kind: 'cert', text: `Certificate for ${username}, valid until ${until}.` }
        : { kind: 'warn', text: `Certificate for ${username} (until ${until}) has no channels flag, so TAK Server may ignore channel changes made with it.` });
    } catch (err) {
      this.mode = 'session';
      if (err instanceof BrokerUnavailableError) {
        this._setStatus({ kind: 'session', text: 'Using your WebTAK session (this server has no cert broker).' });
      } else {
        this._setStatus({ kind: 'error', text: `No certificate: ${err.message} Using your WebTAK session.`, retry: true });
      }
    }
  }

  async fetchGroups() {
    await this.ready();
    const { takServerBase } = getConfig();
    if (this.mode !== 'cert') return fetchGroups(takServerBase);
    const res = await this._brokerWithRenew('groups', {});
    const data = Array.isArray(res.data) ? res.data : res.data && res.data.data;
    if (!Array.isArray(data)) throw new Error('Unexpected group list from the cert broker');
    return data;
  }

  async pushActiveGroups(groups) {
    await this.ready();
    const { takServerBase } = getConfig();
    if (this.mode !== 'cert') return pushActiveGroups(takServerBase, groups);
    return this._brokerWithRenew('setGroups', { clientUid: currentClientUid() }, groups);
  }

  /**
   * Whether WebTAK's own map feed follows the choices just pushed. Always asked over the
   * WebTAK session, in both modes, because that session is what feeds the map.
   */
  checkFeed(groups) {
    return checkFeedFollowsChoices(getConfig().takServerBase, groups);
  }

  // If the broker no longer honours our token (cert expired, revoked, or the broker's
  // store was reset), enroll again once and repeat the call.
  async _brokerWithRenew(action, params, body) {
    const { takServerBase } = getConfig();
    const call = () => brokerCall(takServerBase, action, { username: this.username, token: this.token, ...params }, body);
    try {
      return await call();
    } catch (err) {
      if (err instanceof BrokerUnavailableError || !/enroll again/.test(err.message)) throw err;
      clearToken(takServerBase, this.username);
      await this.retry();
      if (this.mode !== 'cert') throw err;
      return call();
    }
  }

}

let shared = null;

/** One per page, so reopening the drawer doesn't enroll again. */
export function getChannelsApi() {
  if (!shared) shared = new ChannelsApi();
  return shared;
}
