package uniremote.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey

class VidaaDefaultsTest {
    @Test
    fun defaultClientIdentityParsesAndMatches() {
        val cert = Tls.parseCertificate(VidaaDefaults.clientCertPem)
        val key = Tls.parsePrivateKey(VidaaDefaults.clientKeyPem) as? RSAPrivateKey
        assertTrue(cert.subjectX500Principal.name.contains("CN=remoteclientmobile"))
        assertTrue(cert.issuerX500Principal.name.contains("CN=RemoteCA"))
        assertTrue(key != null)
        val pub = cert.publicKey as RSAPublicKey
        assertEquals(pub.modulus, key!!.modulus)
    }
}
