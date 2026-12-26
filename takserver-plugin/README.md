# Channels Cert Broker (TAK Server plugin)

A TAK Server plugin that gives each WebTAK user of the Channels plugin their own TAK
client certificate, and changes their channels with it over mutual TLS on port 8443.
This is the CloudTAK model (CloudTAK's server holds the user's cert and calls
`/Marti/api/groups/*` with it), with the certificate obtained the ATAK way
(`/Marti/api/tls/config` + `/Marti/api/tls/signClient/v2`).

A web page can't present a client certificate from JavaScript, so the certificate has
to live on the server. Running it inside TAK Server's plugin manager means no extra
service, port, or proxy: WebTAK reaches it same-origin at
`/Marti/api/plugins/tak.server.plugins.channels.ChannelsCertBroker/submit/result`.

## How sign-in works

```
WebTAK page                      Cert broker (this plugin)        TAK Server
-----------                      -------------------------        ----------
GET /Marti/api/tls/config  ---------------------------------->   O/OU name entries
PUT …?action=begin  ------------>  make RSA key, keep it,
                    <------------  return CSR (CN = username)
POST /Marti/api/tls/signClient/v2?version=…  (cookie or Basic) ->  signs only if CN is
                    <---------------------------------------------  the signed-in user
PUT …?action=complete (signed cert) -> check CA, key, CN;
                    <------------  store sealed; return token
PUT …?action=groups / setGroups&token=… -> mTLS to :8443 as the user -> /Marti/api/groups/*
```

TAK Server's plugin API does not tell a plugin who is calling. The broker never takes a
username on trust: it only accepts a certificate that TAK Server signed for that
username with the key the broker generated, and every later call must carry the random
token issued at that point. The token goes in the query string because TAK Server logs
plugin request bodies at INFO.

The `version` parameter on signClient is what makes TAK Server add the "channels"
extended key usage (OID 1.2.840.113549.1.9.7); without it TAK Server ignores channel
choices made with the cert.

## Build

```bash
cd takserver-plugin
gradle test shadowJar      # -> build/libs/channels-cert-broker-<version>-all.jar
```

It compiles against small stand-ins for the TAK Server Plugin SDK types it uses
(`sdk-stubs/`, never packaged). To compile against the real SDK for your TAK Server
version, copy `local.properties.example` to `local.properties` and point it at the SDK
jar. Bouncy Castle and org.json are bundled and relocated so they can't clash with
TAK Server's copies.

## Install on the TAK Server

1. Copy `build/libs/channels-cert-broker-<version>-all.jar` to `/opt/tak/lib/`.
2. Optional settings, in `/opt/tak/conf/plugins/tak.server.plugins.channels.ChannelsCertBroker.yaml`:

   ```yaml
   apiUrl: https://<server hostname>:8443   # must match a name in the server cert; default https://localhost:8443
   keySize: 2048                            # 4096 matches ATAK, but is slower to generate
   dataDir: conf/plugins/channels-cert-broker
   ```

3. Restart TAK Server and check that the plugin manager lists "WebTAK Channels Cert
   Broker" as started.
4. Server settings the broker relies on, in CoreConfig.xml (change them yourself;
   nothing here edits CoreConfig):
   - `<certificateSigning CA="TAKServer">` with `<TAKServerCAConfig …>` so signClient works.
   - `<auth … x509useGroupCache="true">`, so channel choices made with the cert are kept
     and applied to the user's cert connections.
   - `<oauth … oauthUseGroupCache="true">` (inside `<auth>`) if WebTAK's own map feed should follow the same
     choices. WebTAK's feed is an OAuth web connection, not a cert connection.

The Channels WebTAK plugin uses the broker automatically when it answers, and falls back
to the WebTAK session when it doesn't.

## What is stored

`dataDir/master.key` (32 random bytes, mode 600) and one `<sha256(username)>.vault` file
per user, sealed with AES-256-GCM: the private key, certificate chain, expiry, and a
hash of the session token. This protects copies and backups of the folder, not against
someone already running as the `tak` user, who can read TAK Server's CA anyway.
The plugin never logs tokens, keys or passwords.

The session token can still reach a log the plugin doesn't write: TAK Server's audit log
(when audit logging is on) and any reverse proxy in front of TAK Server record request
addresses, query string included. Whoever can read those logs could use a token to list
and switch that user's channels until the certificate behind it expires or the user
enrolls again. It gives them nothing else, and never the private key. Keep those logs
admin-only.

Re-enrolling mints a new certificate; old ones stay valid until they expire unless an
admin revokes them (`DELETE /Marti/api/certadmin/cert/revoke/{ids}`).

## Not yet verified on a live TAK Server

- That the WebTAK cookie is accepted on `/Marti/api/tls/*` (otherwise the panel asks for
  the password once, or the browser shows its own sign-in box).
- That WebTAK's user model exposes the username as `username`, `userName` or `name`.
  If not, the panel asks for it once.
- Plugin loading against the real SDK of the target TAK Server version.
