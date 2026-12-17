package tak.server.plugins.channels.core;

import java.io.ByteArrayInputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PublicKey;
import java.security.cert.CertPathValidator;
import java.security.cert.CertStore;
import java.security.cert.CertificateFactory;
import java.security.cert.CollectionCertStoreParameters;
import java.security.cert.PKIXBuilderParameters;
import java.security.cert.PKIXCertPathBuilderResult;
import java.security.cert.CertPathBuilder;
import java.security.cert.X509CertSelector;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;

/**
 * Checks a certificate the browser hands back after TAK Server signed the broker's CSR.
 *
 * The browser is not trusted here: it could hand back any certificate. So the broker
 * accepts it only if it chains to a CA in TAK Server's own truststore, carries the public
 * key of the pending key pair, and names the same user in its CN.
 */
public final class CertValidator {

    /** PKCS#9 challengePassword OID, which TAK Server puts in the EKU of "channels" certs. */
    public static final String CHANNELS_EKU = "1.2.840.113549.1.9.7";

    private final KeyStore trustStore;

    public CertValidator(KeyStore trustStore) {
        this.trustStore = trustStore;
    }

    /** Parses PEM (with or without header lines) or bare base64 DER, as TAK Server returns it. */
    public static X509Certificate parse(String text) throws BrokerException {
        String b64 = text
                .replace("-----BEGIN CERTIFICATE-----", "")
                .replace("-----END CERTIFICATE-----", "")
                .replaceAll("\\s", "");
        try {
            byte[] der = Base64.getDecoder().decode(b64);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            return (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(der));
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            throw new BrokerException("The signed certificate could not be read.", e);
        }
    }

    /**
     * @param intermediates the ca0, ca1… entries TAK Server returned with the cert
     * @return the validated chain, leaf first, without the trust anchor
     */
    public List<X509Certificate> validate(X509Certificate leaf, List<X509Certificate> intermediates,
                                          PublicKey expectedKey, String username, Date at) throws BrokerException {
        if (!leaf.getPublicKey().equals(expectedKey)) {
            throw new BrokerException("The signed certificate does not match the key this broker generated.");
        }
        String cn = commonName(leaf);
        if (cn == null || !cn.toLowerCase(Locale.ROOT).equals(username.toLowerCase(Locale.ROOT))) {
            throw new BrokerException("The signed certificate is not for user " + username + ".");
        }
        try {
            leaf.checkValidity(at);
        } catch (GeneralSecurityException e) {
            throw new BrokerException("The signed certificate is expired or not yet valid.", e);
        }
        try {
            X509CertSelector target = new X509CertSelector();
            target.setCertificate(leaf);
            PKIXBuilderParameters params = new PKIXBuilderParameters(trustStore, target);
            params.setRevocationEnabled(false);
            params.setDate(at);
            List<X509Certificate> pool = new ArrayList<>(intermediates);
            pool.add(leaf);
            params.addCertStore(CertStore.getInstance("Collection", new CollectionCertStoreParameters(pool)));
            PKIXCertPathBuilderResult result =
                    (PKIXCertPathBuilderResult) CertPathBuilder.getInstance("PKIX").build(params);
            // Re-validate the built path explicitly so a builder quirk can't skip a check.
            PKIXBuilderParameters vparams = new PKIXBuilderParameters(trustStore, null);
            vparams.setRevocationEnabled(false);
            vparams.setDate(at);
            CertPathValidator.getInstance("PKIX").validate(result.getCertPath(), vparams);
            List<X509Certificate> chain = new ArrayList<>();
            result.getCertPath().getCertificates().forEach(c -> chain.add((X509Certificate) c));
            return chain;
        } catch (GeneralSecurityException e) {
            throw new BrokerException("The signed certificate was not issued by this TAK Server's CA.", e);
        }
    }

    public static boolean hasChannelsEku(X509Certificate cert) {
        try {
            List<String> eku = cert.getExtendedKeyUsage();
            return eku != null && eku.contains(CHANNELS_EKU);
        } catch (java.security.cert.CertificateParsingException e) {
            return false;
        }
    }

    static String commonName(X509Certificate cert) {
        try {
            LdapName dn = new LdapName(cert.getSubjectX500Principal().getName());
            for (Rdn rdn : dn.getRdns()) {
                if ("CN".equalsIgnoreCase(rdn.getType())) {
                    return String.valueOf(rdn.getValue());
                }
            }
            return null;
        } catch (InvalidNameException e) {
            return null;
        }
    }
}
