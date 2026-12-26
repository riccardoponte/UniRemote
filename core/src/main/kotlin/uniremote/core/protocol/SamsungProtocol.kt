package uniremote.core.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/** Protocollo Samsung Tizen (2016+): WebSocket sicuro su 8002, canale `ms.remote.control`. */
object SamsungProtocol {
    const val PORT = 8002
    const val DEFAULT_APP_NAME = "UniRemote"
    const val PATH = "/api/v2/channels/samsung.remote.control"

    /** Nome app in Base64 (standard, senza a-capo) codificato per l'URL. */
    fun encodeName(appName: String = DEFAULT_APP_NAME): String {
        val base64 = Base64.getEncoder().withoutPadding().encodeToString(appName.toByteArray(Charsets.UTF_8))
        return URLEncoder.encode(base64, "UTF-8").replace("+", "%20")
    }

    fun decodeName(encoded: String): String =
        String(Base64.getDecoder().decode(URLDecoder.decode(encoded, "UTF-8")), Charsets.UTF_8)

    fun connectUrl(ip: String, token: String? = null, appName: String = DEFAULT_APP_NAME): String {
        val base = "wss://$ip:$PORT$PATH?name=${encodeName(appName)}"
        return if (token.isNullOrBlank()) base else "$base&token=${URLEncoder.encode(token, "UTF-8")}"
    }

    fun commandKey(command: RemoteCommand): String? = when (command) {
        RemoteCommand.POWER -> "KEY_POWER"
        RemoteCommand.VOLUME_UP -> "KEY_VOLUP"
        RemoteCommand.VOLUME_DOWN -> "KEY_VOLDOWN"
        RemoteCommand.MUTE -> "KEY_MUTE"
        RemoteCommand.CHANNEL_UP -> "KEY_CHUP"
        RemoteCommand.CHANNEL_DOWN -> "KEY_CHDOWN"
        RemoteCommand.UP -> "KEY_UP"
        RemoteCommand.DOWN -> "KEY_DOWN"
        RemoteCommand.LEFT -> "KEY_LEFT"
        RemoteCommand.RIGHT -> "KEY_RIGHT"
        RemoteCommand.OK -> "KEY_ENTER"
        RemoteCommand.BACK -> "KEY_RETURN"
        RemoteCommand.HOME -> "KEY_HOME"
        RemoteCommand.MENU -> "KEY_MENU"
        RemoteCommand.SOURCE -> "KEY_SOURCE"
        RemoteCommand.PLAY_PAUSE -> "KEY_PLAY_BACK"
        RemoteCommand.STOP -> "KEY_STOP"
        RemoteCommand.REWIND -> "KEY_REWIND"
        RemoteCommand.FAST_FORWARD -> "KEY_FF"
        RemoteCommand.SETTINGS -> "KEY_MENU"
    }

    fun buildCommandMessage(key: String): String = buildJsonObject {
        put("method", "ms.remote.control")
        putJsonObject("params") {
            put("Cmd", "Click")
            put("DataOfCmd", key)
            put("Option", "false")
            put("TypeOfRemote", "SendRemoteKey")
        }
    }.toString()

    /** Invio testo: `SendInputString` con testo Base64 in `Cmd`. */
    fun textMessage(text: String): String {
        val encoded = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
        return buildJsonObject {
            put("method", "ms.remote.control")
            putJsonObject("params") {
                put("Cmd", encoded)
                put("DataOfCmd", "base64")
                put("Option", "false")
                put("TypeOfRemote", "SendInputString")
            }
        }.toString()
    }

    /** Messaggio per aprire un'app installata (`ed.apps.launch`). */
    fun launchAppMessage(app: TvApp): String {
        val appId = when (app) {
            TvApp.NETFLIX -> "3201907018807"
            TvApp.YOUTUBE -> "111299001912"
            TvApp.DAZN -> "3201806016390"
        }
        return buildJsonObject {
            put("method", "ms.channel.emit")
            putJsonObject("params") {
                put("event", "ed.apps.launch")
                put("to", "host")
                putJsonObject("data") {
                    put("appId", appId)
                    put("action_type", "DEEP_LINK")
                    put("metaTag", "")
                }
            }
        }.toString()
    }

    data class Event(val event: String?, val token: String?)

    fun parseEvent(message: String): Event? = runCatching {
        val obj = Json.parseToJsonElement(message).jsonObject
        val event = (obj["event"] as? JsonPrimitive)?.contentOrNull
        val token = ((obj["data"] as? JsonObject)?.get("token") as? JsonPrimitive)?.contentOrNull
        Event(event, token)
    }.getOrNull()

    fun isConnectedEvent(message: String): Boolean = parseEvent(message)?.event == "ms.channel.connect"

    fun isUnauthorizedEvent(message: String): Boolean = parseEvent(message)?.event == "ms.channel.unauthorized"

    /** Token restituito dalla TV dopo la conferma sullo schermo (evento `ms.channel.connect`). */
    fun tokenFrom(message: String): String? {
        val event = parseEvent(message) ?: return null
        return if (event.event == "ms.channel.connect") event.token?.takeIf { it.isNotBlank() } else null
    }
}
