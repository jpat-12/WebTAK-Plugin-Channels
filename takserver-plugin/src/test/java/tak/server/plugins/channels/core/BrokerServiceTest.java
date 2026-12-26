package tak.server.plugins.channels.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x500.style.IETFUtils;
import org.bouncycastle.operator.jcajce.JcaContentVerifierProviderBuilder;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequest;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BrokerServiceTest {

    @TempDir
    Path dir;

    TestPki pki;
    FakeTransport transport;
    BrokerService broker;

    static final class FakeTransport implements GroupsTransport {
        final List<String> calls = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();
        HttpResult next = new HttpResult(200, "{\"version\":\"3\",\"data\":[{\"name\":\"Blue\",\"active\":true}]}");

        @Override
        public HttpResult send(UserCredential cred, String method, String path, String body) {
            calls.add(cred.username() + " " + method + " " + path);
            bodies.add(body);
            return next;
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        pki = new TestPki("Test TAK CA");
        transport = new FakeTransport();
        broker = new BrokerService(2048, new PendingEnrollments(Duration.ofMinutes(10), 5, Clock.systemUTC()),
                new CertValidator(pki.trustStore()), new CertVault(dir.resolve("vault")), transport,
                Clock.systemUTC());
    }

    JSONObject call(String action, String username, String body, String... extra) {
        Map<String, String> p = new HashMap<>();
        p.put("action", action);
        p.put("username", username);
        for (int i = 0; i < extra.length; i += 2) {
            p.put(extra[i], extra[i + 1]);
        }
        return new JSONObject(broker.handle(p, body));
    }

    String begin(String username) {
        JSONObject r = call("begin", username,
                "{\"nameEntries\":[{\"name\":\"O\",\"value\":\"TAK\"},{\"name\":\"OU\",\"value\":\"Ops\"}]}");
        assertTrue(r.getBoolean("ok"), r.toString());
        return r.getString("csr");
    }

    JSONObject completeWith(String username, X509Certificate leaf) throws Exception {
        return call("complete", username, new JSONObject()
                .put("signedCert", TestPki.bare(leaf)).put("ca0", TestPki.bare(pki.caCert)).toString());
    }

    String enroll(String username) throws Exception {
        X509Certificate leaf = pki.signCsr(begin(username), true, 365);
        JSONObject r = completeWith(username, leaf);
        assertTrue(r.getBoolean("ok"), r.toString());
        return r.getString("token");
    }

    @Test
    void beginMakesCsrTakServerWillAccept() throws Exception {
        JcaPKCS10CertificationRequest csr =
                new JcaPKCS10CertificationRequest(Base64.getDecoder().decode(begin("jon")));
        assertTrue(csr.isSignatureValid(new JcaContentVerifierProviderBuilder().build(csr.getPublicKey())));
        X500Name subject = csr.getSubject();
        assertEquals(3, subject.getRDNs().length, "name entries plus exactly one CN");
        assertEquals("jon", IETFUtils.valueToString(subject.getRDNs(BCStyle.CN)[0].getFirst().getValue()));
        assertEquals("TAK", IETFUtils.valueToString(subject.getRDNs(BCStyle.O)[0].getFirst().getValue()));
        assertEquals("Ops", IETFUtils.valueToString(subject.getRDNs(BCStyle.OU)[0].getFirst().getValue()));
    }

    @Test
    void completeStoresCertAndReturnsToken() throws Exception {
        String token = enroll("jon");
        JSONObject status = call("status", "jon", "{}", "token", token);
        assertTrue(status.getBoolean("enrolled"));
        assertTrue(status.getBoolean("channels"));
        assertFalse(status.getBoolean("renewSoon"));

        // The vault file is sealed: neither the username nor the key is readable in it.
        try (var files = Files.list(dir.resolve("vault"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".vault")).toList()) {
                String raw = new String(Files.readAllBytes(f), StandardCharsets.ISO_8859_1);
                assertFalse(raw.contains("jon"));
                assertFalse(raw.contains("BEGIN"));
            }
        }
    }

    @Test
    void certWithoutChannelsEkuIsReported() throws Exception {
        X509Certificate leaf = pki.signCsr(begin("jon"), false, 365);
        JSONObject r = completeWith("jon", leaf);
        assertTrue(r.getBoolean("ok"));
        assertFalse(r.getBoolean("channels"));
    }

    @Test
    void certForAnotherUserIsRefusedAndEnrollmentSurvives() throws Exception {
        String jonCsr = begin("jon");
        X509Certificate malloryCert = pki.signCsr(begin("mallory"), true, 365);
        JSONObject r = completeWith("jon", malloryCert);
        assertFalse(r.getBoolean("ok"));

        // Jon's real certificate still completes afterwards.
        assertTrue(completeWith("jon", pki.signCsr(jonCsr, true, 365)).getBoolean("ok"));
    }

    @Test
    void certFromAnotherCaIsRefused() throws Exception {
        TestPki rogue = new TestPki("Rogue CA");
        X509Certificate leaf = rogue.signCsr(begin("jon"), true, 365);
        JSONObject r = call("complete", "jon", new JSONObject()
                .put("signedCert", TestPki.bare(leaf)).put("ca0", TestPki.bare(rogue.caCert)).toString());
        assertFalse(r.getBoolean("ok"));
        assertTrue(r.getString("error").contains("CA"), r.toString());
    }

    @Test
    void certForAnotherKeyIsRefused() throws Exception {
        begin("jon");
        var otherKey = CsrFactory.newKeyPair(2048);
        X509Certificate leaf = pki.issue(new X500Name("O=TAK,OU=Ops,CN=jon"), otherKey.getPublic(), true, 365, null);
        JSONObject r = completeWith("jon", leaf);
        assertFalse(r.getBoolean("ok"));
        assertTrue(r.getString("error").contains("key"), r.toString());
    }

    @Test
    void completeWithoutBeginIsRefused() throws Exception {
        X509Certificate leaf = pki.issue(new X500Name("CN=jon"), CsrFactory.newKeyPair(2048).getPublic(), true, 1, null);
        assertFalse(completeWith("jon", leaf).getBoolean("ok"));
    }

    @Test
    void groupsNeedTheRightToken() throws Exception {
        String token = enroll("jon");
        assertFalse(call("groups", "jon", "{}").getBoolean("ok"));
        assertFalse(call("groups", "jon", "{}", "token", "wrong").getBoolean("ok"));
        assertFalse(call("groups", "mallory", "{}", "token", token).getBoolean("ok"));
        assertTrue(transport.calls.isEmpty(), "no TAK call without a valid token");

        JSONObject r = call("groups", "jon", "{}", "token", token);
        assertTrue(r.getBoolean("ok"), r.toString());
        assertEquals("Blue", r.getJSONObject("data").getJSONArray("data").getJSONObject(0).getString("name"));
        assertEquals(List.of("jon GET /Marti/api/groups/all?useCache=true"), transport.calls);
    }

    @Test
    void setGroupsSendsFullListWithClientUid() throws Exception {
        String token = enroll("jon");
        String groups = new JSONArray().put(new JSONObject().put("name", "Blue").put("active", false)).toString();
        JSONObject r = call("setGroups", "jon", groups, "token", token, "clientUid", "abc 123");
        assertTrue(r.getBoolean("ok"), r.toString());
        assertEquals("jon PUT /Marti/api/groups/active?clientUid=abc+123", transport.calls.get(0));
        assertEquals(groups, transport.bodies.get(0));
    }

    @Test
    void rejectedCertIsExplained() throws Exception {
        String token = enroll("jon");
        transport.next = new GroupsTransport.HttpResult(401, "");
        JSONObject r = call("groups", "jon", "{}", "token", token);
        assertFalse(r.getBoolean("ok"));
        assertTrue(r.getString("error").contains("revoked"), r.toString());
    }

    @Test
    void forgetRemovesTheCert() throws Exception {
        String token = enroll("jon");
        assertTrue(call("forget", "jon", "{}", "token", token).getBoolean("ok"));
        assertFalse(call("status", "jon", "{}", "token", token).getBoolean("enrolled"));
    }

    @Test
    void pendingEnrollmentsAreCapped() {
        for (int i = 0; i < 5; i++) {
            begin("user" + i);
        }
        JSONObject r = call("begin", "user5", "{}");
        assertFalse(r.getBoolean("ok"));
        // The same user starting over doesn't take a new slot.
        assertNotNull(begin("user0"));
    }

    @Test
    void someoneElseStartingMyEnrollmentCannotBlockOrTakeIt() throws Exception {
        String jonCsr = begin("jon");
        // Anyone signed in can call begin with any username, with any subject fields.
        JSONObject other = call("begin", "JON", "{\"nameEntries\":[{\"name\":\"O\",\"value\":\"Elsewhere\"}]}");
        assertTrue(other.getBoolean("ok"), other.toString());

        var mine = new JcaPKCS10CertificationRequest(Base64.getDecoder().decode(jonCsr));
        var theirs = new JcaPKCS10CertificationRequest(Base64.getDecoder().decode(other.getString("csr")));
        assertEquals(mine.getPublicKey(), theirs.getPublicKey());
        assertTrue(theirs.getSubject().toString().contains("Elsewhere"));

        // Jon's certificate, signed from the CSR he was given first, still completes.
        assertTrue(completeWith("jon", pki.signCsr(jonCsr, true, 365)).getBoolean("ok"));
    }

    @Test
    void pingNeedsNoUser() {
        assertTrue(new JSONObject(broker.handle(Map.of("action", "ping"), "{}")).getBoolean("ok"));
    }

    @Test
    void badInputIsRefusedCleanly() {
        assertFalse(call("nope", "jon", "{}").getBoolean("ok"));
        assertFalse(call("begin", "jon\nx", "{}").getBoolean("ok"));
        assertFalse(call("begin", "jon", "{\"nameEntries\":[{\"name\":\"XX\",\"value\":\"y\"}]}").getBoolean("ok"));
        assertFalse(call("complete", "jon", "not json").getBoolean("ok"));
    }
}
