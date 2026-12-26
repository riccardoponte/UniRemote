package uniremote.core.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp

/** Protocollo LG webOS: WebSocket 3000/3001, handshake `register`, comandi SSAP e socket pointer. */
object LgProtocol {
    val PORTS = listOf(3000, 3001)
    const val REGISTER_ID = "register_0"

    const val URI_SET_MUTE = "ssap://audio/setMute"
    const val URI_PLAY = "ssap://media.controls/play"
    const val URI_PAUSE = "ssap://media.controls/pause"
    const val URI_POINTER_SOCKET = "ssap://com.webos.service.networkinput/getPointerInputSocket"
    const val URI_INSERT_TEXT = "ssap://com.webos.service.ime/insertText"
    const val URI_EXT_INPUT_LIST = "ssap://tv/getExternalInputList"
    const val URI_SWITCH_INPUT = "ssap://tv/switchInput"
    const val URI_LAUNCH_SETTINGS = "ssap://system.launcher/launch"

    private val PERMISSIONS = listOf(
        "CONTROL_POWER", "CONTROL_AUDIO", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV",
        "CONTROL_INPUT_JOYSTICK", "CONTROL_MOUSE_AND_KEYBOARD", "READ_INSTALLED_APPS",
        "READ_CURRENT_CHANNEL", "READ_INPUT_DEVICE_LIST", "LAUNCH",
    )

    fun registerMessage(clientKey: String? = null, id: String = REGISTER_ID): String = buildJsonObject {
        put("id", id)
        put("type", "register")
        putJsonObject("payload") {
            put("forcePairing", false)
            put("pairingType", "PROMPT")
            if (!clientKey.isNullOrBlank()) put("client-key", clientKey)
            putJsonObject("manifest") {
                put("manifestVersion", 1)
                put("appVersion", "1.1")
                putJsonObject("signed") {
                    put("appId", "com.uniremote.app")
                    put("vendorId", "com.uniremote")
                    putJsonObject("localizedAppNames") { put("", "UniRemote") }
                    putJsonArray("permissions") { PERMISSIONS.forEach { add(JsonPrimitive(it)) } }
                }
            }
        }
    }.toString()

    fun request(id: String, uri: String, payload: JsonObject? = null): String = buildJsonObject {
        put("id", id)
        put("type", "request")
        put("uri", uri)
        put("payload", payload ?: JsonObject(emptyMap()))
    }.toString()

    fun pointerButton(name: String): String = buildJsonObject {
        put("type", "button")
        put("name", name)
    }.toString()

    data class Message(val id: String?, val type: String?, val payload: JsonObject?, val error: String?, val raw: String)

    fun parse(message: String): Message? = runCatching {
        val obj = Json.parseToJsonElement(message).jsonObject
        Message(
            id = (obj["id"] as? JsonPrimitive)?.contentOrNull,
            type = (obj["type"] as? JsonPrimitive)?.contentOrNull,
            payload = obj["payload"] as? JsonObject,
            error = (obj["error"] as? JsonPrimitive)?.contentOrNull,
            raw = message,
        )
    }.getOrNull()

    fun clientKeyFrom(message: Message): String? =
        (message.payload?.get("client-key") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** Messaggio che conclude (o rifiuta) la registrazione. */
    fun isRegistrationMessage(message: Message): Boolean =
        message.type == "registered" || message.id == REGISTER_ID || (message.type == "error" && message.id == null)

    /** Chiave `client-key` restituita dalla TV dopo l'accettazione (formato `registered` o `response`). */
    fun registeredClientKey(message: String): String? {
        val msg = parse(message) ?: return null
        val key = clientKeyFrom(msg) ?: return null
        return if (msg.type == "registered" || msg.type == "response") key else null
    }

    fun pointerButtonFor(command: RemoteCommand): String? = when (command) {
        RemoteCommand.UP -> "UP"
        RemoteCommand.DOWN -> "DOWN"
        RemoteCommand.LEFT -> "LEFT"
        RemoteCommand.RIGHT -> "RIGHT"
        RemoteCommand.OK -> "ENTER"
        RemoteCommand.BACK -> "BACK"
        RemoteCommand.HOME -> "HOME"
        RemoteCommand.MENU -> "MENU"
        else -> null
    }

    fun ssapUriFor(command: RemoteCommand): String? = when (command) {
        RemoteCommand.VOLUME_UP -> "ssap://audio/volumeUp"
        RemoteCommand.VOLUME_DOWN -> "ssap://audio/volumeDown"
        RemoteCommand.CHANNEL_UP -> "ssap://tv/channelUp"
        RemoteCommand.CHANNEL_DOWN -> "ssap://tv/channelDown"
        RemoteCommand.STOP -> "ssap://media.controls/stop"
        RemoteCommand.REWIND -> "ssap://media.controls/rewind"
        RemoteCommand.FAST_FORWARD -> "ssap://media.controls/fastForward"
        else -> null
    }

    fun pointerSocketPath(message: Message): String? =
        (message.payload?.get("socketPath") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** URL del socket secondario: usa il path restituito dalla TV, completandolo se relativo. */
    fun pointerUrl(socketPath: String, ip: String, port: Int, secure: Boolean): String {
        val path = socketPath.trim()
        return when {
            path.startsWith("ws://") || path.startsWith("wss://") -> path
            path.startsWith("/") -> "${if (secure) "wss" else "ws"}://$ip:$port$path"
            else -> "${if (secure) "wss" else "ws"}://$ip:$port/$path"
        }
    }

    fun insertTextPayload(text: String): JsonObject = buildJsonObject {
        put("text", text)
        put("replace", 0)
    }

    fun setMutePayload(muted: Boolean): JsonObject = buildJsonObject { put("mute", muted) }

    fun launchSettingsPayload(): JsonObject = buildJsonObject { put("id", "com.palm.app.settings") }

    /** App id webOS per Netflix, YouTube e DAZN (ssap://system.launcher/launch). */
    fun launchAppPayload(app: TvApp): JsonObject = buildJsonObject {
        put(
            "id",
            when (app) {
                TvApp.NETFLIX -> "netflix"
                TvApp.YOUTUBE -> "youtube.leanback.v4"
                TvApp.DAZN -> "dazn"
            },
        )
    }

    fun switchInputPayload(inputId: String): JsonObject = buildJsonObject { put("inputId", inputId) }

    fun extractInputIds(payload: JsonObject?): List<String> =
        (payload?.get("devices") as? JsonArray)
            ?.mapNotNull { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull }
            ?: emptyList()
}
