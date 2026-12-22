// The Channels content: a filterable list of TAK Server groups (channels), each with a
// toggle switch that flips its active/inactive state — mirroring ATAK's Channels tool.
//
// This builds directly INTO a given host element rather than creating its own floating
// chrome, so the exact same class works two ways:
//   1. As the content of a REAL WebTAK docked side drawer (see ../index.js), whose
//      `mount(container)`/`unmount(container)` contract (confirmed by reading WebTAK's
//      own Drawer class out of its bundled source) just needs a plain DOM element to
//      fill — no React required.
//   2. Inside the floating-panel fallback (./floating-panel.js) used when running
//      standalone or when WebTAK's drawer API isn't present.
//
// Each toggle applies immediately (optimistic UI update, PUT to the server, revert on
// failure) rather than requiring a separate "Save" step, matching ATAK's behavior.
//
// Reads and writes go through channels-api.js, which uses the user's TAK certificate
// via the cert broker plugin when the server has it, else the WebTAK session. The strip
// under the toolbar shows which, and is where the one-time password prompt appears.

import { getChannelsApi } from './channels-api.js';
import { getConfig } from './config.js';
import { getSavedActive, saveActive } from './channel-prefs.js';

export class ChannelsPanel {
  constructor(host) {
    this.host = host;
    this.groups = [];
    this.filter = '';
    this._loading = false;

    host.classList.add('watc-content');
    host.innerHTML = `
      <div class="watc-toolbar">
        <input class="watc-search" type="text" placeholder="Filter channels…" />
        <button class="watc-refresh">Refresh</button>
      </div>
      <div class="watc-cert"></div>
      <div class="watc-feed" hidden></div>
      <div class="watc-body"><div class="watc-empty">Loading…</div></div>
      <div class="watc-foot"></div>`;
    this.body = host.querySelector('.watc-body');
    this.foot = host.querySelector('.watc-foot');
    this.cert = host.querySelector('.watc-cert');
    this.feed = host.querySelector('.watc-feed');

    this.api = getChannelsApi();
    this.api.attach({
      onStatus: (status) => this._renderCert(status),
      askPassword: (username) => this._prompt('password', `TAK Server needs your password once to issue a certificate for ${username}. It is not stored.`),
      askUsername: () => this._prompt('text', 'Your TAK username, for the certificate:'),
    });

    host.querySelector('.watc-refresh').addEventListener('click', () => this.refresh());
    host.querySelector('.watc-search').addEventListener('input', (e) => {
      this.filter = e.target.value.trim().toLowerCase();
      this._render();
    });

    this.refresh();
  }

  async refresh() {
    if (this._loading) return;
    this._loading = true;
    const refreshBtn = this.host.querySelector('.watc-refresh');
    refreshBtn.disabled = true;
    this.body.innerHTML = `<div class="watc-empty">Loading…</div>`;
    try {
      const { takServerBase } = getConfig();
      this.groups = await this.api.fetchGroups();
      await this._reconcileSavedPrefs(takServerBase);
      this._render();
      this._checkFeed();
    } catch (err) {
      this.body.innerHTML = `<div class="watc-error">${escapeHtml(err.message)}</div>`;
    } finally {
      this._loading = false;
      refreshBtn.disabled = false;
    }
  }

  // A fresh connection resets every group to the server's default active state, which
  // drops whatever the operator previously chose. Re-apply any saved preference that
  // disagrees with what the server just handed back, in one PUT, before rendering —
  // so the panel never flashes the server default before snapping to the saved state.
  async _reconcileSavedPrefs(takServerBase) {
    let changed = false;
    this.groups.forEach((g) => {
      const saved = getSavedActive(takServerBase, g.name, g.direction);
      if (saved !== null && saved !== g.active) {
        g.active = saved;
        changed = true;
      }
    });
    if (!changed) return;
    try {
      await this.api.pushActiveGroups(this.groups);
    } catch {
      // Best effort — the panel still shows the intended state; a later refresh/toggle retries.
    }
  }

  // The server accepts a toggle even when it won't apply it to WebTAK's own feed, so ask
  // and say so instead of showing "off" for a channel that keeps arriving.
  async _checkFeed() {
    const turn = this._feedTurn = (this._feedTurn || 0) + 1;
    const result = await this.api.checkFeed(this.groups);
    if (turn !== this._feedTurn) return;   // a newer toggle is being checked
    this.feed.hidden = result !== 'ignored';
    this.feed.textContent = result === 'ignored'
      ? 'This server saves your channel choices but does not apply them to WebTAK, so channels you turn off '
        + 'here still show on this map. Ask your TAK Server admin to turn on oauthUseGroupCache, or use '
        + 'ATAK, WinTAK or CloudTAK.'
      : '';
  }

