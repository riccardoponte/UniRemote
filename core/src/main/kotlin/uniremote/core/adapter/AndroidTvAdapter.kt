package uniremote.core.adapter

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvBrand
import uniremote.core.model.TvCapabilities
import uniremote.core.protocol.AndroidTvProtocol
import uniremote.core.protocol.AndroidTvProtocol.Incoming
import uniremote.core.protocol.ProtoStream
import uniremote.core.security.ClientIdentity
import uniremote.core.security.Tls
import uniremote.core.security.TvCertificate
import uniremote.core.store.SavedDevice
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLSocket

/**
 * Android TV / Google TV Remote v2 (Sony, TCL, Philips, Hisense Android, Chromecast Google TV…).
 * - Pairing: TLS su 6467 con certificato client generato in locale; la TV mostra un codice
 *   esadecimale di 6 caratteri.
 * - Comandi: TLS su 6466 con lo stesso certificato client; keycode Android via `RemoteKeyInject`.
 */
class AndroidTvAdapter(initial: SavedDevice) : TvAdapter, PinPairing {
    private var saved = initial
    override val id: String get() = saved.id
    override val brand: TvBrand = TvBrand.ANDROID_TV
    override val name: String get() = saved.name
    override val ip: String get() = saved.ip
    override val capabilities: TvCapabilities = TvCapabilities.forBrand(TvBrand.ANDROID_TV)

    @Volatile
    override var isConnected: Boolean = false
        private set

    @Volatile
    override var onConnectionLost: (() -> Unit)? = null

    @Volatile
    override var awaitingPin: Boolean = false
        private set
    override val pinLength: Int = 6
    override val pinIsHex: Boolean = true

    private var identity: ClientIdentity? = null
    private val writeLock = Any()

    // --- canale comandi (6466)
    private var remoteSocket: Socket? = null
    private var remoteOut: OutputStream? = null
    @Volatile
    private var remoteRunning = false
    private var sessionReady: CompletableDeferred<Unit>? = null
    @Volatile
    private var activeFeatures = AndroidTvProtocol.DESIRED_FEATURES
    @Volatile
    private var imeCounter = 0
    @Volatile
    private var fieldCounter = 0

    // --- sessione di pairing (6467)
    private var pairingSocket: Socket? = null
    private var pairingOut: OutputStream? = null
    @Volatile
    private var pairingRunning = false
    @Volatile
    private var serverCertificate: X509Certificate? = null
    private var pairingStarted: CompletableDeferred<Unit>? = null
    private var pairingFinished: CompletableDeferred<Unit>? = null
    @Volatile
    private var pairingFailure: String? = null

    // ------------------------------------------------------------------ pairing

    override suspend fun pair(pin: String?) = withContext(Dispatchers.IO) {
        if (pin == null) startPairing() else finishPairing(pin)
    }

