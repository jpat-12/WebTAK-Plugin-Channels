package tak.server.plugins.channels.core;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder;

/**
 * Builds the key pair and PKCS#10 request that TAK Server's signClient endpoint signs.
 *
 * TAK Server (CertManagerService.validateCSR) accepts a CSR only when its subject is
 * exactly the /tls/config name entries plus one CN equal to the signed-in username, so
 * that is all this puts in it. That check is also what makes the broker safe: a CSR
 * built for someone else's username cannot be signed by anyone but that person.
 */
public final class CsrFactory {

    private static final Map<String, ASN1ObjectIdentifier> RDN_TYPES = Map.of(
            "C", BCStyle.C,
            "ST", BCStyle.ST,
            "L", BCStyle.L,
            "O", BCStyle.O,
            "OU", BCStyle.OU,
            "DC", BCStyle.DC,
            "EMAILADDRESS", BCStyle.EmailAddress);

    private CsrFactory() { }

    public static KeyPair newKeyPair(int bits) {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(bits);
            return gen.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("RSA is not available in this JVM", e);
        }
    }

    public static X500Name subject(String username, List<NameEntry> entries) throws BrokerException {
        X500NameBuilder builder = new X500NameBuilder(BCStyle.INSTANCE);
        for (NameEntry entry : entries) {
            ASN1ObjectIdentifier oid = RDN_TYPES.get(entry.name().toUpperCase(Locale.ROOT));
            if (oid == null) {
                throw new BrokerException("Unsupported certificate subject field: " + entry.name());
            }
            builder.addRDN(oid, entry.value());
        }
        builder.addRDN(BCStyle.CN, username);
        return builder.build();
    }

    /** @return the DER-encoded PKCS#10 request, signed with SHA256withRSA. */
    public static byte[] csr(KeyPair keyPair, X500Name subject) {
        try {
            PKCS10CertificationRequest req = new JcaPKCS10CertificationRequestBuilder(subject, keyPair.getPublic())
                    .build(new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate()));
            return req.getEncoded();
        } catch (OperatorCreationException | java.io.IOException e) {
            throw new IllegalStateException("Could not build the certificate request", e);
        }
    }
}
