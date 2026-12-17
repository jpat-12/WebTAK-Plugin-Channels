package tak.server.plugins.channels.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Per-user certificates and private keys on disk, each file sealed with AES-256-GCM.
 *
 * The data key lives next to the files in master.key, readable only by the TAK Server
 * user. That protects the keys in backups and copies of the vault folder, not against
 * someone who already runs as the tak user (who could read TAK Server's CA anyway).
 */
public final class CertVault {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path dir;
    private final SecretKeySpec dataKey;

    public CertVault(Path dir) throws IOException {
        this.dir = dir;
        createPrivateDir(dir);
        this.dataKey = new SecretKeySpec(loadOrCreateKey(dir.resolve("master.key")), "AES");
    }

    public synchronized void save(UserCredential cred) throws IOException {
        JSONObject json = new JSONObject()
                .put("username", cred.username())
                .put("key", b64(cred.key().getEncoded()))
                .put("notAfter", cred.notAfter().toEpochMilli())
                .put("channels", cred.channels())
                .put("tokenHash", b64(cred.tokenHash()));
        JSONArray chain = new JSONArray();
        for (X509Certificate c : cred.chain()) {
            try {
                chain.put(b64(c.getEncoded()));
            } catch (GeneralSecurityException e) {
                throw new IOException("Could not encode certificate", e);
            }
        }
        json.put("chain", chain);

        Path file = fileFor(cred.username());
        byte[] sealed = seal(json.toString().getBytes(StandardCharsets.UTF_8), file.getFileName().toString());
        Path tmp = Files.createTempFile(dir, ".vault", ".tmp");
        restrict(tmp);
        Files.write(tmp, sealed);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** @return the stored credential, or null if this user has none. */
    public synchronized UserCredential load(String username) throws IOException {
        Path file = fileFor(username);
        if (!Files.exists(file)) {
            return null;
        }
        JSONObject json = new JSONObject(new String(
                open(Files.readAllBytes(file), file.getFileName().toString()), StandardCharsets.UTF_8));
        try {
            List<X509Certificate> chain = new ArrayList<>();
            JSONArray arr = json.getJSONArray("chain");
            for (int i = 0; i < arr.length(); i++) {
                chain.add(CertValidator.parse(arr.getString(i)));
            }
            var key = KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(json.getString("key"))));
            return new UserCredential(json.getString("username"), key, chain,
                    Instant.ofEpochMilli(json.getLong("notAfter")), json.getBoolean("channels"),
                    Base64.getDecoder().decode(json.getString("tokenHash")));
        } catch (GeneralSecurityException | BrokerException e) {
            throw new IOException("Vault entry for " + username + " is unreadable", e);
        }
    }

    public synchronized void delete(String username) throws IOException {
        Files.deleteIfExists(fileFor(username));
    }

    private Path fileFor(String username) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest(username.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            return dir.resolve(HexFormat.of().formatHex(h) + ".vault");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] seal(byte[] plain, String aad) throws IOException {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, dataKey, new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            byte[] ct = c.doFinal(plain);
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IOException("Could not encrypt vault entry", e);
        }
    }

    private byte[] open(byte[] sealed, String aad) throws IOException {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, dataKey, new GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES));
            c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            return c.doFinal(sealed, IV_BYTES, sealed.length - IV_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IOException("Vault entry failed its integrity check", e);
        }
    }

    private static byte[] loadOrCreateKey(Path keyFile) throws IOException {
        if (Files.exists(keyFile)) {
            byte[] key = Files.readAllBytes(keyFile);
            if (key.length != 32) {
                throw new IOException(keyFile + " is not a 32-byte key");
            }
            return key;
        }
        byte[] key = new byte[32];
        RANDOM.nextBytes(key);
        try {
            Files.createFile(keyFile);
        } catch (FileAlreadyExistsException e) {
            return loadOrCreateKey(keyFile);
        }
        restrict(keyFile);
        Files.write(keyFile, key);
        return key;
    }

    private static void createPrivateDir(Path dir) throws IOException {
        Files.createDirectories(dir);
        try {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
        } catch (UnsupportedOperationException e) {
            // Non-POSIX filesystem (dev on Windows); TAK Server itself runs on Linux.
        }
    }

    private static void restrict(Path file) throws IOException {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException e) {
            // See createPrivateDir.
        }
    }

    private static String b64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }
}
