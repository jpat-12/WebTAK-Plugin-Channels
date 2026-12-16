# CLAUDE.md: WebTAK-Plugin-Channels

Facts the code can't show. How it works, install steps and limits: README.md,
docs/KNOWN-LIMITATION.md.

## Framework
Plugin work follows the TAK-Template-AgentWorkspace framework: its root CLAUDE.md plus
`templates/claude/CLAUDE.infra.md` (WebTAK front-end + TAK Server host). Run the
template's secret-scan preflight and stage files by name before every commit.

## Build environment
- Plain JS, no npm dependencies and no package.json. Needs Node to build.
- `node build.js` rebuilds `dist/webtak-channels.plugin.js` (committed, so rebuild it
  after any change under `plugin/`).
- No automated tests. `demo/standalone.html` runs the panel against a mocked Marti API,
  no TAK Server needed: use it to check UI changes.
- The plugin calls the Marti groups API on WebTAK's own origin with the operator's
  session; keep the `clientUid` in the PUT (README explains why).

## Versioning
- `"version"` in `plugin/plugin.json`. Bump PATCH only unless Jon asks otherwise.

## Never run without Jon asking
- `install.sh` on any real TAK Server (it edits WebTAK's extracted app and manifest).
- Anything that pushes or tags.
- Never commit real server hostnames, group names, or captured Marti responses.

## Done means
- `node build.js` succeeds and `dist/` is refreshed for any `plugin/` change.
- Change checked in `demo/standalone.html`; anything needing a live WebTAK is listed as
  unverified.
- Secret-scan preflight clean.