  _render() {
    const rows = this.groups
      .filter((g) => !this.filter || g.name.toLowerCase().includes(this.filter))
      .sort((a, b) => a.name.localeCompare(b.name) || dirRank(a.direction) - dirRank(b.direction));

    this.foot.textContent = `${this.groups.length} channel${this.groups.length === 1 ? '' : 's'}` +
      (this.filter ? ` · ${rows.length} shown` : '');

    if (!rows.length) {
      this.body.innerHTML = `<div class="watc-empty">${this.groups.length ? 'No channels match.' : 'No channels found for this connection.'}</div>`;
      return;
    }

    this.body.innerHTML = '';
    rows.forEach((g) => this.body.appendChild(this._row(g)));
  }

  _row(group) {
    const row = document.createElement('div');
    row.className = 'watc-row';
    const dir = (group.direction || '').toLowerCase();
    const dirClass = dir === 'in' ? 'in' : dir === 'out' ? 'out' : 'both';
    row.innerHTML = `
      <div class="watc-row-main">
        <div class="watc-row-name"></div>
        <div class="watc-row-meta">
          <span class="watc-badge ${dirClass}">${escapeHtml((group.direction || 'BOTH').toUpperCase())}</span>
          ${group.type ? `<span>${escapeHtml(group.type)}</span>` : ''}
        </div>
      </div>
      <label class="watc-switch">
        <input type="checkbox" ${group.active ? 'checked' : ''} />
        <span class="watc-switch-track"></span>
      </label>`;
    row.querySelector('.watc-row-name').textContent = group.name;
    row.querySelector('.watc-row-name').title = group.name;

    const input = row.querySelector('input');
    input.addEventListener('change', () => this._toggle(group, row, input));
    return row;
  }

  async _toggle(group, row, input) {
    const next = input.checked;
    const prev = group.active;
    group.active = next;
    row.classList.add('pending');
    input.disabled = true;
    try {
      await this.api.pushActiveGroups(this.groups);
      saveActive(getConfig().takServerBase, group.name, group.direction, next);
      this._checkFeed();
    } catch (err) {
      group.active = prev;
      input.checked = prev;
      this.foot.textContent = `Failed to update "${group.name}": ${err.message}`;
    } finally {
      row.classList.remove('pending');
      input.disabled = false;
    }
  }

  _renderCert(status) {
    if (this._promptOpen) return;
    this.cert.className = `watc-cert ${status.kind}`;
    this.cert.textContent = status.text;
    if (status.retry) {
      const btn = document.createElement('button');
      btn.className = 'watc-cert-btn';
      btn.textContent = 'Retry';
      btn.addEventListener('click', async () => {
        await this.api.retry();
        this.refresh();
      });
      this.cert.appendChild(btn);
    }
  }

  // An inline prompt in the status strip; resolves to the entered value, or null if the
  // user chooses to carry on with their WebTAK session instead.
  _prompt(type, message) {
    this._promptOpen = true;
    this.cert.className = 'watc-cert prompt';
    this.cert.innerHTML = `
      <div class="watc-cert-msg"></div>
      <form class="watc-cert-form">
        <input class="watc-search" type="${type}" autocomplete="${type === 'password' ? 'current-password' : 'username'}" />
        <button class="watc-cert-btn" type="submit">Continue</button>
        <button class="watc-cert-btn" type="button" data-skip>Skip</button>
      </form>`;
    this.cert.querySelector('.watc-cert-msg').textContent = message;
    const input = this.cert.querySelector('input');
    input.focus();
    return new Promise((resolve) => {
      const done = (value) => {
        this._promptOpen = false;
        this.cert.innerHTML = '';
        resolve(value);
      };
      this.cert.querySelector('form').addEventListener('submit', (e) => {
        e.preventDefault();
        done(input.value || null);
      });
      this.cert.querySelector('[data-skip]').addEventListener('click', () => done(null));
    });
  }

  destroy() {
    this.api.attach({ onStatus: () => {}, askPassword: async () => null, askUsername: async () => null });
    this.host.innerHTML = '';
    this.host.classList.remove('watc-content');
  }
}

const dirRank = (d) => ({ in: 0, out: 1 }[(d || '').toLowerCase()] ?? 2);
const escapeHtml = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
