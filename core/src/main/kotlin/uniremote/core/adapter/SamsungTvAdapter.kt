package uniremote.core.adapter

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.model.TvBrand
import uniremote.core.model.TvCapabilities
import uniremote.core.protocol.SamsungProtocol
import uniremote.core.security.Tls
import uniremote.core.store.SavedDevice
import java.util.concurrent.TimeUnit

/**
 * Samsung Tizen (2016+). Alla prima connessione la TV mostra "Consenti": dopo la conferma
 * restituisce un `token` che viene salvato e riusato nelle connessioni successive.
 */
class SamsungTvAdapter(initial: SavedDevice) : TvAdapter {
    private var saved = initial
    override val id: String get() = saved.id
    override val brand: TvBrand = TvBrand.SAMSUNG
    override val name: String get() = saved.name
    override val ip: String get() = saved.ip
    override val capabilities: TvCapabilities = TvCapabilities.forBrand(TvBrand.SAMSUNG)

    @Volatile
    override var isConnected: Boolean = false
        private set

    @Volatile
    override var onConnectionLost: (() -> Unit)? = null

    private var client: OkHttpClient? = null
    private var webSocket: WebSocket? = null
    private var watchSocket: WebSocket? = null
    private val stateLock = Any()

    override suspend fun connect() = withContext(Dispatchers.IO) {
        if (isConnected) return@withContext
        closeSocket()
        var token = saved.token
        var retriedWithoutToken = false
        while (true) {
            val result = try {
                openAndAwait(token, timeoutMs = if (token.isNullOrBlank()) 30_000 else 8_000)
            } catch (e: CancellationException) {
                closeSocket()
                throw e
            } catch (e: Exception) {
                closeSocket()
                throw TvRemoteException(
                    "Impossibile collegarsi a ${saved.name} (${saved.ip}): ${humanMessage(e)}",
                    ErrorKind.NETWORK,
                    e,
                )
            }
            if (result.connected) {
                synchronized(stateLock) {
                    val newToken = result.token ?: saved.token
                    saved = saved.copy(token = newToken, paired = true)
                    watchSocket = result.webSocket
                    isConnected = true
                }
                return@withContext
            }
            closeSocket()
            if (result.unauthorized && !retriedWithoutToken) {
                // Token non più valido (la TV ha dimenticato il telecomando): si riprova senza token,
                // così la TV mostra di nuovo la richiesta di conferma.
                retriedWithoutToken = true
                token = null
                saved = saved.copy(token = null)
                continue
            }
            if (result.unauthorized) {
                throw TvRemoteException(
                    "La TV ha rifiutato il collegamento. Riprova e premi «Consenti» sul televisore Samsung.",
                    ErrorKind.PAIRING_REJECTED,
                )
            }
            throw TvRemoteException(
                "Nessuna risposta da ${saved.name} (${saved.ip}). Controlla che la TV sia accesa e sulla stessa rete Wi-Fi.",
                ErrorKind.TIMEOUT,
            )
        }
    }

    private data class OpenResult(val connected: Boolean, val token: String?, val unauthorized: Boolean, val webSocket: WebSocket?)

    private suspend fun openAndAwait(token: String?, timeoutMs: Long): OpenResult {
        val okClient = Tls.okHttpClientBuilderForIp(ip, connectTimeoutMs = 5_000, readTimeoutMs = 0)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        client = okClient
        val deferred = CompletableDeferred<OpenResult>()
        val request = Request.Builder().url(SamsungProtocol.connectUrl(ip, token)).build()
        val ws = okClient.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (SamsungProtocol.isConnectedEvent(text)) {
                    deferred.complete(OpenResult(true, SamsungProtocol.tokenFrom(text), false, webSocket))
                } else if (SamsungProtocol.isUnauthorizedEvent(text)) {
                    deferred.complete(OpenResult(false, null, true, null))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                markClosed(webSocket)
                if (!deferred.isCompleted) deferred.complete(OpenResult(false, null, false, null))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                markClosed(webSocket)
                if (!deferred.isCompleted) deferred.complete(OpenResult(false, null, false, null))
            }
        })
        synchronized(stateLock) { webSocket = ws }
        return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: OpenResult(false, null, false, null)
    }

    private fun markClosed(webSocket: WebSocket) {
        val lost = synchronized(stateLock) {
            if (watchSocket === webSocket) {
                val wasConnected = isConnected
                watchSocket = null
                isConnected = false
                wasConnected
            } else false
        }
        if (lost) onConnectionLost?.invoke()
    }

    override suspend fun sendCommand(command: RemoteCommand) = withContext(Dispatchers.IO) {
        val key = SamsungProtocol.commandKey(command) ?: throw unsupported(command, "Samsung Tizen")
        sendRaw(SamsungProtocol.buildCommandMessage(key))
    }

    override suspend fun sendText(text: String) = withContext(Dispatchers.IO) {
        if (text.isEmpty()) return@withContext
        sendRaw(SamsungProtocol.textMessage(text))
    }

    override suspend fun launchApp(app: TvApp) = withContext(Dispatchers.IO) {
        sendRaw(SamsungProtocol.launchAppMessage(app))
    }

    private fun sendRaw(payload: String) {
        val socket = synchronized(stateLock) { if (isConnected) watchSocket else null }
        if (socket == null) throw offline(saved.name)
        if (!socket.send(payload)) throw TvRemoteException("Collegamento con ${saved.name} interrotto. Riconnetti la TV.", ErrorKind.TV_OFFLINE)
    }

    override suspend fun pair(pin: String?) {
        if (pin != null) {
            throw TvRemoteException("Samsung non usa un PIN: premi «Consenti» sulla TV quando richiesto.", ErrorKind.UNSUPPORTED)
        }
        connect()
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) { closeSocket() }

    override fun exportState(): SavedDevice = synchronized(stateLock) { saved }

    private fun closeSocket() {
        val okClient: OkHttpClient?
        val ws: WebSocket?
        val watch: WebSocket?
        synchronized(stateLock) {
            isConnected = false
            ws = webSocket
            watch = watchSocket
            watchSocket = null
            webSocket = null
            client = null
            okClient = client
        }
        runCatching { watch?.close(1000, "disconnect") }
        runCatching { ws?.close(1000, "disconnect") }
        runCatching { okClient?.dispatcher?.cancelAll() }
        runCatching { okClient?.dispatcher?.executorService?.shutdown() }
    }

    private fun humanMessage(e: Exception): String = when (e) {
        is java.net.SocketTimeoutException -> "timeout di connessione"
        is java.net.ConnectException -> "connessione rifiutata (TV spenta o porta 8002 chiusa)"
        is javax.net.ssl.SSLException -> "handshake TLS non riuscito"
        else -> e.message ?: e.javaClass.simpleName
    }
}
