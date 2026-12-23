# Known limitation: a channel toggle may not change what this WebTAK session receives

> **Applies to session mode only.** On a server with the Channels Cert Broker installed, the
> panel enrolls a per-user TAK certificate at sign-in and sends reads and toggles through the
> broker (see [HOW-IT-WORKS.md](HOW-IT-WORKS.md)), which is meant to close this gap. That path is built but not yet
> tested on a live server. Without the broker, the panel falls back to the WebTAK session and
> everything below applies.

**Short version.** The Channels panel can read your groups and send TAK Server a new
active/inactive list, and the server accepts it. What the plugin cannot do is make sure
that change is applied to the connection that feeds *this* WebTAK page. In a browser,
WebTAK has no client certificate and no TAK connection of its own that the plugin can
point at, so a toggle can show "off" while that channel's traffic keeps arriving.
CloudTAK does not have this problem in the same way, because its server keeps a
connection per user.

This page describes the limitation as far as the plugin's own code shows it. It does not
try to describe TAK Server internals beyond that.

## What the plugin does

From `plugin/src/marti-groups.js` and `plugin/src/ui.js`:

1. **Read** `GET /Marti/api/groups/all` with `credentials: 'same-origin'`. The only
   credential is the WebTAK page's session cookie.
2. **Toggle**: change one group's `active` flag and send the whole list back with
   `PUT /Marti/api/groups/active?clientUid=<uid>`, again with only the session cookie.
3. `<uid>` is `window.WebTAK.user.getUser().clientSeed`. If that can't be read, the PUT
   goes out **without** `clientUid`.
4. A toggle counts as successful if the PUT returns a 2xx status. The response body is
   empty, so there is nothing else to check. The plugin does not read the groups back or
   watch traffic afterwards.
5. The choice is saved in `localStorage` (`watc.channel-prefs.v1`, per server origin and
   group name). Every time the panel loads or refreshes, saved choices that differ from
   the server's answer are re-sent in one PUT, and the panel shows the saved state even
   if that PUT fails.

## Why that is not enough

ATAK's Channels tool sends the same PUT, but with `clientUid` set to its own device UID
(see the README). That UID names ATAK's own connection to TAK Server, which ATAK opened
with its own client certificate. So the server knows exactly which connection to apply
the new group list to.

The WebTAK plugin is in a different position:

- **No client certificate in the browser.** The plugin's requests carry only the WebTAK
  session cookie. There is no browser-side certificate or connection of its own that the
  plugin controls.
- **The UID is a stand-in.** `clientSeed` is the closest thing WebTAK exposes to a client
  UID. Nothing in the plugin can confirm that TAK Server associates it with the
  connection that delivers CoT to this page.
- **Success can't be observed.** The PUT returns 200 with an empty body. The README
  records that an earlier version without `clientUid` got 200 and changed nothing, so
  200 alone does not prove the toggle took effect.

**CloudTAK, for comparison:** CloudTAK's server side, not the browser, holds each user's
certificate and TAK Server connection. A group change there has a concrete per-user
connection to apply to, which is why group toggles behave per session in CloudTAK.

## What users may see

- A channel shows **off** in the panel but its CoT keeps arriving in WebTAK.
- After a reload, the panel shows your saved choices. That reflects `localStorage`, not
  confirmed server state: the reconcile PUT is best effort and its failure is not shown.
- Separately (also in the README): turning a channel off never removes items already on
  the map, because cached CoT in WebTAK carries no group tag.

## How to check on a given deployment

1. In WebTAK, turn channel **X** off in the panel.
2. From another client that is in group **X**, send a test marker in that group.
3. If the marker still appears in WebTAK, the toggle did not apply to this session.

Two things to keep in mind while testing:

- Reopening or refreshing the panel is **not** a check, because it re-applies the saved
  choice before rendering. To see what the server itself reports, look at the
  `GET /Marti/api/groups/all` response in the browser's network tab, or clear the
  `watc.channel-prefs.v1` entry in `localStorage` first.
- If `clientSeed` is unavailable, the PUT has no `clientUid` at all (step 3 above); the
  network tab shows whether the parameter was sent.

## Options (none implemented)

- Use ATAK, WinTAK or CloudTAK when per-channel control has to be reliable.
- Do the group change from a server-side component that holds a per-user TAK connection
  and certificate (the CloudTAK model), with the WebTAK panel only as its front end.
- Manage group membership on the TAK Server side instead of per connection (the README
  lists that as out of scope for this plugin).
