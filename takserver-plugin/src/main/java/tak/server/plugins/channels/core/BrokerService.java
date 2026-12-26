package tak.server.plugins.channels.core;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The broker's request handling, kept free of TAK Server SDK types so it can be tested
 * on its own. The plugin class only feeds it query parameters and the request body.
 *
 * TAK Server's plugin data API does not tell a plugin who is calling. So the broker
 * never takes a username on trust:
 *   - enrollment is only finished by a certificate that TAK Server itself signed for that
 *     username, carrying the key this broker generated (see CertValidator);
 *   - finishing enrollment returns a random session token, and every later call for that
 *     user must present it.
 * The token travels as a query parameter because TAK Server logs request bodies sent to
 * plugins at INFO level, and does not log the query string.
 */
public final class BrokerService {

    /** Matches CloudTAK: re-enroll when the cert has less than this left. */
    static final Duration RENEW_WINDOW = Duration.ofDays(7);

    // Never log a request parameter here: the session token is one of them.
    private static final Logger logger = LoggerFactory.getLogger(BrokerService.class);

    private static final int MAX_NAME_ENTRIES = 16;
    private static final int MAX_FIELD_LENGTH = 256;
    private static final int MAX_GROUPS = 5000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final int keySize;
    private final PendingEnrollments pending;
    private final CertValidator validator;
    private final CertVault vault;
    private final GroupsTransport transport;
    private final Clock clock;

    public BrokerService(int keySize, PendingEnrollments pending, CertValidator validator, CertVault vault,
                         GroupsTransport transport, Clock clock) {
        this.keySize = keySize;
        this.pending = pending;
        this.validator = validator;
        this.vault = vault;
        this.transport = transport;
        this.clock = clock;
    }

    /** @return a JSON object, always with "ok"; on failure also "error", safe to show the user. */
    public String handle(Map<String, String> params, String body) {
        try {
            String action = required(params, "action");
            if ("ping".equals(action)) {
                return new JSONObject().put("ok", true).toString();
            }
            String username = username(params);
            JSONObject result = switch (action) {
                case "begin" -> begin(username, body);
                case "complete" -> complete(username, body);
                case "status" -> status(username, params);
                case "groups" -> groups(username, params);
                case "setGroups" -> setGroups(username, params, body);
                case "forget" -> forget(username, params);
                default -> throw new BrokerException("Unknown action: " + action);
            };
            return result.put("ok", true).toString();
        } catch (BrokerException e) {
            if (e.getCause() != null) {
                logger.warn("Channels cert broker: {}", e.getMessage(), e.getCause());
            }
            return error(e.getMessage());
        } catch (IOException e) {
            logger.error("Channels cert broker: certificate store failure", e);
            return error("The certificate store could not be read or written.");
        } catch (JSONException e) {
            return error("The request was not valid JSON.");
        } catch (RuntimeException e) {
            // Whatever a caller sends, answer in the broker's own format and tell them nothing.
            logger.error("Channels cert broker: unexpected failure", e);
            return error("The cert broker could not handle that request.");
        }
    }

    private JSONObject begin(String username, String body) throws BrokerException {
        List<NameEntry> entries = new ArrayList<>();
        JSONArray arr = parseObject(body).optJSONArray("nameEntries");
        if (arr != null) {
            if (arr.length() > MAX_NAME_ENTRIES) {
                throw new BrokerException("Too many certificate subject fields.");
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject e = arr.getJSONObject(i);
                entries.add(new NameEntry(field(e.getString("name")), field(e.getString("value"))));
            }
        }
        // Build the subject first, so a refused request costs no key generation.
        var subject = CsrFactory.subject(username, entries);
        KeyPair kp = pending.getOrCreate(username, () -> CsrFactory.newKeyPair(keySize));
        byte[] csr = CsrFactory.csr(kp, subject);
        return new JSONObject().put("csr", Base64.getEncoder().encodeToString(csr));
    }

