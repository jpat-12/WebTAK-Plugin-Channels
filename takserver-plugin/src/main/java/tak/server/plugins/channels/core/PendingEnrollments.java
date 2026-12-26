package tak.server.plugins.channels.core;

import java.security.KeyPair;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Key pairs waiting for TAK Server to sign their CSR, one per username, in memory only.
 *
 * The endpoint that fills this is reachable by anyone who can reach the plugin API, so it
 * is bounded: entries expire, a username holds at most one, and the map has a hard cap.
 */
public final class PendingEnrollments {

    private record Entry(KeyPair keyPair, Instant expires) { }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Duration ttl;
    private final int max;
    private final Clock clock;

    public PendingEnrollments(Duration ttl, int max, Clock clock) {
        this.ttl = ttl;
        this.max = max;
        this.clock = clock;
    }

    /**
     * Returns the key pair already waiting for this username, or stores and returns a new one.
     *
     * A second "begin" must not replace the first one's key: anyone can call it with any
     * username, and a replaced key would make the real user's signed certificate useless.
     * The expiry is not extended either, so repeat calls can't keep a key alive.
     */
    public synchronized KeyPair getOrCreate(String username, Supplier<KeyPair> fresh) throws BrokerException {
        prune();
        String key = key(username);
        Entry existing = entries.get(key);
        if (existing != null) {
            return existing.keyPair();
        }
        if (entries.size() >= max) {
            throw new BrokerException("Too many enrollments in progress; try again in a minute.");
        }
        KeyPair keyPair = fresh.get();
        entries.put(key, new Entry(keyPair, clock.instant().plus(ttl)));
        return keyPair;
    }

    /** Removes and returns the pending key pair, or null if there is none or it expired. */
    public synchronized KeyPair take(String username) {
        prune();
        Entry e = entries.remove(key(username));
        return e == null ? null : e.keyPair();
    }

    /** Puts a taken key pair back, keeping its slot, after a completion attempt failed. */
    public synchronized void restore(String username, KeyPair keyPair) {
        entries.putIfAbsent(key(username), new Entry(keyPair, clock.instant().plus(ttl)));
    }

    public synchronized void clear() {
        entries.clear();
    }

    private void prune() {
        Instant now = clock.instant();
        entries.values().removeIf(e -> !e.expires().isAfter(now));
    }

    private static String key(String username) {
        return username.toLowerCase(Locale.ROOT);
    }
}
