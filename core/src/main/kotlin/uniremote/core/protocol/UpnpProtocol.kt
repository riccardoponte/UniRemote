package uniremote.core.protocol

import uniremote.core.util.MacAddress
import java.net.URI

data class UpnpService(
    val serviceType: String,
    val serviceId: String?,
    val controlUrl: String?,
    val eventSubUrl: String?,
    val scpdUrl: String?,
)

data class UpnpDeviceDescription(
    val friendlyName: String?,
    val manufacturer: String?,
    val modelName: String?,
    val modelNumber: String?,
    val modelDescription: String?,
    val udn: String?,
    val deviceType: String?,
    val macAddress: String?,
    val services: List<UpnpService>,
) {
    /** Blocco `chiave=valore` di `<modelDescription>` (usato dai TV Hisense VIDAA). */
    val modelDescriptionPairs: Map<String, String> get() = UpnpXml.extractModelDescriptionPairs(modelDescription)

    val vidaaMqttPort: Int? get() = modelDescriptionPairs["mqttport"]?.toIntOrNull()
    val vidaaMac: String? get() = MacAddress.normalize(modelDescriptionPairs["macwifi"]) ?: MacAddress.normalize(modelDescriptionPairs["macethernet"])

    fun renderingControl(): UpnpService? =
        services.firstOrNull { it.serviceType.contains(":service:RenderingControl:", ignoreCase = true) && !it.controlUrl.isNullOrBlank() }
}

object UpnpXml {
    fun parseDescription(xml: String): UpnpDeviceDescription? {
        val root = SimpleXml.parse(xml) ?: return null
        if (!root.localName.equals("root", ignoreCase = true)) return null
        val device = root.child("device") ?: return null
        val services = root.findAll("service").mapNotNull { node ->
            val type = node.childText("serviceType") ?: return@mapNotNull null
            UpnpService(
                serviceType = type,
                serviceId = node.childText("serviceId"),
                controlUrl = node.childText("controlURL"),
                eventSubUrl = node.childText("eventSubURL"),
                scpdUrl = node.childText("SCPDURL"),
            )
        }
        val macRaw = device.descendantsText("MACAddress") ?: root.descendantsText("MACAddress")
        return UpnpDeviceDescription(
            friendlyName = device.childText("friendlyName"),
            manufacturer = device.childText("manufacturer"),
            modelName = device.childText("modelName"),
            modelNumber = device.childText("modelNumber"),
            modelDescription = device.childText("modelDescription"),
            udn = device.childText("UDN") ?: root.descendantsText("UDN"),
            deviceType = device.childText("deviceType"),
            macAddress = MacAddress.normalize(macRaw),
            services = services,
        )
    }

    fun extractModelDescriptionPairs(modelDescription: String?): Map<String, String> {
        if (modelDescription.isNullOrBlank()) return emptyMap()
        val pairs = LinkedHashMap<String, String>()
        for (line in modelDescription.lines()) {
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim().lowercase()
            val value = line.substring(eq + 1).trim()
            if (key.isNotEmpty()) pairs[key] = value
        }
        return pairs
    }
}

/** Azioni SOAP di UPnP RenderingControl (volume e mute dei renderer DLNA). */
object UpnpSoap {
    const val DEFAULT_SERVICE_TYPE = "urn:schemas-upnp-org:service:RenderingControl:1"
    const val DEFAULT_CHANNEL = "Master"

    fun soapAction(serviceType: String, action: String): String = "\"$serviceType#$action\""

    fun envelope(serviceType: String, action: String, args: List<Pair<String, String>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
        append("<s:Body><u:").append(action).append(" xmlns:u=\"").append(SimpleXml.escape(serviceType)).append("\">")
        for ((name, value) in args) {
            append('<').append(name).append('>').append(SimpleXml.escape(value)).append("</").append(name).append('>')
        }
        append("</u:").append(action).append("></s:Body></s:Envelope>")
    }

    fun setVolumeEnvelope(serviceType: String, volume: Int, instanceId: Int = 0, channel: String = DEFAULT_CHANNEL): String =
        envelope(serviceType, "SetVolume", listOf("InstanceID" to instanceId.toString(), "Channel" to channel, "DesiredVolume" to volume.coerceIn(0, 100).toString()))

    fun getVolumeEnvelope(serviceType: String, instanceId: Int = 0, channel: String = DEFAULT_CHANNEL): String =
        envelope(serviceType, "GetVolume", listOf("InstanceID" to instanceId.toString(), "Channel" to channel))

    fun setMuteEnvelope(serviceType: String, muted: Boolean, instanceId: Int = 0, channel: String = DEFAULT_CHANNEL): String =
        envelope(serviceType, "SetMute", listOf("InstanceID" to instanceId.toString(), "Channel" to channel, "DesiredMute" to if (muted) "1" else "0"))

    fun getMuteEnvelope(serviceType: String, instanceId: Int = 0, channel: String = DEFAULT_CHANNEL): String =
        envelope(serviceType, "GetMute", listOf("InstanceID" to instanceId.toString(), "Channel" to channel))

    fun parseVolumeResponse(xml: String): Int? = SimpleXml.parse(xml)?.descendantsText("CurrentVolume")?.toIntOrNull()

    fun parseMuteResponse(xml: String): Boolean? = SimpleXml.parse(xml)?.descendantsText("CurrentMute")?.let {
        it == "1" || it.equals("true", ignoreCase = true)
    }

    /** Risolve `controlURL` (assoluto o relativo) rispetto all'URL della descrizione UPnP. */
    fun resolveUrl(descriptionUrl: String, reference: String): String {
        val ref = reference.trim()
        if (ref.startsWith("http://", ignoreCase = true) || ref.startsWith("https://", ignoreCase = true)) return ref
        return runCatching { URI(descriptionUrl).resolve(ref).toString() }.getOrElse {
            val base = descriptionUrl.substringBefore("?").trimEnd('/')
            if (ref.startsWith("/")) {
                val schemeEnd = base.indexOf("://") + 3
                val pathStart = base.indexOf('/', schemeEnd)
                (if (pathStart < 0) base else base.substring(0, pathStart)) + ref
            } else "$base/$ref"
        }
    }
}
