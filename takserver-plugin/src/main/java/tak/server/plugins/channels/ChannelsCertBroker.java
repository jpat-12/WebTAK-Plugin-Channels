package tak.server.plugins.channels;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tak.server.plugins.MessageSenderBase;
import tak.server.plugins.PluginCoreConfigApi;
import tak.server.plugins.PluginResponse;
import tak.server.plugins.ReservedConfigurationException;
import tak.server.plugins.TakServerPlugin;
import tak.server.plugins.channels.core.BrokerService;
import tak.server.plugins.channels.core.CertValidator;
import tak.server.plugins.channels.core.CertVault;
import tak.server.plugins.channels.core.HttpsGroupsTransport;
import tak.server.plugins.channels.core.PendingEnrollments;

/**
 * Holds a TAK user certificate for each WebTAK user of the Channels plugin, and calls
 * TAK Server's groups API with it over mutual TLS, the way CloudTAK's server does.
 *
 * Reached from the WebTAK page at
 *   PUT /Marti/api/plugins/tak.server.plugins.channels.ChannelsCertBroker/submit/result?action=…
 * It never sends CoT, but TAK Server only loads sender, receiver or interceptor plugins,
 * so it extends MessageSenderBase.
 *
 * Optional settings in conf/plugins/tak.server.plugins.channels.ChannelsCertBroker.yaml:
 *   apiUrl:   https://<this server's hostname>:8443   (must match the server cert's name)
 *   keySize:  2048
 *   dataDir:  conf/plugins/channels-cert-broker
 */
@TakServerPlugin(name = "WebTAK Channels Cert Broker",
        description = "Enrolls a TAK client certificate per WebTAK user and applies Channels choices with it")
public class ChannelsCertBroker extends MessageSenderBase {

    private static final Logger logger = LoggerFactory.getLogger(ChannelsCertBroker.class);

    private volatile BrokerService service;
    private PendingEnrollments pending;

    public ChannelsCertBroker() throws ReservedConfigurationException {
        super();
    }

    @Override
    public void start() {
        try {
            String apiUrl = setting("apiUrl", "https://localhost:8443");
            int keySize = Integer.parseInt(setting("keySize", "2048"));
            if (keySize < 2048) {
                throw new IllegalArgumentException("keySize must be at least 2048");
            }
            Path dataDir = Path.of(setting("dataDir", "conf/plugins/channels-cert-broker"));

            KeyStore trust = loadTrustStore(coreConfigApi.getSecurity().getTls());
            pending = new PendingEnrollments(Duration.ofMinutes(10), 200, Clock.systemUTC());
            service = new BrokerService(keySize, pending, new CertValidator(trust), new CertVault(dataDir),
                    new HttpsGroupsTransport(URI.create(apiUrl), trust, Duration.ofSeconds(15)),
                    Clock.systemUTC());
            logger.info("Channels cert broker started (api {}, key size {}, data {})", apiUrl, keySize,
                    dataDir.toAbsolutePath());
        } catch (Exception e) {
            logger.error("Channels cert broker failed to start", e);
            service = null;
        }
    }

    @Override
    public void stop() {
        if (pending != null) {
            pending.clear();
        }
        service = null;
    }

    @Override
    public PluginResponse onSubmitDataWithResult(Map<String, String> allRequestParams, String data,
                                                 String contentType) {
        BrokerService s = service;
        String json = s == null
                ? "{\"ok\":false,\"error\":\"The Channels cert broker is not running; check the TAK Server plugin log.\"}"
                : s.handle(allRequestParams, data);
        return new PluginResponse(json, "application/json");
    }

    private String setting(String key, String fallback) {
        Object v = config.containsProperty(key) ? config.getProperty(key) : null;
        return v == null ? fallback : v.toString();
    }

    private static KeyStore loadTrustStore(PluginCoreConfigApi.Tls tls) throws Exception {
        String type = tls.getTruststore() == null || tls.getTruststore().isBlank() ? "JKS" : tls.getTruststore();
        KeyStore ks = KeyStore.getInstance(type);
        char[] pass = tls.getTruststorePass() == null ? null : tls.getTruststorePass().toCharArray();
        try (InputStream in = Files.newInputStream(Path.of(tls.getTruststoreFile()))) {
            ks.load(in, pass);
        } catch (IOException e) {
            throw new IOException("Could not read TAK Server truststore " + tls.getTruststoreFile(), e);
        }
        return ks;
    }
}