    private JSONObject complete(String username, String body) throws BrokerException, IOException {
        JSONObject json = parseObject(body);
        String signed = json.optString("signedCert", null);
        if (signed == null || signed.isBlank()) {
            throw new BrokerException("Missing signedCert.");
        }
        X509Certificate leaf = CertValidator.parse(signed);
        List<X509Certificate> cas = new ArrayList<>();
        for (String key : json.keySet()) {
            if (key.matches("ca\\d+")) {
                cas.add(CertValidator.parse(json.getString(key)));
            }
        }

        KeyPair kp = pending.take(username);
        if (kp == null) {
            throw new BrokerException("No enrollment in progress for " + username + "; start again.");
        }
        List<X509Certificate> chain;
        try {
            chain = validator.validate(leaf, cas, kp.getPublic(), username, Date.from(clock.instant()));
        } catch (BrokerException e) {
            // A bad certificate from one caller must not cancel the real user's enrollment.
            pending.restore(username, kp);
            throw e;
        }

        String token = newToken();
        boolean channels = CertValidator.hasChannelsEku(leaf);
        Instant notAfter = leaf.getNotAfter().toInstant();
        vault.save(new UserCredential(username, kp.getPrivate(), chain, notAfter, channels, sha256(token)));
        return new JSONObject()
                .put("token", token)
                .put("notAfter", notAfter.toString())
                .put("channels", channels);
    }

    private JSONObject status(String username, Map<String, String> params) throws BrokerException, IOException {
        UserCredential cred = vault.load(username);
        if (cred == null || !tokenMatches(cred, params.get("token"))) {
            return new JSONObject().put("enrolled", false);
        }
        Instant now = clock.instant();
        return new JSONObject()
                .put("enrolled", now.isBefore(cred.notAfter()))
                .put("notAfter", cred.notAfter().toString())
                .put("channels", cred.channels())
                .put("renewSoon", !now.plus(RENEW_WINDOW).isBefore(cred.notAfter()));
    }

    private JSONObject groups(String username, Map<String, String> params) throws BrokerException, IOException {
        UserCredential cred = authorized(username, params);
        GroupsTransport.HttpResult res = transport.send(cred, "GET", "/Marti/api/groups/all?useCache=true", null);
        checkTakResponse(res);
        Object data = res.body() == null || res.body().isBlank() ? JSONObject.NULL
                : new JSONTokener(res.body()).nextValue();
        return new JSONObject().put("data", data);
    }

    private JSONObject setGroups(String username, Map<String, String> params, String body)
            throws BrokerException, IOException {
        UserCredential cred = authorized(username, params);
        JSONArray groups;
        try {
            groups = new JSONArray(body);
        } catch (JSONException e) {
            throw new BrokerException("setGroups needs the full group list as a JSON array.");
        }
        if (groups.length() > MAX_GROUPS) {
            throw new BrokerException("Too many groups.");
        }
        String path = "/Marti/api/groups/active";
        String clientUid = params.get("clientUid");
        if (clientUid != null && !clientUid.isBlank()) {
            path += "?clientUid=" + URLEncoder.encode(field(clientUid), StandardCharsets.UTF_8);
        }
        checkTakResponse(transport.send(cred, "PUT", path, groups.toString()));
        return new JSONObject();
    }

    private JSONObject forget(String username, Map<String, String> params) throws BrokerException, IOException {
        authorized(username, params);
        vault.delete(username);
        return new JSONObject();
    }

    private UserCredential authorized(String username, Map<String, String> params)
            throws BrokerException, IOException {
        UserCredential cred = vault.load(username);
        if (cred == null || !tokenMatches(cred, params.get("token"))) {
            throw new BrokerException("No certificate session for " + username + "; enroll again.");
        }
        if (!clock.instant().isBefore(cred.notAfter())) {
            throw new BrokerException("The certificate for " + username + " has expired; enroll again.");
        }
        return cred;
    }

    private static void checkTakResponse(GroupsTransport.HttpResult res) throws BrokerException {
        if (res.status() == 401 || res.status() == 403) {
            throw new BrokerException("TAK Server rejected the certificate (HTTP " + res.status()
                    + "). It may have been revoked; enroll again.");
        }
        if (!res.ok()) {
            throw new BrokerException("TAK Server returned HTTP " + res.status() + ".");
        }
    }

    private static boolean tokenMatches(UserCredential cred, String token) {
        return token != null && MessageDigest.isEqual(cred.tokenHash(), sha256(token));
    }

    private static String newToken() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONObject parseObject(String body) {
        return body == null || body.isBlank() ? new JSONObject() : new JSONObject(body);
    }

    private static String required(Map<String, String> params, String name) throws BrokerException {
        String v = params.get(name);
        if (v == null || v.isBlank()) {
            throw new BrokerException("Missing parameter: " + name);
        }
        return v;
    }

    private static String username(Map<String, String> params) throws BrokerException {
        return field(required(params, "username"));
    }

    private static String field(String v) throws BrokerException {
        if (v.length() > MAX_FIELD_LENGTH || v.chars().anyMatch(Character::isISOControl)) {
            throw new BrokerException("Invalid value.");
        }
        return v;
    }

    private static String error(String message) {
        return new JSONObject().put("ok", false).put("error", message).toString();
    }
}
