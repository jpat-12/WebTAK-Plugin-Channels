package tak.server.plugins.channels.core;

import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.List;

/**
 * One user's enrolled certificate as the broker keeps it.
 *
 * @param chain      leaf first, then any intermediates (not the trust anchor)
 * @param tokenHash  SHA-256 of the broker session token the user's browser holds
 */
public record UserCredential(String username, PrivateKey key, List<X509Certificate> chain,
                             Instant notAfter, boolean channels, byte[] tokenHash) {

    public UserCredential {
        chain = List.copyOf(chain);
        tokenHash = tokenHash.clone();
    }

    @Override
    public byte[] tokenHash() {
        return tokenHash.clone();
    }
}
