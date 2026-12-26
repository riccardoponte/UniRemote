package uniremote.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class TvBrand(val displayName: String, val protocolName: String) {
    SAMSUNG("Samsung", "Tizen · WebSocket 8002"),
    LG("LG", "webOS · WebSocket 3000"),
    ANDROID_TV("Android TV / Google TV", "Remote v2 · TLS 6466"),
    HISENSE_VIDAA("Hisense", "VIDAA · MQTT 36669"),
    ROKU("Roku", "ECP · HTTP 8060"),
    DLNA("DLNA / UPnP", "RenderingControl · SOAP"),
    UNKNOWN("TV", "Protocollo sconosciuto"),
}
