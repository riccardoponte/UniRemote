package uniremote.core.protocol

import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.util.MacAddress
import java.net.URLEncoder

/** Roku ECP: HTTP su 8060, `/keypress/<tasto>` e `/query/device-info`. */
object RokuProtocol {
    const val PORT = 8060

    fun deviceInfoUrl(ip: String): String = "http://$ip:$PORT/query/device-info"

    fun keypressUrl(ip: String, key: String): String = "http://$ip:$PORT/keypress/$key"

    fun launchUrl(ip: String, channelId: String): String = "http://$ip:$PORT/launch/$channelId"

    /** Canali Roku noti: Netflix 12, YouTube 837, DAZN 158987. */
    fun channelIdFor(app: TvApp): String = when (app) {
        TvApp.NETFLIX -> "12"
        TvApp.YOUTUBE -> "837"
        TvApp.DAZN -> "158987"
    }

    fun keyFor(command: RemoteCommand): String? = when (command) {
        RemoteCommand.POWER -> "Power"
        RemoteCommand.VOLUME_UP -> "VolumeUp"
        RemoteCommand.VOLUME_DOWN -> "VolumeDown"
        RemoteCommand.MUTE -> "VolumeMute"
        RemoteCommand.CHANNEL_UP -> "ChannelUp"
        RemoteCommand.CHANNEL_DOWN -> "ChannelDown"
        RemoteCommand.UP -> "Up"
        RemoteCommand.DOWN -> "Down"
        RemoteCommand.LEFT -> "Left"
        RemoteCommand.RIGHT -> "Right"
        RemoteCommand.OK -> "Select"
        RemoteCommand.BACK -> "Back"
        RemoteCommand.HOME -> "Home"
        RemoteCommand.PLAY_PAUSE -> "Play"
        RemoteCommand.REWIND -> "Rev"
        RemoteCommand.FAST_FORWARD -> "Fwd"
        else -> null
    }

    /** ECP non ha un tasto di testo: ogni carattere è un keypress `Lit_<carattere URL-encoded>`. */
    fun textKeys(text: String): List<String> = text.map { "Lit_" + URLEncoder.encode(it.toString(), "UTF-8").replace("+", "%20") }

    data class DeviceInfo(
        val name: String?,
        val model: String?,
        val mac: String?,
        val serial: String?,
        val isTv: Boolean,
        val powerMode: String?,
    )

    fun parseDeviceInfo(xml: String): DeviceInfo? {
        val root = SimpleXml.parse(xml) ?: return null
        if (!root.localName.equals("device-info", ignoreCase = true)) return null
        val name = root.childText("user-device-name") ?: root.childText("friendly-device-name") ?: root.childText("model-name")
        val mac = MacAddress.normalize(root.childText("wifi-mac")) ?: MacAddress.normalize(root.childText("ethernet-mac"))
        val isTv = root.childText("is-tv")?.equals("true", ignoreCase = true) == true ||
            root.childText("device-type")?.equals("tv", ignoreCase = true) == true
        return DeviceInfo(
            name = name,
            model = root.childText("model-name") ?: root.childText("model-number"),
            mac = mac,
            serial = root.childText("serial-number"),
            isTv = isTv,
            powerMode = root.childText("power-mode"),
        )
    }
}
