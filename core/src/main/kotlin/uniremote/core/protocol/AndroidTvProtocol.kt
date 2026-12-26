package uniremote.core.protocol

import uniremote.core.model.RemoteCommand
import java.math.BigInteger
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey

/**
 * Android TV / Google TV Remote v2 (protocolli "polo" e "remotemessage", descriptori in
 * `polo.proto` e `remotemessage.proto` del progetto androidtvremote2).
 * Pairing: TLS su 6467. Comandi: TLS su 6466. Messaggi protobuf con prefisso di lunghezza varint.
 */
object AndroidTvProtocol {
    const val REMOTE_PORT = 6466
    const val PAIRING_PORT = 6467
    const val SERVICE_NAME = "atvremote"
    const val PROTOCOL_OK = 200
    const val PROTOCOL_VERSION = 2

    // Bitmask delle funzionalità in RemoteConfigure.code1
    const val FEATURE_PING = 1
    const val FEATURE_KEY = 2
    const val FEATURE_IME = 4
    const val FEATURE_POWER = 32
    const val FEATURE_VOLUME = 64
    const val FEATURE_APP_LINK = 512
    const val DESIRED_FEATURES = FEATURE_PING or FEATURE_KEY or FEATURE_IME or FEATURE_POWER or FEATURE_VOLUME or FEATURE_APP_LINK

    const val DIRECTION_SHORT = 3

    // ---------------------------------------------------------------- pairing (polo.proto)

    enum class PairingKind { REQUEST_ACK, OPTIONS, CONFIGURATION_ACK, SECRET_ACK, UNKNOWN }

    data class PairingMessage(val status: Int, val kind: PairingKind)

    private fun outer(field: Int, payload: ByteArray): ByteArray = ProtoWriter()
        .varint(1, PROTOCOL_VERSION)
        .varint(2, PROTOCOL_OK)
        .message(field, payload)
        .toByteArray()

    fun pairingRequest(clientName: String, serviceName: String = SERVICE_NAME): ByteArray =
        outer(10, ProtoWriter().string(1, serviceName).string(2, clientName).toByteArray())

    /** Options: input_encodings = [HEXADECIMAL, 6 simboli], preferred_role = INPUT. */
    fun pairingOptions(): ByteArray {
        val encoding = ProtoWriter().varint(1, 3).varint(2, 6).toByteArray()
        val options = ProtoWriter().message(1, encoding).varint(3, 1).toByteArray()
        return outer(20, options)
    }

    /** Configuration: encoding HEXADECIMAL a 6 simboli, client_role = INPUT. */
    fun pairingConfiguration(): ByteArray {
        val encoding = ProtoWriter().varint(1, 3).varint(2, 6).toByteArray()
        val configuration = ProtoWriter().message(1, encoding).varint(2, 1).toByteArray()
        return outer(30, configuration)
    }

    fun pairingSecret(secret: ByteArray): ByteArray = outer(40, ProtoWriter().bytes(1, secret).toByteArray())

