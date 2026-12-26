package tak.server.plugins.channels.core;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.time.Duration;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * Mutual-TLS client to TAK Server's cert port (8443), presenting the user's certificate,
 * the same way CloudTAK's API calls the groups endpoints. Server certificate and hostname
 * checks stay on: the server is trusted through TAK Server's own truststore.
 */
public final class HttpsGroupsTransport implements GroupsTransport {

    private final URI apiBase;
    private final KeyStore trustStore;
    private final Duration timeout;

    public HttpsGroupsTransport(URI apiBase, KeyStore trustStore, Duration timeout) {
        this.apiBase = apiBase;
        this.trustStore = trustStore;
        this.timeout = timeout;
    }

    @Override
    public HttpResult send(UserCredential cred, String method, String pathAndQuery, String jsonBody)
            throws BrokerException {
        HttpClient client = HttpClient.newBuilder()
                .sslContext(sslContextFor(cred))
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest.Builder req = HttpRequest.newBuilder(apiBase.resolve(pathAndQuery))
                .timeout(timeout)
                .header("Accept", "application/json");
        if (jsonBody != null) {
            req.header("Content-Type", "application/json")
               .method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
        } else {
            req.method(method, HttpRequest.BodyPublishers.noBody());
        }
        try {
            HttpResponse<String> res = client.send(req.build(), HttpResponse.BodyHandlers.ofString());
            return new HttpResult(res.statusCode(), res.body());
        } catch (IOException e) {
            // The address and the reason go to the server log (BrokerService logs the cause), not the caller.
            throw new BrokerException("The cert broker could not reach TAK Server's certificate port. "
                    + "Ask your TAK Server admin to check the broker's apiUrl setting.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BrokerException("Interrupted while calling TAK Server", e);
        }
    }

    private SSLContext sslContextFor(UserCredential cred) throws BrokerException {
        try {
            char[] pass = new char[0];
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(null, null);
            ks.setKeyEntry("user", cred.key(), pass, cred.chain().toArray(new Certificate[0]));
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(ks, pass);
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(trustStore);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), new SecureRandom());
            return ctx;
        } catch (GeneralSecurityException | IOException e) {
            throw new BrokerException("Could not load the user's certificate for TLS", e);
        }
    }
}