    private suspend fun startPairing() {
        closePairing()
        val id = identity ?: loadIdentity() ?: TvCertificate.generateClientIdentity().also { identity = it }
        identity = id
        val socket = try {
            Tls.openPinnedTlsSocket(ip, AndroidTvProtocol.PAIRING_PORT, id, connectTimeoutMs = 5_000)
        } catch (e: Exception) {
            throw TvRemoteException(
                "Impossibile avviare l'associazione con ${saved.name} (${saved.ip}:6467). La TV è accesa e sulla stessa rete?",
                ErrorKind.TV_OFFLINE,
                e,
            )
        }
        socket.soTimeout = 0
        pairingSocket = socket
        pairingOut = socket.outputStream
        serverCertificate = runCatching { socket.session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
        serverCertificate?.let { cert ->
            val (_, mac) = AndroidTvProtocol.parseTvNameAndMac(cert.subjectX500Principal.name)
            if (mac != null) saved = saved.copy(mac = mac)
        }
        pairingFailure = null
        val started = CompletableDeferred<Unit>()
        pairingStarted = started
        pairingRunning = true
        Thread({ pairingReadLoop(socket) }, "uniremote-atv-pairing").apply { isDaemon = true; start() }

        sendPairing(AndroidTvProtocol.pairingRequest("UniRemote"))
        try {
            withTimeout(10_000) { started.await() }
        } catch (e: TimeoutCancellationException) {
            closePairing()
            throw TvRemoteException(pairingFailure ?: "La TV non ha risposto all'associazione (timeout).", ErrorKind.TIMEOUT)
        } catch (e: CancellationException) {
            closePairing()
            throw e
        } catch (e: Exception) {
            val reason = pairingFailure
            closePairing()
            throw TvRemoteException(reason ?: "La TV ha chiuso la sessione di associazione. Riprova.", if (reason != null) ErrorKind.PAIRING_REJECTED else ErrorKind.TIMEOUT)
        }
        awaitingPin = true
        // Il certificato client va conservato: è la credenziale di pairing.
        saved = saved.copy(tlsClientCertPem = saved.tlsClientCertPem ?: id.certPem, tlsClientKeyPem = saved.tlsClientKeyPem ?: id.keyPem)
    }

    private fun pairingReadLoop(socket: Socket) {
        try {
            val stream = ProtoStream(socket.getInputStream())
            while (pairingRunning) {
                val raw = stream.readMessage() ?: break
                val message = runCatching { AndroidTvProtocol.parsePairingMessage(raw) }.getOrNull() ?: continue
                if (message.status != AndroidTvProtocol.PROTOCOL_OK) {
                    pairingFailure = when (message.status) {
                        402 -> "Codice rifiutato dalla TV (stato 402). Ripeti l'associazione."
                        401 -> "Configurazione di associazione rifiutata dalla TV (stato 401)."
                        else -> "La TV ha rifiutato l'associazione (stato ${message.status})."
                    }
                    break
                }
                when (message.kind) {
                    AndroidTvProtocol.PairingKind.REQUEST_ACK -> sendPairing(AndroidTvProtocol.pairingOptions())
                    AndroidTvProtocol.PairingKind.OPTIONS -> sendPairing(AndroidTvProtocol.pairingConfiguration())
                    AndroidTvProtocol.PairingKind.CONFIGURATION_ACK -> pairingStarted?.complete(Unit)
                    AndroidTvProtocol.PairingKind.SECRET_ACK -> pairingFinished?.complete(Unit)
                    AndroidTvProtocol.PairingKind.UNKNOWN -> {}
                }
            }
        } catch (e: Exception) {
            // socket chiuso o messaggio malformato: gestito sotto
        } finally {
            if (pairingRunning) {
                pairingRunning = false
                val error = IOException(pairingFailure ?: "sessione di associazione chiusa dalla TV")
                pairingStarted?.completeExceptionally(error)
                pairingFinished?.completeExceptionally(error)
                closeSocketQuietly(socket)
            }
        }
    }

    private suspend fun finishPairing(pin: String) {
        val code = pin.trim().uppercase()
        if (code.length != 6 || !code.all { it in "0123456789ABCDEF" }) {
            throw TvRemoteException("Il codice deve avere 6 caratteri esadecimali (0-9, A-F).", ErrorKind.INVALID_PIN)
        }
        if (!awaitingPin) throw TvRemoteException("Nessuna associazione in corso.", ErrorKind.PAIRING_REQUIRED)
        val id = identity ?: loadIdentity() ?: throw TvRemoteException("Certificato client mancante: riavvia l'associazione.", ErrorKind.GENERAL)
        val serverCert = serverCertificate ?: throw TvRemoteException("Certificato della TV non disponibile: riavvia l'associazione.", ErrorKind.GENERAL)
        val secret = try {
            AndroidTvProtocol.computePairingSecret(id.certificate, serverCert, code)
        } catch (e: Exception) {
            throw TvRemoteException("Codice non valido: ${e.message}", ErrorKind.INVALID_PIN)
        }
        if (!AndroidTvProtocol.pairingCodeMatches(secret, code)) {
            // Controllo locale: il codice è stato trascritto male, la sessione TV resta aperta.
            throw TvRemoteException("Codice errato: controlla il codice mostrato sulla TV.", ErrorKind.INVALID_PIN)
        }
        val finished = CompletableDeferred<Unit>()
        pairingFinished = finished
        try {
            sendPairing(AndroidTvProtocol.pairingSecret(secret))
            withTimeout(10_000) { finished.await() }
        } catch (e: TimeoutCancellationException) {
            val reason = pairingFailure
            finishPairingState()
            throw TvRemoteException(reason ?: "La TV non ha confermato il codice (timeout).", if (reason != null) ErrorKind.PAIRING_REJECTED else ErrorKind.TIMEOUT)
        } catch (e: CancellationException) {
            finishPairingState()
            throw e
        } catch (e: Exception) {
            val reason = pairingFailure
            finishPairingState()
            throw TvRemoteException(reason ?: "Associazione rifiutata dalla TV. Ripeti l'associazione.", ErrorKind.PAIRING_REJECTED)
        }
        finishPairingState()
        saved = saved.copy(tlsClientCertPem = id.certPem, tlsClientKeyPem = id.keyPem, paired = true)
    }

    private fun finishPairingState() {
        awaitingPin = false
        closePairing()
    }

    private fun sendPairing(message: ByteArray) {
        val out = pairingOut ?: throw TvRemoteException("Sessione di associazione non attiva.", ErrorKind.PAIRING_REQUIRED)
        synchronized(writeLock) {
            out.write(ProtoStream.frame(message))
            out.flush()
        }
    }

    private fun closePairing() {
        pairingRunning = false
        pairingStarted?.takeIf { !it.isCompleted }?.completeExceptionally(IOException("associazione interrotta"))
        pairingFinished?.takeIf { !it.isCompleted }?.completeExceptionally(IOException("associazione interrotta"))
        closeSocketQuietly(pairingSocket)
        pairingSocket = null
        pairingOut = null
    }

    // ------------------------------------------------------------------ canale comandi

    override suspend fun connect() = withContext(Dispatchers.IO) {
        if (isConnected) return@withContext
        if (!saved.paired || saved.tlsClientCertPem.isNullOrBlank() || saved.tlsClientKeyPem.isNullOrBlank()) {
            throw TvRemoteException(
                "TV non ancora associata: avvia l'associazione e inserisci il codice mostrato sullo schermo.",
                ErrorKind.PAIRING_REQUIRED,
            )
        }
        closeRemote()
        val id = loadIdentity() ?: throw TvRemoteException(
            "Chiave client non valida: rimuovi l'associazione e ripeti il pairing.",
            ErrorKind.AUTH_FAILED,
        )
        identity = id
        val socket = try {
            Tls.openPinnedTlsSocket(ip, AndroidTvProtocol.REMOTE_PORT, id, connectTimeoutMs = 5_000)
        } catch (e: Exception) {
            throw TvRemoteException(
                "Collegamento TLS alla TV non riuscito. Se la TV è stata riavviata o ha dimenticato il telecomando, rimuovi l'associazione e ripeti il pairing. (${e.message ?: e.javaClass.simpleName})",
                ErrorKind.AUTH_FAILED,
                e,
            )
        }
        socket.soTimeout = 0
        remoteSocket = socket
        remoteOut = socket.outputStream
        val ready = CompletableDeferred<Unit>()
        sessionReady = ready
        remoteRunning = true
        Thread({ remoteReadLoop(socket) }, "uniremote-atv-remote").apply { isDaemon = true; start() }
        try {
            withTimeout(8_000) { ready.await() }
        } catch (e: TimeoutCancellationException) {
            closeRemote()
            throw TvRemoteException("La TV non ha completato l'handshake del telecomando (timeout).", ErrorKind.TIMEOUT)
        } catch (e: CancellationException) {
            closeRemote()
            throw e
        } catch (e: Exception) {
            closeRemote()
            throw TvRemoteException(
                "Connessione chiusa dalla TV. Ripeti l'associazione se il problema continua.",
                ErrorKind.TV_OFFLINE,
                e,
            )
        }
    }

    private fun remoteReadLoop(socket: Socket) {
        try {
            val stream = ProtoStream(socket.getInputStream())
            while (remoteRunning) {
                val raw = stream.readMessage() ?: break
                when (val message = runCatching { AndroidTvProtocol.parseRemoteMessage(raw) }.getOrNull()) {
                    is Incoming.Configure -> {
                        val supported = message.code1
                        activeFeatures = AndroidTvProtocol.DESIRED_FEATURES and supported
                        if (activeFeatures and (AndroidTvProtocol.FEATURE_KEY or AndroidTvProtocol.FEATURE_POWER) == 0) {
                            activeFeatures = AndroidTvProtocol.DESIRED_FEATURES
                        }
                        sendRemote(AndroidTvProtocol.remoteConfigure(activeFeatures))
                    }
                    is Incoming.SetActive -> sendRemote(AndroidTvProtocol.remoteSetActive(activeFeatures))
                    is Incoming.PingRequest -> sendRemote(AndroidTvProtocol.remotePingResponse(message.val1))
                    is Incoming.Start -> {
                        isConnected = true
                        sessionReady?.complete(Unit)
                    }
                    is Incoming.ImeKeyInject -> {
                        imeCounter = message.imeCounter
                        fieldCounter = message.fieldCounter
                    }
                    else -> {}
                }
            }
            if (remoteRunning) sessionReady?.completeExceptionally(IOException("connessione chiusa dalla TV"))
        } catch (e: Exception) {
            if (remoteRunning) sessionReady?.completeExceptionally(e)
        } finally {
            if (remoteRunning) {
                remoteRunning = false
                val wasConnected = isConnected
                isConnected = false
                if (wasConnected) onConnectionLost?.invoke()
            }
        }
    }

    private fun sendRemote(message: ByteArray) {
        val out = remoteOut ?: throw offline(saved.name)
        synchronized(writeLock) {
            out.write(ProtoStream.frame(message))
            out.flush()
        }
    }

    override suspend fun sendCommand(command: RemoteCommand) = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        val keyCode = AndroidTvProtocol.keyCodeFor(command) ?: throw unsupported(command, "Android TV")
        try {
            sendRemote(AndroidTvProtocol.remoteKeyInject(keyCode))
        } catch (e: IOException) {
            isConnected = false
            throw TvRemoteException("Collegamento con ${saved.name} interrotto: ${e.message ?: "errore di rete"}", ErrorKind.TV_OFFLINE, e)
        }
    }

