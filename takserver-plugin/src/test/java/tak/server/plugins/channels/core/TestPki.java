package tak.server.plugins.channels.core;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.concurrent.atomic.AtomicLong;

import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequest;

/** A throwaway CA, generated in memory for each test run, that signs CSRs the way TAK Server does. */
final class TestPki {

    private static final AtomicLong SERIAL = new AtomicLong(1);

    final KeyPair caKeys = CsrFactory.newKeyPair(2048);
    final X509Certificate caCert;

    TestPki(String name) throws Exception {
        X500Name dn = new X500Name("CN=" + name);
        X509v3CertificateBuilder b = new JcaX509v3CertificateBuilder(dn, serial(),
                Date.from(Instant.now().minus(1, ChronoUnit.DAYS)), Date.from(Instant.now().plus(3650, ChronoUnit.DAYS)),
                dn, caKeys.getPublic());
        b.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        caCert = sign(b);
    }

    KeyStore trustStore() throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setCertificateEntry("ca", caCert);
        return ks;
    }

    /** Signs a base64 DER CSR, adding the channels EKU like signClient does when ?version= is sent. */
    X509Certificate signCsr(String csrB64, boolean channelsEku, int days) throws Exception {
        PKCS10CertificationRequest csr = new JcaPKCS10CertificationRequest(Base64.getDecoder().decode(csrB64));
        PublicKey pub = new JcaPKCS10CertificationRequest(csr).getPublicKey();
        return issue(csr.getSubject(), pub, channelsEku, days, null);
    }

    X509Certificate issue(X500Name subject, PublicKey pub, boolean channelsEku, int days, String dnsName)
            throws Exception {
        X509v3CertificateBuilder b = new JcaX509v3CertificateBuilder(new X500Name(caCert.getSubjectX500Principal().getName()),
                serial(), Date.from(Instant.now().minus(1, ChronoUnit.HOURS)),
                Date.from(Instant.now().plus(days, ChronoUnit.DAYS)), subject, pub);
        KeyPurposeId[] purposes = channelsEku
                ? new KeyPurposeId[] {KeyPurposeId.id_kp_clientAuth,
                        KeyPurposeId.getInstance(new ASN1ObjectIdentifier(CertValidator.CHANNELS_EKU))}
                : new KeyPurposeId[] {dnsName == null ? KeyPurposeId.id_kp_clientAuth : KeyPurposeId.id_kp_serverAuth};
        b.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(purposes));
        if (dnsName != null) {
            b.addExtension(Extension.subjectAlternativeName, false,
                    new GeneralNames(new GeneralName(GeneralName.dNSName, dnsName)));
        }
        return sign(b);
    }

    static String pem(X509Certificate c) throws Exception {
        return "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder().encodeToString(c.getEncoded())
                + "\n-----END CERTIFICATE-----\n";
    }

    /** TAK Server's v2 JSON puts the bare base64 body in signedCert / ca0. */
    static String bare(X509Certificate c) throws Exception {
        return Base64.getEncoder().encodeToString(c.getEncoded());
    }

    private X509Certificate sign(X509v3CertificateBuilder b) throws Exception {
        return new JcaX509CertificateConverter().getCertificate(
                b.build(new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate())));
    }

    private static BigInteger serial() {
        return BigInteger.valueOf(SERIAL.getAndIncrement());
    }
}
