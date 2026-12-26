package uniremote.core.adapter

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.model.TvBrand
import uniremote.core.model.TvCapabilities
import uniremote.core.protocol.LgProtocol
import uniremote.core.security.Tls
import uniremote.core.store.SavedDevice
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * LG webOS: WebSocket su 3000 (fallback 3001). Alla prima associazione la TV mostra una richiesta
 * di accettazione e restituisce una `client-key`. I tasti direzionali passano dal socket pointer
 * ottenuto con `getPointerInputSocket`; volume, canali e media usano richieste SSAP.
 */
class LgTvAdapter(initial: SavedDevice) : TvAdapter {
    private var saved = initial
    override val id: String get() = saved.id
    override val brand: TvBrand = TvBrand.LG
    override val name: String get() = saved.name
    override val ip: String get() = saved.ip
    override val capabilities: TvCapabilities = TvCapabilities.forBrand(TvBrand.LG)

    @Volatile
    override var isConnected: Boolean = false
        private set

    @Volatile
    override var onConnectionLost: (() -> Unit)? = null

    private var client: OkHttpClient? = null
    private var mainSocket: WebSocket? = null
    private var pointerSocket: WebSocket? = null
    private var activePort = LgProtocol.PORTS.first()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<LgResponse>>()
    private val requestCounter = AtomicInteger(0)
    private var muted = false
    private var playing = false
    private var lastInputIndex = -1
    private val lock = Any()

    private data class LgResponse(val type: String?, val payload: JsonObject?, val error: String?)

    override suspend fun connect() = withContext(Dispatchers.IO) {
        if (isConnected) return@withContext
        closeAll()
        var retriedWithoutKey = false
        while (true) {
            var lastError: Exception? = null
            var expiredKey = false
            for (port in LgProtocol.PORTS) {
                try {
                    openOnPort(port)
                    activePort = port
                    return@withContext
                } catch (e: CancellationException) {
                    closeAll()
                    throw e
                } catch (e: TvRemoteException) {
                    closeAll()
                    lastError = e
                    if (e.kind == ErrorKind.PAIRING_REJECTED) throw e
                    if (e.kind == ErrorKind.AUTH_FAILED) {
                        expiredKey = true
                        break
                    }
                } catch (e: Exception) {
                    closeAll()
                    lastError = e
                }
            }
            if (expiredKey && !retriedWithoutKey && !saved.clientKey.isNullOrBlank()) {
                // La TV non riconosce più la client-key: si riparte dalla richiesta di accettazione.
                retriedWithoutKey = true
                saved = saved.copy(clientKey = null)
                continue
            }
            throw when (val error = lastError) {
                is TvRemoteException -> error
                null -> TvRemoteException("Nessuna risposta da ${saved.name} (${saved.ip}) sulle porte 3000/3001.", ErrorKind.TV_OFFLINE)
                else -> TvRemoteException(
                    "Impossibile collegarsi a ${saved.name} (${saved.ip}): ${error.message ?: "errore di rete"}",
                    ErrorKind.TV_OFFLINE,
                    error,
                )
            }
        }
    }

