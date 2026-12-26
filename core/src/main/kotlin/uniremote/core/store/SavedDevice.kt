package uniremote.core.store

import kotlinx.serialization.Serializable
import uniremote.core.model.TvBrand

/** Dispositivo persistito su file JSON: dati di rete, token e chiavi di pairing. */
@Serializable
data class SavedDevice(
    val id: String,
    val brand: TvBrand,
    val name: String,
    val ip: String,
    val model: String? = null,
    val mac: String? = null,
    // Samsung: token; VIDAA: token opzionale del firmware
    val token: String? = null,
    // LG webOS: client-key
    val clientKey: String? = null,
    // Android TV: certificato e chiave privata client (PEM)
    val tlsClientCertPem: String? = null,
    val tlsClientKeyPem: String? = null,
    // DLNA / UPnP RenderingControl
    val upnpDescriptionUrl: String? = null,
    val upnpControlUrl: String? = null,
    val upnpServiceType: String? = null,
    // VIDAA: client id usato nel topic MQTT, profilo di autenticazione che ha funzionato e MAC fittizio del client
    val vidaaClientId: String? = null,
    val vidaaAuthProfile: String? = null,
    val vidaaClientMac: String? = null,
    // VIDAA firmware 2024+: token rilasciati dopo il PIN (accesstoken = password MQTT, refreshtoken per rinnovarlo)
    val vidaaAccessToken: String? = null,
    val vidaaRefreshToken: String? = null,
    val paired: Boolean = false,
    val lastUsedAt: Long = 0L,
    val lastVolume: Int? = null,
)

@Serializable
data class DeviceStoreFile(
    val version: Int = 1,
    val lastDeviceId: String? = null,
    val devices: List<SavedDevice> = emptyList(),
)

/**
 * Configurazione TLS/MQTT per Hisense VIDAA (file `vidaa.json` nella cartella dati).
 * I valori predefiniti sono le credenziali "legacy" usate dai firmware che le accettano.
 */
@Serializable
data class VidaaClientConfig(
    val useTls: Boolean = true,
    val username: String = "hisenseservice",
    val password: String = "multimqttservice",
    val clientId: String? = null,
    /** Certificato client PEM (es. catena del RemoteNOW) per i firmware con mutual TLS. */
    val clientCertPemPath: String? = null,
    /** Chiave privata client PEM (PKCS#8 o PKCS#1). */
    val clientKeyPemPath: String? = null,
    /** 3 = MQTT 3.1 (MQIsdp, quello atteso dalla maggior parte dei TV VIDAA), 4 = MQTT 3.1.1. */
    val mqttProtocolVersion: Int = 3,
    val keepAliveSeconds: Int = 30,
)
