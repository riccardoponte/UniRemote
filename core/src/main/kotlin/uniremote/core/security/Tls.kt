package uniremote.core.security

import okhttp3.OkHttpClient
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import java.io.File
import java.io.StringReader
import java.net.InetAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.KeyManager
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedTrustManager

data class ClientIdentity(
    val certificate: X509Certificate,
    val privateKey: PrivateKey,
    val certPem: String,
    val keyPem: String,
)

object IpAddresses {
    fun normalize(ip: String): String = ip.trim().removePrefix("[").removeSuffix("]").substringBefore('%')

    fun same(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        return normalize(a).equals(normalize(b), ignoreCase = true)
    }
}

/**
 * Trust manager per i certificati autofirmati delle TV.
 * Accetta un certificato solo se l'handshake TLS avviene verso [allowedIp].
 * Ogni altro peer, e ogni verifica senza contesto socket, viene rifiutata:
 * la verifica TLS globale del processo non viene mai disattivata.
 */
class PinnedIpTrustManager(private val allowedIp: String) : X509ExtendedTrustManager() {
    private fun verifyPeer(peer: InetAddress?) {
        val peerIp = peer?.hostAddress
        if (!IpAddresses.same(peerIp, allowedIp)) {
            throw CertificateException("Certificato TLS rifiutato: peer $peerIp diverso dalla TV selezionata ($allowedIp)")
        }
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
        if (socket == null) throw CertificateException("Verifica TLS senza socket non consentita")
        verifyPeer(socket.inetAddress)
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
        throw CertificateException("Verifica TLS su SSLEngine non consentita")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Verifica TLS senza contesto socket non consentita")
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
        throw CertificateException("Autenticazione client non prevista")
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
        throw CertificateException("Autenticazione client non prevista")
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Autenticazione client non prevista")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

object Tls {
    private const val KEYSTORE_PASSWORD = "uniremote-local"

    fun sslContextForIp(ip: String, identity: ClientIdentity? = null): SSLContext {
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(identity?.let { keyManagers(it) }, arrayOf(PinnedIpTrustManager(ip)), null)
        return ctx
    }

    fun hostnameVerifierForIp(ip: String): HostnameVerifier =
        HostnameVerifier { hostname, _ -> IpAddresses.same(hostname, ip) }

    /** Client OkHttp con TLS accettato solo verso [ip] (e certificato client opzionale). */
    fun okHttpClientBuilderForIp(
        ip: String,
        identity: ClientIdentity? = null,
        connectTimeoutMs: Long = 5_000,
        readTimeoutMs: Long = 5_000,
    ): OkHttpClient.Builder {
        val trustManager = PinnedIpTrustManager(ip)
        val ctx = sslContextForIp(ip, identity)
        return OkHttpClient.Builder()
            .sslSocketFactory(ctx.socketFactory, trustManager)
            .hostnameVerifier(hostnameVerifierForIp(ip))
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
    }

    private fun keyManagers(identity: ClientIdentity): Array<KeyManager> {
        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)
        keyStore.setKeyEntry("client", identity.privateKey, KEYSTORE_PASSWORD.toCharArray(), arrayOf(identity.certificate))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, KEYSTORE_PASSWORD.toCharArray())
        return kmf.keyManagers
    }

    fun encodeCertificatePem(cert: X509Certificate): String {
        val body = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(cert.encoded)
        return "-----BEGIN CERTIFICATE-----\n$body\n-----END CERTIFICATE-----\n"
    }

    fun encodePrivateKeyPem(key: PrivateKey): String {
        val body = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(key.encoded)
        return "-----BEGIN PRIVATE KEY-----\n$body\n-----END PRIVATE KEY-----\n"
    }

    fun parseCertificate(pem: String): X509Certificate {
        val der = pemBody(pem)
        return CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
    }

    fun parsePrivateKey(pem: String): PrivateKey {
        val normalized = pem.trim()
        PEMParser(StringReader(normalized)).use { parser ->
            when (val obj = parser.readObject()) {
                is PEMKeyPair -> return JcaPEMKeyConverter().getKeyPair(obj).private
                is org.bouncycastle.asn1.pkcs.PrivateKeyInfo -> return JcaPEMKeyConverter().getPrivateKey(obj)
                is org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo -> throw IllegalArgumentException("Chiave privata cifrata non supportata")
            }
        }
        // Fallback: PKCS#8 DER/BASE64 senza intestazione PEM
        val der = pemBody(normalized)
        for (algorithm in listOf("RSA", "EC")) {
            runCatching {
                return KeyFactory.getInstance(algorithm).generatePrivate(PKCS8EncodedKeySpec(der))
            }
        }
        throw IllegalArgumentException("Chiave privata PEM non riconosciuta")
    }

    fun loadClientIdentity(certPath: String, keyPath: String): ClientIdentity {
        val certFile = File(certPath)
        val keyFile = File(keyPath)
        require(certFile.isFile) { "Certificato client non trovato: $certPath" }
        require(keyFile.isFile) { "Chiave privata client non trovata: $keyPath" }
        val cert = parseCertificate(certFile.readText())
        val key = parsePrivateKey(keyFile.readText())
        return ClientIdentity(cert, key, encodeCertificatePem(cert), encodePrivateKeyPem(key))
    }

    private fun pemBody(pem: String): ByteArray {
        val cleaned = pem.lineSequence()
            .filterNot { it.trim().startsWith("-----") }
            .joinToString("")
            .filterNot { it.isWhitespace() }
        return Base64.getDecoder().decode(cleaned)
    }

    /** Crea un socket TLS verso [ip]:[port] con verifica del certificato bloccata sull'IP. */
    fun openPinnedTlsSocket(ip: String, port: Int, identity: ClientIdentity?, connectTimeoutMs: Int = 5_000): SSLSocket {
        val ctx = sslContextForIp(ip, identity)
        val socket = ctx.socketFactory.createSocket() as SSLSocket
        try {
            socket.soTimeout = connectTimeoutMs
            socket.connect(java.net.InetSocketAddress(ip, port), connectTimeoutMs)
            socket.startHandshake()
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }
}
