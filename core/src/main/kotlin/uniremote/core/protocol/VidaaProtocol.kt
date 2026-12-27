package uniremote.core.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.model.TvAppInfo

/** Protocollo Hisense VIDAA (RemoteNOW): broker MQTT TLS sulla porta 36669. */
object VidaaProtocol {
    const val PORT = 36669
    const val LEGACY_USERNAME = "hisenseservice"
    const val LEGACY_PASSWORD = "multimqttservice"

    fun topicAction(service: String, clientId: String, action: String): String =
        "/remoteapp/tv/$service/$clientId/actions/$action"

    fun topicSendKey(clientId: String): String = topicAction("remote_service", clientId, "sendkey")

    /** Tastiera a schermo: un token `Lit_<carattere>` per ogni tasto premuto. */
    fun topicInput(clientId: String): String = topicAction("remote_service", clientId, "input")

    /** Avvio app (payload con name/url, oppure l'entry completa dell'applist). */
    fun topicLaunchApp(clientId: String): String = topicAction("ui_service", clientId, "launchapp")

    /** Elenco app installate: la TV risponde su `/remoteapp/mobile/<client>/ui_service/data/applist`. */
    fun topicAppList(clientId: String): String = topicAction("ui_service", clientId, "applist")

    /** Disinstallazione app (azione presente nell'app ufficiale RemoteNOW; il firmware può ignorarla). */
    fun topicUninstallApp(clientId: String): String = topicAction("ui_service", clientId, "uninstallapp")

    /** Eventi interfaccia: aggiunge alla home un tile di app web (`app_install`). */
    fun topicUiEvent(clientId: String): String = topicAction("ui_service", clientId, "uievent")

    /**
     * Token della tastiera a schermo VIDAA: `Lit_<carattere>` per ogni carattere
     * (spazio = `Lit_SPACE`, invio = `Lit_ENTER`, tab = `Lit_TAB`).
     * La TV non ha un comando per inviare un testo intero: un token per battuta.
     */
    fun textTokens(text: String): List<String> = buildList {
        for (ch in text) {
            when (ch) {
                ' ' -> add("Lit_SPACE")
                '\n' -> add("Lit_ENTER")
                '\t' -> add("Lit_TAB")
                '\r' -> Unit
                else -> add("Lit_$ch")
            }
        }
    }

    fun topicGetToken(clientId: String): String = "/remoteapp/tv/platform_service/$clientId/data/gettoken"

    // ------------------------------------------------------------------ Avvio app

    data class AppEntry(
        val appId: String?,
        val name: String?,
        val url: String?,
        val urlType: Int?,
        val storeType: Int?,
        val icon: String? = null,
        val removable: Boolean = false,
    )

