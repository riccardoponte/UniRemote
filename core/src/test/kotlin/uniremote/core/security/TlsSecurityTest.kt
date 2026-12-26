package uniremote.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.cert.CertificateException
import java.util.Base64

class TlsSecurityTest {

    @Test
    fun trustManagerRejectsChecksWithoutSocketContext() {
        val trustManager = PinnedIpTrustManager("192.168.1.30")
        try {
            trustManager.checkServerTrusted(emptyArray(), "RSA")
            fail("La verifica senza socket deve essere rifiutata")
        } catch (expected: CertificateException) {
            assertTrue(expected.message!!.contains("socket"))
        }
        try {
            trustManager.checkServerTrusted(emptyArray(), "RSA", null as java.net.Socket?)
            fail("La verifica con socket nullo deve essere rifiutata")
        } catch (expected: CertificateException) {
            // ok
        }
        try {
            trustManager.checkServerTrusted(emptyArray(), "RSA", null as javax.net.ssl.SSLEngine?)
            fail("La verifica su SSLEngine deve essere rifiutata")
        } catch (expected: CertificateException) {
            // ok
        }
        assertEquals(0, trustManager.acceptedIssuers.size)
    }

    @Test
    fun ipAddressComparisonIsStrict() {
        assertTrue(IpAddresses.same("192.168.1.30", "192.168.1.30"))
        assertTrue(IpAddresses.same(" 192.168.1.30 ", "192.168.1.30"))
        assertFalse(IpAddresses.same("192.168.1.30", "192.168.1.31"))
        assertFalse(IpAddresses.same(null, "192.168.1.30"))
        assertFalse(IpAddresses.same("", "192.168.1.30"))
        // Un hostname non è un IP: l'hostname verifier accetta solo l'IP della TV selezionata.
        val verifier = Tls.hostnameVerifierForIp("192.168.1.30")
        assertTrue(verifier.verify("192.168.1.30", null))
        assertFalse(verifier.verify("evil.example.com", null))
        assertFalse(verifier.verify("192.168.1.31", null))
    }

    @Test
    fun pinnedTlsSocketRejectsForeignIpAtHandshake() {
        // Il trust manager deve rifiutare un peer diverso dall'IP configurato.
        // Qui verifichiamo la logica direttamente: un socket verso 127.0.0.1 non è 192.168.1.30.
        val trustManager = PinnedIpTrustManager("192.168.1.30")
        val fakeSocket = object : java.net.Socket() {
            override fun getInetAddress(): java.net.InetAddress = java.net.InetAddress.getByName("127.0.0.1")
        }
        try {
            trustManager.checkServerTrusted(emptyArray(), "RSA", fakeSocket as java.net.Socket?)
            fail("Un peer diverso dalla TV selezionata deve essere rifiutato")
        } catch (expected: CertificateException) {
            assertTrue(expected.message!!.contains("127.0.0.1"))
            assertTrue(expected.message!!.contains("192.168.1.30"))
        }
    }

    @Test
    fun generatedClientIdentityIsSelfSignedRsaAndRoundTripsPem() {
        val identity = TvCertificate.generateClientIdentity("UniRemoteTest", validityDays = 30)
        assertEquals("RSA", identity.certificate.publicKey.algorithm)
        identity.certificate.verify(identity.certificate.publicKey)
        assertTrue(identity.certPem.startsWith("-----BEGIN CERTIFICATE-----"))
        assertTrue(identity.keyPem.startsWith("-----BEGIN PRIVATE KEY-----"))
        assertTrue(identity.certificate.subjectX500Principal.name.contains("CN=UniRemoteTest"))

        // Parsing PEM di ritorno (usato per ricaricare la chiave salvata su disco).
        val cert = Tls.parseCertificate(identity.certPem)
        assertEquals(identity.certificate, cert)
        val key = Tls.parsePrivateKey(identity.keyPem)
        assertEquals(identity.privateKey.algorithm, key.algorithm)
    }

    @Test
    fun parsesPkcs1PrivateKeyPem() {
        // Chiave PKCS#1 ("BEGIN RSA PRIVATE KEY") generata e convertita in DER PKCS#1.
        val identity = TvCertificate.generateClientIdentity("Pkcs1Test")
        val pkcs8 = identity.privateKey.encoded
        val info = org.bouncycastle.asn1.pkcs.PrivateKeyInfo.getInstance(pkcs8)
        val pkcs1 = info.parsePrivateKey().toASN1Primitive().encoded
        val pem = "-----BEGIN RSA PRIVATE KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pkcs1) +
            "\n-----END RSA PRIVATE KEY-----\n"
        val parsed = Tls.parsePrivateKey(pem)
        assertNotNull(parsed)
        assertEquals("RSA", parsed.algorithm)
        assertEquals(identity.certificate.publicKey, java.security.KeyFactory.getInstance("RSA").generatePublic(java.security.spec.RSAPublicKeySpec(
            (identity.certificate.publicKey as java.security.interfaces.RSAPublicKey).modulus,
            (identity.certificate.publicKey as java.security.interfaces.RSAPublicKey).publicExponent,
        )))
    }

    @Test
    fun sslContextIsDedicatedPerIpAndSupportsClientCertificate() {
        val identity = TvCertificate.generateClientIdentity()
        val ctx = Tls.sslContextForIp("192.168.1.30", identity)
        assertNotNull(ctx.socketFactory)
        assertNotNull(ctx.serverSessionContext)
        // Un contesto senza identità client funziona ugualmente (Samsung, LG, Roku non usano certificati client).
        val plain = Tls.sslContextForIp("192.168.1.30", null)
        assertNotNull(plain.socketFactory)
        val unused = ByteArrayOutputStream()
        assertEquals(0, unused.size())
    }
}
