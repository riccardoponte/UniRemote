package uniremote.core.security

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.util.Date

/** Genera il certificato client autofirmato usato dal protocollo Android TV Remote v2. */
object TvCertificate {
    fun generateClientIdentity(commonName: String = "UniRemote", validityDays: Long = 3650): ClientIdentity {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048, SecureRandom())
        val keyPair = generator.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val notAfter = Date(now + validityDays * 24L * 60 * 60 * 1000)
        val subject = X500Name("CN=$commonName, O=UniRemote")
        val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)

        val certificateBuilder = JcaX509v3CertificateBuilder(subject, serial, notBefore, notAfter, subject, keyPair.public)
        val signer = JcaContentSignerBuilder("SHA256WithRSA").build(keyPair.private)
        val certificate = JcaX509CertificateConverter().getCertificate(certificateBuilder.build(signer))
        return ClientIdentity(
            certificate = certificate,
            privateKey = keyPair.private,
            certPem = Tls.encodeCertificatePem(certificate),
            keyPem = Tls.encodePrivateKeyPem(keyPair.private),
        )
    }
}