    /**
     * Converte la risposta `applist` (array JSON di app, anche dentro un oggetto) in elenco di voci.
     * `isunInstalled = true` indica un'app che la TV permette di rimuovere; le scorciatoie web
     * (`url` che inizia con http) sono sempre rimovibili.
     */
    fun parseAppList(payload: String): List<AppEntry> = runCatching {
        val array = when (val root = Json.parseToJsonElement(payload)) {
            is JsonArray -> root
            is JsonObject -> root.values.firstOrNull { it is JsonArray } as? JsonArray ?: return emptyList()
            else -> return emptyList()
        }
        array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            fun text(key: String): String? = (obj[key] as? JsonPrimitive)?.contentOrNull
            fun number(key: String): Int? = (obj[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
            fun flag(key: String): Boolean? = (obj[key] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.contentOrNull?.toBooleanStrictOrNull() }
            val name = text("name") ?: return@mapNotNull null
            val url = text("url")
            val uninstallable = listOf("isunInstalled", "isUninstalled", "removable")
                .firstNotNullOfOrNull { flag(it) } ?: false
            val webApp = !url.isNullOrBlank() && url.startsWith("http", ignoreCase = true)
            AppEntry(
                appId = text("appId"),
                name = name,
                url = url,
                urlType = number("urlType"),
                storeType = number("storeType"),
                icon = text("httpIcon"),
                removable = uninstallable || webApp,
            )
        }
    }.getOrDefault(emptyList())

    /**
     * Corpo di `launchapp`. Se l'app è nell'elenco della TV usa i suoi campi
     * (appId, url, storeType), altrimenti ripiega sui valori noti dell'app.
     */
    fun launchAppPayload(app: TvApp, entries: List<AppEntry> = emptyList()): String {
        val wanted = app.displayName.lowercase()
        val entry = entries.firstOrNull { it.name?.trim()?.lowercase() == wanted }
            ?: entries.firstOrNull { it.name?.trim()?.lowercase()?.startsWith(wanted) == true }
        val name = entry?.name?.trim()?.takeIf { it.isNotEmpty() } ?: app.displayName
        val url = entry?.url?.takeIf { it.isNotBlank() } ?: when (app) {
            TvApp.NETFLIX -> "netflix"
            TvApp.YOUTUBE -> "youtube"
            TvApp.DAZN -> "dazn"
        }
        val appId = entry?.appId?.takeIf { it.isNotBlank() } ?: when (app) {
            TvApp.NETFLIX -> "1"
            TvApp.YOUTUBE -> "3"
            TvApp.DAZN -> null
        }
        return buildJsonObject {
            if (appId != null) put("appId", appId)
            put("name", name)
            put("url", url)
            put("urlType", entry?.urlType ?: 37)
            put("storeType", entry?.storeType ?: 0)
            put("appName", name)
            put("appUrl", url)
        }.toString()
    }

    /** Corpo di `launchapp` per un'app presa dall'elenco della TV (campi esatti dell'app). */
    fun launchAppPayload(app: TvAppInfo): String = buildJsonObject {
        put("appId", app.appId)
        put("name", app.name)
        put("url", app.url ?: "")
        put("urlType", app.urlType ?: 37)
        put("storeType", app.storeType ?: 0)
        put("appName", app.name)
        put("appUrl", app.url ?: "")
    }.toString()

    /** Corpo di `uninstallapp` con i campi dell'app. */
    fun uninstallPayload(app: TvAppInfo): String = buildJsonObject {
        put("appId", app.appId)
        put("name", app.name)
        app.url?.let { put("url", it) }
        app.urlType?.let { put("urlType", it) }
        app.storeType?.let { put("storeType", it) }
    }.toString()

    /** Corpo di `uninstallapp` ridotto al solo appId (secondo tentativo). */
    fun uninstallIdPayload(appId: String): String = buildJsonObject { put("appId", appId) }.toString()

    /** Id stabile per una scorciatoia web, derivato dall'indirizzo. */
    fun webAppTileId(url: String): String =
        "app.uniremote." + md5Upper(url.trim().lowercase()).take(12).lowercase()

    /** Corpo di `uievent` che aggiunge alla home un tile di app web (StoreType 99). */
    fun webAppInstallPayload(name: String, id: String, url: String): String = buildJsonObject {
        put("type", "app_install")
        put("app_info", buildJsonObject {
            put("Title", name)
            put("Id", id)
            put("URL", url)
            put("StoreType", 99)
        })
    }.toString()

    fun wildcardTopics(clientId: String): List<String> = listOf(
        "/remoteapp/mobile/broadcast/#",
        "/remoteapp/mobile/$clientId/#",
    )

    fun explicitTopics(clientId: String): List<String> = listOf(
        "/remoteapp/mobile/broadcast/ui_service/state",
        "/remoteapp/mobile/broadcast/platform_service/actions/volumechange",
        "/remoteapp/mobile/$clientId/ui_service/data/state",
        "/remoteapp/mobile/$clientId/ui_service/data/gettvstate",
        "/remoteapp/mobile/$clientId/ui_service/data/authentication",
        "/remoteapp/mobile/$clientId/ui_service/data/authenticationcode",
        "/remoteapp/mobile/$clientId/ui_service/data/authenticationcodetoast",
        "/remoteapp/mobile/$clientId/ui_service/data/authenticationcodeclose",
        "/remoteapp/mobile/$clientId/platform_service/data/tokenissuance",
        "/remoteapp/mobile/$clientId/platform_service/data/gettoken",
        "/remoteapp/mobile/$clientId/ui_service/data/applist",
        "/remoteapp/mobile/$clientId/ui_service/data/vidaa_app_connect",
        "/remoteapp/mobile/$clientId/platform_service/data/volume",
        "/remoteapp/mobile/$clientId/platform_service/data/getvolume",
    )

    // ------------------------------------------------------------------ Autenticazione dinamica (firmware 2024+)

    /** Profili di autenticazione, in ordine di tentativo. */
    val AUTH_PROFILES = listOf("modern", "middle", "remotenow", "legacy")

    private const val MODERN_SALT = "h!i@s#\$v%i^d&a*a"
    private const val STANDARD_SALT = "h*i&s%e!r^v0i1c9"
    private const val CLIENT_ID_PATTERN = "38D65DC30F45109A369A86FCE866A85B"
    private const val XOR_TIMESTAMP_MASK = 6239759785777146216L

    data class Credentials(val clientId: String, val username: String, val password: String)

    fun md5Upper(text: String): String = java.security.MessageDigest.getInstance("MD5")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02X".format(it) }

    /**
     * Credenziali MQTT derivate dall'orologio della TV (secondi epoch) per i firmware 2024+.
     * Formato dell'app ufficiale: client id `mac$his$<race>_vidaacommon_001`, username `his$<valore>`
     * (il `$` dopo `his` è obbligatorio, senza la TV risponde codice 5).
     * `modern`: sale MODERN, utente XOR; `middle`: sale STANDARD, utente XOR;
     * `remotenow`: sale STANDARD, utente `his$<ts>`; `legacy`: credenziali statiche.
     */
    fun deriveCredentials(mac: String, timestampSeconds: Long, profile: String): Credentials {
        val digest = md5Upper("$CLIENT_ID_PATTERN\$$mac")
        val clientId = "$mac\$his\$${digest.take(6)}_vidaacommon_001"
        if (profile == "legacy") return Credentials(clientId, LEGACY_USERNAME, LEGACY_PASSWORD)
        val salt: String
        val user: String
        when (profile) {
            "modern" -> {
                salt = MODERN_SALT
                user = "his\$${timestampSeconds xor XOR_TIMESTAMP_MASK}"
            }
            "middle" -> {
                salt = STANDARD_SALT
                user = "his\$${timestampSeconds xor XOR_TIMESTAMP_MASK}"
            }
            else -> {
                salt = STANDARD_SALT
                user = "his\$$timestampSeconds"
            }
        }
        val digitsum = timestampSeconds.toString().sumOf { it - '0' } % 10
        val saltHash = md5Upper("his$digitsum$salt")
        val password = md5Upper("${timestampSeconds}\$${saltHash.take(6)}")
        return Credentials(clientId, user, password)
    }

    /** MAC fittizio stabile (formato aa:bb:cc:dd:ee:ff) ricavato dall'id del dispositivo. */
    fun stableClientMac(seed: String): String {
        val bytes = java.security.MessageDigest.getInstance("MD5").digest(seed.toByteArray(Charsets.UTF_8))
        return bytes.take(6).joinToString(":") { "%02x".format(it) }
    }

    /** URL della descrizione UPnP da cui leggere l'header HTTP `Date` (orologio della TV). */
    fun rendererDescriptionUrl(ip: String, port: Int): String = "http://$ip:$port/MediaServer/rendererdevicedesc.xml"

    fun parseHttpDateSeconds(value: String): Long? = runCatching {
        java.time.ZonedDateTime.parse(value.trim(), java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
    }.getOrNull()

    fun keyFor(command: RemoteCommand, playing: Boolean): String? = when (command) {
        RemoteCommand.POWER -> "KEY_POWER"
        RemoteCommand.VOLUME_UP -> "KEY_VOLUMEUP"
        RemoteCommand.VOLUME_DOWN -> "KEY_VOLUMEDOWN"
        RemoteCommand.MUTE -> "KEY_MUTE"
        RemoteCommand.CHANNEL_UP -> "KEY_CHANNELUP"
        RemoteCommand.CHANNEL_DOWN -> "KEY_CHANNELDOWN"
        RemoteCommand.UP -> "KEY_UP"
        RemoteCommand.DOWN -> "KEY_DOWN"
        RemoteCommand.LEFT -> "KEY_LEFT"
        RemoteCommand.RIGHT -> "KEY_RIGHT"
        RemoteCommand.OK -> "KEY_OK"
        RemoteCommand.BACK -> "KEY_RETURNS"
        RemoteCommand.HOME -> "KEY_HOME"
        RemoteCommand.MENU -> "KEY_MENU"
        RemoteCommand.SOURCE -> "KEY_INPUT"
        RemoteCommand.PLAY_PAUSE -> if (playing) "KEY_PAUSE" else "KEY_PLAY"
        RemoteCommand.STOP -> "KEY_STOP"
        RemoteCommand.REWIND -> "KEY_BACKS"
        RemoteCommand.FAST_FORWARD -> "KEY_FORWARDS"
        RemoteCommand.SETTINGS -> "KEY_MENU"
    }

    fun appConnectPayload(): String = buildJsonObject {
        put("app_version", 2)
        put("connect_result", 0)
        put("device_type", "Mobile App")
    }.toString()

    /**
     * Corpo dell'azione `authenticationcode`: il PIN di 4 cifre mostrato dalla TV.
     * I firmware 2024+ lo vogliono come numero JSON, i firmware precedenti come stringa.
     */
    fun authCodePayload(pin: String, numeric: Boolean = false): String = buildJsonObject {
        val clean = pin.trim()
        val asNumber = if (numeric) clean.toIntOrNull() else null
        if (asNumber != null) put("authNum", asNumber) else put("authNum", clean)
    }.toString()

    /** Corpo della richiesta token (`gettoken`) usato dopo il pairing. */
    fun tokenRequestPayload(): String = """{"refreshtoken":""}"""

    /** Corpo di `gettoken` per rinnovare l'access token con il refresh token. */
    fun refreshTokenPayload(refreshToken: String): String = buildJsonObject {
        put("refreshtoken", refreshToken)
    }.toString()

    /** Coppia di token rilasciata da `tokenissuance` dopo il PIN: (accesstoken, refreshtoken). */
    fun parseTokenPair(payload: String): Pair<String, String?>? = runCatching {
        val obj = Json.parseToJsonElement(payload).jsonObject
        val access = (obj["accesstoken"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: error("nessun accesstoken")
        val refresh = (obj["refreshtoken"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        access to refresh
    }.getOrNull()

    /** Corpo dell'azione `authenticationcodeclose` (vuoto). */
    fun authClosePayload(): String = ""

    fun changeVolumePayload(volume: Int): String = volume.coerceIn(0, 100).toString()

    data class PairingResult(val ok: Boolean, val info: String?)

    fun parseAuthResult(topic: String, payload: String): PairingResult? {
        if (!topic.endsWith("/authenticationcode")) return null
        return runCatching {
            val obj = Json.parseToJsonElement(payload).jsonObject
            val result = (obj["result"] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: 0
            val info = (obj["info"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            PairingResult(result == 1, info)
        }.getOrNull()
    }

    fun parseToken(payload: String): String? = runCatching {
        val obj = Json.parseToJsonElement(payload).jsonObject
        for (key in listOf("accesstoken", "access_token", "token")) {
            val value = (obj[key] as? JsonPrimitive)?.contentOrNull
            if (!value.isNullOrBlank()) return value
        }
        val raw = payload.trim().trim('"')
        if (raw.isNotBlank() && raw.length in 8..512 && !raw.startsWith("{")) raw else null
    }.getOrNull()

    fun parseVolumeLevel(payload: String): Int? = runCatching {
        val obj = Json.parseToJsonElement(payload).jsonObject
        (obj["volume_value"] as? JsonPrimitive)?.intOrNull
    }.getOrNull()

    /** Client id in stile app RemoteNOW: `<mac>$normal`. */
    fun generateClientId(random: java.util.Random = java.util.Random()): String {
        val mac = (0 until 6).joinToString(":") { "%02x".format(random.nextInt(256)) }
        return "$mac\$normal"
    }
}
