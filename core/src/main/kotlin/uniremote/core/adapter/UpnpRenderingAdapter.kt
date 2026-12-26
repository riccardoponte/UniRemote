package uniremote.core.adapter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvBrand
import uniremote.core.model.TvCapabilities
import uniremote.core.protocol.UpnpSoap
import uniremote.core.store.SavedDevice
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Fallback universale DLNA / UPnP RenderingControl: SOAP `SetVolume`, `GetVolume`, `SetMute`
 * sull'endpoint ricavato dalla descrizione UPnP della TV. Gestisce solo volume e mute.
 */
class UpnpRenderingAdapter(initial: SavedDevice) : TvAdapter {
    private var saved = initial
    override val id: String get() = saved.id
    override val brand: TvBrand = TvBrand.DLNA
    override val name: String get() = saved.name
    override val ip: String get() = saved.ip
    override val capabilities: TvCapabilities = TvCapabilities.forBrand(TvBrand.DLNA)

    @Volatile
    override var isConnected: Boolean = false
        private set

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2_500, TimeUnit.MILLISECONDS)
        .readTimeout(3_000, TimeUnit.MILLISECONDS)
        .build()

    private var volume: Int = (initial.lastVolume ?: 0).coerceIn(0, 100)
    private var volumeKnown = initial.lastVolume != null
    private var muted = false

    private val controlUrl: String get() = saved.upnpControlUrl.orEmpty()
    private val serviceType: String get() = saved.upnpServiceType?.takeIf { it.isNotBlank() } ?: UpnpSoap.DEFAULT_SERVICE_TYPE

    override suspend fun connect() = withContext(Dispatchers.IO) {
        if (controlUrl.isBlank()) {
            throw TvRemoteException(
                "Endpoint RenderingControl mancante per ${saved.name}. Esegui una nuova scansione della TV.",
                ErrorKind.PROTOCOL,
            )
        }
        try {
            val current = getVolume()
            if (current != null) {
                volume = current.coerceIn(0, 100)
                volumeKnown = true
            }
            muted = getMute() ?: false
            saved = saved.copy(paired = true, lastVolume = volume.takeIf { volumeKnown })
            isConnected = true
        } catch (e: TvRemoteException) {
            isConnected = false
            throw e
        } catch (e: IOException) {
            isConnected = false
            throw TvRemoteException(
                "Nessuna risposta DLNA da ${saved.name} (${saved.ip}): ${e.message ?: "errore di rete"}",
                ErrorKind.TV_OFFLINE,
                e,
            )
        }
    }

    override suspend fun sendCommand(command: RemoteCommand) = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        when (command) {
            RemoteCommand.VOLUME_UP -> changeVolume(+VOLUME_STEP)
            RemoteCommand.VOLUME_DOWN -> changeVolume(-VOLUME_STEP)
            RemoteCommand.MUTE -> {
                val next = !muted
                soap("SetMute", listOf("InstanceID" to "0", "Channel" to "Master", "DesiredMute" to if (next) "1" else "0"))
                muted = next
            }
            else -> throw unsupported(command, "DLNA RenderingControl (solo volume e mute)")
        }
    }

    private suspend fun changeVolume(delta: Int) {
        if (!volumeKnown) {
            val current = getVolume()
            if (current != null) {
                volume = current.coerceIn(0, 100)
                volumeKnown = true
            }
        }
        val target = (volume + delta).coerceIn(0, 100)
        if (target == volume && volumeKnown) return
        soap("SetVolume", listOf("InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to target.toString()))
        volume = target
        volumeKnown = true
        saved = saved.copy(lastVolume = volume)
    }

    private fun getVolume(): Int? {
        val xml = soap("GetVolume", listOf("InstanceID" to "0", "Channel" to "Master"))
        return UpnpSoap.parseVolumeResponse(xml)
    }

    private fun getMute(): Boolean? {
        val xml = soap("GetMute", listOf("InstanceID" to "0", "Channel" to "Master"))
        return UpnpSoap.parseMuteResponse(xml)
    }

    private fun soap(action: String, args: List<Pair<String, String>>): String {
        val envelope = UpnpSoap.envelope(serviceType, action, args)
        val request = Request.Builder()
            .url(controlUrl)
            .header("SOAPACTION", UpnpSoap.soapAction(serviceType, action))
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .post(envelope.toRequestBody(XML_MEDIA_TYPE))
            .build()
        try {
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errorCode = Regex("<errorCode>(\\d+)</errorCode>").find(text)?.groupValues?.get(1)
                    throw TvRemoteException(
                        "La TV ha rifiutato $action (HTTP ${response.code}${errorCode?.let { ", UPnP error $it" } ?: ""}).",
                        ErrorKind.PROTOCOL,
                    )
                }
                return text
            }
        } catch (e: TvRemoteException) {
            throw e
        } catch (e: IOException) {
            isConnected = false
            throw TvRemoteException("Collegamento DLNA con ${saved.name} interrotto: ${e.message ?: "errore di rete"}", ErrorKind.TV_OFFLINE, e)
        }
    }

    override suspend fun sendText(text: String) {
        throw TvRemoteException("DLNA RenderingControl non supporta l'invio di testo.", ErrorKind.UNSUPPORTED)
    }

    override suspend fun pair(pin: String?) {
        if (pin != null) throw TvRemoteException("DLNA non richiede un PIN.", ErrorKind.UNSUPPORTED)
        connect()
    }

    override suspend fun disconnect() {
        isConnected = false
    }

    override fun exportState(): SavedDevice = saved.copy(lastVolume = volume.takeIf { volumeKnown })

    companion object {
        const val VOLUME_STEP = 5
        private val XML_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()
    }
}