    override suspend fun sendText(text: String) = withContext(Dispatchers.IO) {
        if (text.isEmpty()) return@withContext
        if (!isConnected) throw offline(saved.name)
        if (activeFeatures and AndroidTvProtocol.FEATURE_IME == 0) {
            throw TvRemoteException("Invio testo non supportato da questa TV (IME non disponibile).", ErrorKind.UNSUPPORTED)
        }
        try {
            sendRemote(AndroidTvProtocol.remoteImeBatchEdit(imeCounter, fieldCounter, text))
        } catch (e: IOException) {
            isConnected = false
            throw TvRemoteException("Collegamento con ${saved.name} interrotto: ${e.message ?: "errore di rete"}", ErrorKind.TV_OFFLINE, e)
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        awaitingPin = false
        closeRemote()
        closePairing()
    }

    override fun exportState(): SavedDevice = saved

    private fun closeRemote() {
        remoteRunning = false
        closeSocketQuietly(remoteSocket)
        remoteSocket = null
        remoteOut = null
        isConnected = false
    }

    private fun closeSocketQuietly(socket: Socket?) {
        if (socket == null) return
        runCatching { socket.close() }
    }

    private fun loadIdentity(): ClientIdentity? {
        val certPem = saved.tlsClientCertPem ?: return null
        val keyPem = saved.tlsClientKeyPem ?: return null
        return runCatching {
            val cert = Tls.parseCertificate(certPem)
            val key = Tls.parsePrivateKey(keyPem)
            ClientIdentity(cert, key, certPem, keyPem)
        }.getOrNull()
    }
}
