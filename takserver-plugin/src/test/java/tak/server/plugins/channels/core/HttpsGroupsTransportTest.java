package tak.server.plugins.channels.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;

import org.bouncycastle.asn1.x500.X500Name;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;

/** Runs the transport against a local HTTPS server that, like TAK's 8443, requires a client cert. */
class HttpsGroupsTransportTest {

    TestPki pki;
    HttpsServer server;
    final AtomicReference<String> seen = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        pki = new TestPki("Test TAK CA");
        KeyPair serverKeys = CsrFactory.newKeyPair(2048);
        X509Certificate serverCert = pki.issue(new X500Name("CN=localhost"), serverKeys.getPublic(), false, 30, "localhost");
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("server", serverKeys.getPrivate(), new char[0], new Certificate[] {serverCert, pki.caCert});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, new char[0]);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(pki.trustStore());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);

        server = HttpsServer.create(new InetSocketAddress("localhost", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(ctx) {
            @Override
            public void configure(HttpsParameters params) {
                SSLParameters p = getSSLContext().getDefaultSSLParameters();
                p.setNeedClientAuth(true);
                params.setSSLParameters(p);
            }
        });
        server.createContext("/Marti/api/groups", ex -> {
            X509Certificate peer = (X509Certificate) ((HttpsExchange) ex).getSSLSession().getPeerCertificates()[0];
            seen.set(ex.getRequestMethod() + " " + ex.getRequestURI() + " as " + CertValidator.commonName(peer)
                    + " body " + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = "{\"data\":[]}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, out.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    UserCredential userCred(String user) throws Exception {
        KeyPair kp = CsrFactory.newKeyPair(2048);
        X509Certificate leaf = pki.issue(new X500Name("CN=" + user), kp.getPublic(), true, 30, null);
        return new UserCredential(user, kp.getPrivate(), List.of(leaf), Instant.now().plus(Duration.ofDays(30)),
                true, new byte[32]);
    }

    URI base() {
        return URI.create("https://localhost:" + server.getAddress().getPort());
    }

    @Test
    void presentsTheUsersCertOverMutualTls() throws Exception {
        var t = new HttpsGroupsTransport(base(), pki.trustStore(), Duration.ofSeconds(10));
        var r = t.send(userCred("jon"), "PUT", "/Marti/api/groups/active?clientUid=x", "[]");
        assertEquals(200, r.status());
        assertEquals("PUT /Marti/api/groups/active?clientUid=x as jon body []", seen.get());
    }

    @Test
    void refusesAServerOutsideTheTakTrustStore() throws Exception {
        TestPki other = new TestPki("Other CA");
        var t = new HttpsGroupsTransport(base(), other.trustStore(), Duration.ofSeconds(10));
        assertThrows(BrokerException.class, () -> t.send(userCred("jon"), "GET", "/Marti/api/groups/all", null));
    }
}
