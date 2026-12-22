# Channel toggles and what WebTAK's own map receives

**Short version.** Turning a channel off in the panel always saves the choice on TAK Server.
Whether *this WebTAK page* then stops receiving that channel is up to one server setting,
`oauthUseGroupCache`, which is off by default. After each toggle the panel checks, and shows an
amber note if the server is ignoring the choice for WebTAK. It is not something the plugin can
fix from the browser. If your admin can't turn the setting on, use CloudTAK, ATAK or WinTAK when
channel control has to be reliable.

This page is based on TAK Server's public source
([TAK-Product-Center/Server](https://github.com/TAK-Product-Center/Server), 5.0-RELEASE-30 to
5.7-RELEASE-14). It has not yet been confirmed on a live server; the steps for that are below.

## What a toggle does on the server

```mermaid
sequenceDiagram
  participant P as Channels panel
  participant T as TAK Server
  participant F as WebTAK map feed
  P->>T: PUT /Marti/api/groups/active (whole list)
  T->>T: Save choices for this username
  T->>T: Sign in every live connection of this user again
  alt oauthUseGroupCache="true"
    T->>F: Feed limited to the channels that are on
  else off (default)
    T->>F: Feed keeps every channel the user belongs to
  end
  P->>T: GET /Marti/api/groups/all (groups in use now)
  P->>P: Channel is off but still in use? Show the note
```

Three things follow from this:

- **`clientUid` was never the fix.** It names the calling device so the server doesn't notify it
  about its own change. It does not pick which connection is changed.
- **Choices are per user, not per session.** Turning a channel off in WebTAK also turns it off
  in ATAK for the same username, and the other way round. The server has no per-session choice.
- **Opening the panel only reads.** It shows the server's current choices and sends nothing, so it
  can't undo a change made in ATAK. (Up to 0.1.1 it re-sent choices saved in the browser.)
- **Flipping a switch sends the whole list**, because that is the only form the server takes. If you
  changed channels on another device while the panel was open, press **Refresh** before you flip one.

## Turning the setting on (server admin)

In `CoreConfig.xml`, `oauthUseGroupCache` goes on the `<oauth>` element, inside `<auth>`. On
`<auth>` itself it does nothing. Keep the attributes and child elements you already have:

```xml
<auth ... x509useGroupCacheDefaultActive="true">
  ...
  <oauth ... oauthUseGroupCache="true"/>
</auth>
```

(`x509useGroupCache` is the same switch for ATAK and other certificate connections. WebTAK's feed
doesn't need it.)

**Read this before you restart:** `x509useGroupCacheDefaultActive` also decides how WebTAK users
start. It defaults to `false`, and then anyone in more than one channel starts with **every
channel off** and sees an empty map until they turn channels on.
`x509useGroupCacheDefaultUpdatesActive` does the same for channels added to a user later.

Back up the file, change it on a test server first, and restart TAK Server. This plugin never
edits CoreConfig.

## How to check a server

You need a WebTAK user who is **not** a TAK Server admin and belongs to two channels, A and B,
and a second client that is only in B.

1. In WebTAK, turn B off in the panel. An amber note means the server is ignoring the choice.
2. From the second client, send a new marker. It should not appear in WebTAK.
3. Turn B on and send another new marker. It should appear.

TAK Server shows admins every group whatever they chose, so for an admin the panel can't tell and
shows no note.

## What stays the same either way

- Turning a channel off never removes items already on the map: WebTAK's stored items carry no
  channel tag.
- The cert broker gives reads and toggles a proper user certificate. It does not change which
  setting WebTAK's own feed depends on.
