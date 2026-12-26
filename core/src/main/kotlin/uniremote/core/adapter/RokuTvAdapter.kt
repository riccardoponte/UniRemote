package uniremote.core.adapter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.model.TvBrand
import uniremote.core.model.TvCapabilities
import uniremote.core.protocol.RokuProtocol
import uniremote.core.store.SavedDevice
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Roku ECP: HTTP in chiaro sulla porta 8060 (richiede "Control by mobile apps" attivo). */
class RokuTvAdapter(initial: SavedDevice) : TvAdapter {
    private var saved = initial
    override val id: String get() = saved.id
    override val brand: TvBrand = TvBrand.ROKU
    override val name: String get() = saved.name
    override val ip: String get() = saved.ip
    override val capabilities: TvCapabilities = TvCapabilities.forBrand(TvBrand.ROKU)

    @Volatile
    override var isConnected: Boolean = false
        private set

    @Volatile
    override var onConnectionLost: (() -> Unit)? = null

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2_500, TimeUnit.MILLISECONDS)
        .readTimeout(3_500, TimeUnit.MILLISECONDS)
        .build()

    override suspend fun connect() = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(RokuProtocol.deviceInfoUrl(ip)).get().build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw TvRemoteException("La TV Roku ha risposto HTTP ${response.code} su /query/device-info.", ErrorKind.PROTOCOL)
                }
                val xml = response.body?.string().orEmpty()
                val info = RokuProtocol.parseDeviceInfo(xml)
                    ?: throw TvRemoteException("Risposta ECP non valida da ${saved.name} (${saved.ip}).", ErrorKind.PROTOCOL)
                saved = saved.copy(
                    paired = true,
                    mac = info.mac ?: saved.mac,
                    model = info.model ?: saved.model,
                    name = info.name ?: saved.name,
                )
            }
            isConnected = true
        } catch (e: TvRemoteException) {
            isConnected = false
            throw e
        } catch (e: IOException) {
            isConnected = false
            throw TvRemoteException(
                "Nessuna risposta da ${saved.name} (${saved.ip}:8060). Attiva «Control by mobile apps» nelle impostazioni Roku.",
                if (e is java.net.SocketTimeoutException) ErrorKind.TIMEOUT else ErrorKind.TV_OFFLINE,
                e,
            )
        }
    }

    override suspend fun sendCommand(command: RemoteCommand) = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        val key = RokuProtocol.keyFor(command) ?: throw unsupported(command, "Roku ECP")
        post(RokuProtocol.keypressUrl(ip, key))
    }

    override suspend fun sendText(text: String) = withContext(Dispatchers.IO) {
        if (text.isEmpty()) return@withContext
        if (!isConnected) throw offline(saved.name)
        for (key in RokuProtocol.textKeys(text)) {
            post(RokuProtocol.keypressUrl(ip, key))
        }
    }

    override suspend fun launchApp(app: TvApp) = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        post(RokuProtocol.launchUrl(ip, RokuProtocol.channelIdFor(app)))
    }

    private fun post(url: String) {
        try {
            val request = Request.Builder().url(url).post(ByteArray(0).toRequestBody(null)).build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw TvRemoteException("La TV Roku ha rifiutato il comando (HTTP ${response.code}).", ErrorKind.PROTOCOL)
                }
            }
        } catch (e: TvRemoteException) {
            throw e
        } catch (e: IOException) {
            val wasConnected = isConnected
            isConnected = false
            if (wasConnected) onConnectionLost?.invoke()
            throw TvRemoteException("Collegamento con ${saved.name} interrotto: ${e.message ?: "errore di rete"}", ErrorKind.TV_OFFLINE, e)
        }
    }

    override suspend fun pair(pin: String?) {
        if (pin != null) throw TvRemoteException("Roku non richiede un PIN.", ErrorKind.UNSUPPORTED)
        connect()
    }

    override suspend fun disconnect() {
        isConnected = false
    }

    override fun exportState(): SavedDevice = saved
}
