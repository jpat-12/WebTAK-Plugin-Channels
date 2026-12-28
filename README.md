# WebTAK Channels Plugin

Adds a **Channels** panel to WebTAK: a list of the channels you belong to, with a switch to turn each one on or off.
ATAK already has this. WebTAK doesn't.

## What it looks like

![The Channels panel over a map, listing six channels such as Command, Medical and Search Team 1, each with an on or off switch, and an amber note about a server setting](docs/images/channels-panel.png)

*The Channels panel. The amber note shows only when a server setting is off (explained below). Made-up data on a stand-in map, not a real WebTAK.*

**New to TAK?** TAK (Team Awareness Kit) is a family of map apps that show a team where everyone is. **ATAK** is the
Android app. **WebTAK** is the version that runs in a web browser, served by your **TAK Server**. A **channel** (TAK
Server also calls it a group) is a set of people who see each other's traffic, such as "Search Team 1". Turning one off
hides its future traffic from you.

> **Know this before you install.** With the standard installation, TAK Server accepts your switch, but WebTAK's own
> map follows it only if your administrator has turned on one server setting, which is off by default. The panel shows
> an amber note when the setting is off. See [Known limitation](docs/KNOWN-LIMITATION.md).

## Try it first, without a server

You need git and Python 3.

```bash
git clone https://github.com/jpat-12/WebTAK-Plugin-Channels.git
cd WebTAK-Plugin-Channels
python3 -m http.server 8080
```

Open <http://localhost:8080/demo/standalone.html>. The channels in this demo are made up.

## Install it on your TAK Server

You need administrator (`sudo`) access to the TAK Server, plus git and Python 3 on it. Everyone who uses that server's
WebTAK gets the plugin. They install nothing.

1. Make sure WebTAK has been unpacked to `/opt/tak/extract/webtak`. If that folder doesn't exist, run TAK Server's own
   `setup-for-extracted-war.sh` first (look in `/opt/tak/` or `/opt/tak/utils/`).
2. Run:

   ```bash
   git clone https://github.com/jpat-12/WebTAK-Plugin-Channels.git
   cd WebTAK-Plugin-Channels
   sudo ./install.sh
   ```

3. In your browser, open WebTAK and press **Ctrl+Shift+R** to reload it fully.

If WebTAK is unpacked somewhere else, give the folder: `sudo WEBTAK_DIR=/your/path ./install.sh`.

The installer copies one file into WebTAK and adds one line to its `webtak-manifest.json`, after saving a backup of it.

| To… | Do this |
|---|---|
| **Update** | `git pull`, then `sudo ./install.sh` |
| **Repair after a TAK Server upgrade** | `sudo ./install.sh` again, because the upgrade replaces WebTAK's files |
| **Remove** | `sudo ./install.sh --remove`, then reload WebTAK with Ctrl+Shift+R |

## Use it

1. Sign in to WebTAK as usual.
2. Open **Channels** from the side menu. If your WebTAK version has no place for it there, a round 🔀 button appears.
3. Type in the box to filter the list, and use the switch beside a channel to turn it on or off.

TAK Server keeps your choices for your username, so they are the same in ATAK. Turning a channel off doesn't remove what is already on the map. The
**IN**, **OUT** or **BOTH** label shows whether you receive from the channel, send to it, or both.

## If something goes wrong

| Problem | What to do |
|---|---|
| Channels doesn't appear | Reload with Ctrl+Shift+R. If it's still missing, run `sudo ./install.sh` again and read its messages |
| The installer says the manifest is invalid | `webtak-manifest.json` was already broken, and that stops every plugin. Restore it from a backup |
| Error 401 or 403 in the panel | Your WebTAK session has ended. Sign in again |
| The list is empty or a channel is missing | Your administrator adds you to channels in TAK Server. This plugin can't |
| An amber note says the server doesn't apply your choices, or a channel is off but you still see its traffic | See [Known limitation](docs/KNOWN-LIMITATION.md) |

## Optional: the certificate add-on

The **Channels Cert Broker** is a TAK Server plugin that gives each WebTAK user a certificate, as CloudTAK does, and
reads and saves channels with it. WebTAK's own map still needs the server setting above. It is built but not tested on a live server. See
[takserver-plugin/README.md](takserver-plugin/README.md).

## Feature status

| Feature | State | Notes |
|---|---|---|
| List channels (`GET .../groups/all`) | ✅ Working | Same-origin fetch, session cookie auth |
| Toggle a channel (`PUT .../groups/active`) | ⚠️ Needs a server setting | WebTAK's own map follows it only when the server has `oauthUseGroupCache` on. See [docs/KNOWN-LIMITATION.md](docs/KNOWN-LIMITATION.md). Optimistic UI update, reverts + shows error on HTTP failure |
| Warn when the server ignores channel choices for WebTAK | ✅ Built, tested against a mock server | Compares the saved choices with the groups the server is really using for this session |
| Same on/off choices as ATAK | ✅ Built, tested against a mock server | TAK Server keeps the choices per user. Opening or refreshing the panel only reads them; nothing is sent until you flip a switch |
| Filter/search by name | ✅ Working | Client-side, case-insensitive substring |
| Direction badge (IN / OUT / BOTH) | ✅ Working | Cosmetic only — doesn't affect the toggle |
| Real docked WebTAK drawer (like Contacts / Point Dropper) | ✅ Working | `Drawer` model + `drawers:[...]` on the Plugin, read directly out of WebTAK's own bundle — see `plugin/index.js` |
| Draggable floating panel | ✅ Working | Fallback only, when the real drawer API isn't present |
| WebTAK sidebar registration | ✅ Working | Falls back to a floating 🔀 launch button if the sidebar/drawer API is unavailable |
| Purge already-displayed map data when a channel is turned off | ⬜ Not possible | Checked directly against WebTAK's CoT model — no group/channel tag survives on a cached event to filter by (see above). Only *future* CoT for that group is stopped. |
| Per-user TAK certificate at sign-in (ATAK-style enrollment, CloudTAK-style use) | 🟡 Built, not yet tested on a live server | Needs the Channels Cert Broker TAK Server plugin; falls back to the WebTAK session without it |
| Group *creation/membership* management | ⬜ Out of scope | That's server-side admin (TAK Server's own group admin UI), not a per-connection toggle |

## For developers

- [docs/HOW-IT-WORKS.md](docs/HOW-IT-WORKS.md): the TAK Server calls behind the panel, the server settings that matter,
  the file layout and the `window.TAKChannels` API.
- The source in `plugin/` is plain JavaScript modules. After a change, run `node build.js` to rebuild
  `dist/webtak-channels.plugin.js`, the one file that gets installed. `npm test` runs the tests (Node only, nothing to
  install).

## Notes & limits

- **Toggles don't filter WebTAK's own map unless the server has `oauthUseGroupCache` on**, with or without the cert broker. See [docs/KNOWN-LIMITATION.md](docs/KNOWN-LIMITATION.md).
- **Requires an authenticated WebTAK session** — the plugin is same-origin and relies on
  the page's existing TAK Server session cookie (and, in certificate mode, on the
  cert broker plugin). There's nothing to configure for this in
  production; `takServerBase` in Settings exists only to point at a different server
  during local development.
- **PUT sends the full group list**, not a diff — TAK Server matches groups by
  `(name, direction)`, so `marti-groups.js` always re-sends everything it fetched, with
  only the toggled group's `active` flag changed.
- A **401/403** from either endpoint means the session isn't authenticated to this TAK
  server; the panel surfaces that as an error instead of silently showing an empty list.