    fun parsePairingMessage(data: ByteArray): PairingMessage {
        var status = 0
        var kind = PairingKind.UNKNOWN
        for (field in ProtoReader.parse(data)) {
            when (field.number) {
                2 -> status = field.asInt()
                11 -> kind = PairingKind.REQUEST_ACK
                20 -> kind = PairingKind.OPTIONS
                31 -> kind = PairingKind.CONFIGURATION_ACK
                41 -> kind = PairingKind.SECRET_ACK
            }
        }
        return PairingMessage(status, kind)
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** Interi positivi in big-endian minimale (senza byte di segno). */
    fun unsignedBytes(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
    }

    /**
     * Secret di pairing: SHA-256(modulus+esponente client ‖ modulus+esponente server ‖ PIN[2..5]).
     * Il primo byte del digest deve coincidere con i primi due caratteri esadecimali del PIN.
     */
    fun computePairingSecret(clientCert: X509Certificate, serverCert: X509Certificate, pin: String): ByteArray {
        val code = pin.trim().uppercase()
        require(code.length == 6 && code.all { it in "0123456789ABCDEF" }) { "il codice deve avere 6 caratteri esadecimali" }
        val clientKey = clientCert.publicKey as? RSAPublicKey ?: throw IllegalArgumentException("certificato client non RSA")
        val serverKey = serverCert.publicKey as? RSAPublicKey ?: throw IllegalArgumentException("certificato TV non RSA")
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(unsignedBytes(clientKey.modulus))
        digest.update(unsignedBytes(clientKey.publicExponent))
        digest.update(unsignedBytes(serverKey.modulus))
        digest.update(unsignedBytes(serverKey.publicExponent))
        digest.update(hexToBytes(code.substring(2)))
        return digest.digest()
    }

    fun pairingCodeMatches(secret: ByteArray, pin: String): Boolean {
        val code = pin.trim().uppercase()
        if (code.length != 6) return false
        val expected = code.substring(0, 2).toIntOrNull(16) ?: return false
        return secret.isNotEmpty() && (secret[0].toInt() and 0xFF) == expected
    }

    // ---------------------------------------------------------------- remote (remotemessage.proto)

    sealed interface Incoming {
        data class Configure(val code1: Int, val model: String?, val vendor: String?) : Incoming
        data object SetActive : Incoming
        data class Start(val started: Boolean) : Incoming
        data class PingRequest(val val1: Int) : Incoming
        data class ImeKeyInject(val imeCounter: Int, val fieldCounter: Int) : Incoming
        data class SetVolume(val level: Int, val max: Int, val muted: Boolean) : Incoming
        data object Error : Incoming
        data object Other : Incoming
    }

    fun remoteConfigure(code1: Int, model: String = "UniRemote", vendor: String = "UniRemote"): ByteArray {
        val deviceInfo = ProtoWriter()
            .string(1, model)
            .string(2, vendor)
            .varint(3, 1)
            .string(4, "1")
            .string(5, "atvremote")
            .string(6, "1.0.0")
            .toByteArray()
        val configure = ProtoWriter().varint(1, code1).message(2, deviceInfo).toByteArray()
        return ProtoWriter().message(1, configure).toByteArray()
    }

    fun remoteSetActive(active: Int): ByteArray =
        ProtoWriter().message(2, ProtoWriter().varint(1, active).toByteArray()).toByteArray()

    fun remoteKeyInject(keyCode: Int, direction: Int = DIRECTION_SHORT): ByteArray =
        ProtoWriter().message(10, ProtoWriter().varint(1, keyCode).varint(2, direction).toByteArray()).toByteArray()

    fun remotePingResponse(val1: Int): ByteArray =
        ProtoWriter().message(9, ProtoWriter().varint(1, val1).toByteArray()).toByteArray()

    fun remoteImeBatchEdit(imeCounter: Int, fieldCounter: Int, text: String): ByteArray {
        val imeObject = ProtoWriter().varint(1, text.length).varint(2, text.length).string(3, text).toByteArray()
        val editInfo = ProtoWriter().varint(1, 1).message(2, imeObject).toByteArray()
        val batch = ProtoWriter().varint(1, imeCounter).varint(2, fieldCounter).message(3, editInfo).toByteArray()
        return ProtoWriter().message(21, batch).toByteArray()
    }

    fun parseRemoteMessage(data: ByteArray): Incoming {
        for (field in ProtoReader.parse(data)) {
            when (field.number) {
                1 -> {
                    val inner = ProtoReader.parse(field.bytes ?: ByteArray(0))
                    val code1 = inner.firstOrNull { it.number == 1 }?.asInt() ?: 0
                    val info = inner.firstOrNull { it.number == 2 }?.bytes?.let { ProtoReader.parse(it) }
                    return Incoming.Configure(
                        code1 = code1,
                        model = info?.firstOrNull { it.number == 1 }?.asString(),
                        vendor = info?.firstOrNull { it.number == 2 }?.asString(),
                    )
                }
                2 -> return Incoming.SetActive
                3 -> return Incoming.Error
                8 -> {
                    val value = ProtoReader.parse(field.bytes ?: ByteArray(0)).firstOrNull { it.number == 1 }?.asInt() ?: 0
                    return Incoming.PingRequest(value)
                }
                20 -> {
                    val inner = ProtoReader.parse(field.bytes ?: ByteArray(0))
                    val appInfo = inner.firstOrNull { it.number == 1 }?.bytes?.let { ProtoReader.parse(it) }
                    val textField = inner.firstOrNull { it.number == 2 }?.bytes?.let { ProtoReader.parse(it) }
                    return Incoming.ImeKeyInject(
                        imeCounter = appInfo?.firstOrNull { it.number == 1 }?.asInt() ?: 0,
                        fieldCounter = textField?.firstOrNull { it.number == 1 }?.asInt() ?: 0,
                    )
                }
                40 -> {
                    val started = ProtoReader.parse(field.bytes ?: ByteArray(0)).firstOrNull { it.number == 1 }?.varint ?: 0L
                    return Incoming.Start(started != 0L)
                }
                50 -> {
                    val inner = ProtoReader.parse(field.bytes ?: ByteArray(0))
                    fun value(number: Int) = inner.firstOrNull { it.number == number }?.asInt() ?: 0
                    return Incoming.SetVolume(level = value(7), max = value(6), muted = value(8) != 0)
                }
            }
        }
        return Incoming.Other
    }

    fun keyCodeFor(command: RemoteCommand): Int? = when (command) {
        RemoteCommand.POWER -> 26
        RemoteCommand.VOLUME_UP -> 24
        RemoteCommand.VOLUME_DOWN -> 25
        RemoteCommand.MUTE -> 91
        RemoteCommand.CHANNEL_UP -> 166
        RemoteCommand.CHANNEL_DOWN -> 167
        RemoteCommand.UP -> 19
        RemoteCommand.DOWN -> 20
        RemoteCommand.LEFT -> 21
        RemoteCommand.RIGHT -> 22
        RemoteCommand.OK -> 23
        RemoteCommand.BACK -> 4
        RemoteCommand.HOME -> 3
        RemoteCommand.MENU -> 82
        RemoteCommand.SOURCE -> 178
        RemoteCommand.PLAY_PAUSE -> 85
        RemoteCommand.STOP -> 86
        RemoteCommand.REWIND -> 89
        RemoteCommand.FAST_FORWARD -> 90
        RemoteCommand.SETTINGS -> 176
    }

    /**
     * Nome e MAC della TV dal subject del certificato server:
     * `CN=atvremote/darcy/darcy/SHIELD Android TV/AA:BB:CC:DD:EE:FF` oppure `dnQualifier=fugu/fugu/Nexus Player`.
     */
    fun parseTvNameAndMac(subjectDn: String): Pair<String?, String?> {
        val cn = Regex("(?:^|,)\\s*CN=([^,]+)").find(subjectDn)?.groupValues?.get(1)?.trim()
        val dnQualifier = Regex("(?:^|,)\\s*dnQualifier=([^,]+)").find(subjectDn)?.groupValues?.get(1)?.trim()
        val mac = Regex("([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})").find(subjectDn)?.groupValues?.get(1)?.uppercase()
        val name = when {
            !dnQualifier.isNullOrBlank() && dnQualifier.contains('/') -> dnQualifier.split('/').lastOrNull { it.isNotBlank() }
            !cn.isNullOrBlank() && cn.contains('/') -> cn.split('/').let { parts -> if (parts.size >= 2) parts[parts.size - 2] else parts.last() }
            else -> cn
        }?.trim()?.takeIf { it.isNotBlank() && it != SERVICE_NAME }
        return name to mac
    }
}