    private suspend fun openOnPort(port: Int) {
        val okClient = Tls.okHttpClientBuilderForIp(ip, connectTimeoutMs = 4_000, readTimeoutMs = 0)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        client = okClient
        val hadKey = !saved.clientKey.isNullOrBlank()
        val registration = CompletableDeferred<LgResponse>()
        val ws = okClient.newWebSocket(
            Request.Builder().url("wss://$ip:$port").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(LgProtocol.registerMessage(saved.clientKey))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleMessage(text, registration)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!registration.isCompleted) registration.completeExceptionally(IOException(t.message ?: "connessione non riuscita"))
                    if (webSocket === mainSocket) connectionLost()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!registration.isCompleted) registration.completeExceptionally(IOException("connessione chiusa"))
                    if (webSocket === mainSocket) connectionLost()
                }
            },
        )
        mainSocket = ws
        val timeoutMs = if (hadKey) 8_000L else 35_000L
        val registrationResponse = try {
            withTimeoutOrNull(timeoutMs) { registration.await() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (registrationResponse == null) {
            if (hadKey) {
                throw TvRemoteException("La TV LG non ha accettato la chiave salvata.", ErrorKind.AUTH_FAILED)
            }
            throw TvRemoteException(
                "Associazione non confermata. Premi «Accetta» sulla TV LG entro 35 secondi.",
                ErrorKind.PAIRING_REJECTED,
            )
        }
        if (registrationResponse.type == "error") {
            val detail = registrationResponse.error?.takeIf { it.isNotBlank() && !it.startsWith("{") }
            throw TvRemoteException(
                "La TV LG ha rifiutato l'associazione${detail?.let { ": $it" } ?: ""}.",
                if (hadKey) ErrorKind.AUTH_FAILED else ErrorKind.PAIRING_REJECTED,
            )
        }
        val newKey = (registrationResponse.payload?.get("client-key") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        if (newKey.isNullOrBlank() && !hadKey) {
            throw TvRemoteException("La TV LG non ha restituito la client-key. Riprova l'associazione.", ErrorKind.PAIRING_REJECTED)
        }
        saved = if (!newKey.isNullOrBlank()) saved.copy(clientKey = newKey, paired = true) else saved.copy(paired = true)

        // Socket secondario per i tasti direzionali
        val pointerResponse = runCatching { request(LgProtocol.URI_POINTER_SOCKET, null, 3_500) }.getOrNull()
        val socketPath = pointerResponse?.payload?.get("socketPath")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeIf { p -> p.isNotBlank() } }
        if (socketPath != null) openPointer(socketPath, port)
        isConnected = true
    }

    private fun handleMessage(text: String, registration: CompletableDeferred<LgResponse>) {
        val msg = LgProtocol.parse(text) ?: return
        if (!registration.isCompleted && LgProtocol.isRegistrationMessage(msg)) {
            registration.complete(LgResponse(msg.type, msg.payload, msg.error ?: msg.raw.takeIf { msg.type == "error" }))
            return
        }
        val id = msg.id ?: return
        pending.remove(id)?.complete(LgResponse(msg.type, msg.payload, msg.error))
    }

    private fun connectionLost() {
        val wasConnected = synchronized(lock) {
            val was = isConnected
            isConnected = false
            was
        }
        val error = TvRemoteException("Collegamento con ${saved.name} interrotto.", ErrorKind.TV_OFFLINE)
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
        if (wasConnected) onConnectionLost?.invoke()
    }

    private suspend fun request(uri: String, payload: JsonObject? = null, timeoutMs: Long = 5_000): LgResponse {
        val socket = mainSocket ?: throw offline(saved.name)
        val requestId = "req_${requestCounter.incrementAndGet()}"
        val deferred = CompletableDeferred<LgResponse>()
        pending[requestId] = deferred
        if (!socket.send(LgProtocol.request(requestId, uri, payload))) {
            pending.remove(requestId)
            throw TvRemoteException("Collegamento con ${saved.name} interrotto.", ErrorKind.TV_OFFLINE)
        }
        val response = try {
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } catch (e: TvRemoteException) {
            pending.remove(requestId)
            throw e
        }
        if (response == null) {
            pending.remove(requestId)
            throw TvRemoteException("La TV LG non ha risposto a $uri (timeout).", ErrorKind.TIMEOUT)
        }
        if (response.type == "error") {
            throw TvRemoteException("La TV LG ha rifiutato la richiesta: ${response.error ?: uri}", ErrorKind.PROTOCOL)
        }
        return response
    }

    private suspend fun openPointer(socketPath: String, port: Int) {
        val okClient = client ?: return
        val url = LgProtocol.pointerUrl(socketPath, ip, port, secure = true)
        val opened = CompletableDeferred<Boolean>()
        val ws = okClient.newWebSocket(
            Request.Builder().url(url).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    opened.complete(true)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    opened.complete(false)
                }
            },
        )
        val ok = withTimeoutOrNull(3_000) { opened.await() } == true
        if (ok) pointerSocket = ws else runCatching { ws.cancel() }
    }

    override suspend fun sendCommand(command: RemoteCommand) = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        val pointerName = LgProtocol.pointerButtonFor(command)
        if (pointerName != null) {
            sendPointer(pointerName)
            return@withContext
        }
        when (command) {
            RemoteCommand.PLAY_PAUSE -> {
                request(if (playing) LgProtocol.URI_PAUSE else LgProtocol.URI_PLAY)
                playing = !playing
            }
            RemoteCommand.MUTE -> {
                val next = !muted
                request(LgProtocol.URI_SET_MUTE, LgProtocol.setMutePayload(next))
                muted = next
            }
            RemoteCommand.SOURCE -> switchNextInput()
            RemoteCommand.SETTINGS -> request(LgProtocol.URI_LAUNCH_SETTINGS, LgProtocol.launchSettingsPayload())
            else -> {
                val uri = LgProtocol.ssapUriFor(command) ?: throw unsupported(command, "LG webOS")
                request(uri)
            }
        }
    }

    private fun sendPointer(name: String) {
        val socket = pointerSocket ?: throw TvRemoteException(
            "Tasti direzionali non disponibili: ripeti l'associazione con la TV LG.",
            ErrorKind.PROTOCOL,
        )
        if (!socket.send(LgProtocol.pointerButton(name))) {
            throw TvRemoteException("Collegamento con ${saved.name} interrotto.", ErrorKind.TV_OFFLINE)
        }
    }

    private suspend fun switchNextInput() {
        val response = request(LgProtocol.URI_EXT_INPUT_LIST)
        val ids = LgProtocol.extractInputIds(response.payload)
        if (ids.isEmpty()) throw TvRemoteException("Nessun ingresso esterno disponibile sulla TV LG.", ErrorKind.UNSUPPORTED)
        lastInputIndex = (lastInputIndex + 1) % ids.size
        request(LgProtocol.URI_SWITCH_INPUT, LgProtocol.switchInputPayload(ids[lastInputIndex]))
    }

    override suspend fun sendText(text: String) = withContext(Dispatchers.IO) {
        if (text.isEmpty()) return@withContext
        if (!isConnected) throw offline(saved.name)
        request(LgProtocol.URI_INSERT_TEXT, LgProtocol.insertTextPayload(text))
    }

    override suspend fun launchApp(app: TvApp) {
        withContext(Dispatchers.IO) {
            if (!isConnected) throw offline(saved.name)
            request(LgProtocol.URI_LAUNCH_SETTINGS, LgProtocol.launchAppPayload(app))
        }
    }

    override suspend fun pair(pin: String?) {
        if (pin != null) {
            throw TvRemoteException("LG non usa un PIN: premi «Accetta» sulla TV quando richiesto.", ErrorKind.UNSUPPORTED)
        }
        connect()
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) { closeAll() }

    override fun exportState(): SavedDevice = synchronized(lock) { saved }

    private fun closeAll() {
        val okClient: OkHttpClient?
        val main: WebSocket?
        val pointer: WebSocket?
        synchronized(lock) {
            isConnected = false
            okClient = client
            main = mainSocket
            pointer = pointerSocket
            mainSocket = null
            pointerSocket = null
            client = null
            pending.values.forEach { it.completeExceptionally(TvRemoteException("Disconnesso", ErrorKind.TV_OFFLINE)) }
            pending.clear()
        }
        runCatching { pointer?.close(1000, null) }
        runCatching { main?.close(1000, null) }
        runCatching { okClient?.dispatcher?.cancelAll() }
        runCatching { okClient?.dispatcher?.executorService?.shutdown() }
    }
}
