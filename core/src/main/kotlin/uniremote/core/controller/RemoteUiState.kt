package uniremote.core.controller

import uniremote.core.model.TvAppInfo
import uniremote.core.model.TvDevice

enum class LinkState { DISCONNECTED, CONNECTING, PAIRING, CONNECTED }

data class PinRequest(
    val deviceId: String,
    val deviceName: String,
    val title: String,
    val message: String,
    val length: Int,
    val hexOnly: Boolean,
    val error: String? = null,
)

/** Stato reattivo osservato dall'interfaccia (StateFlow). */
data class RemoteUiState(
    val devices: List<TvDevice> = emptyList(),
    val selectedDeviceId: String? = null,
    val link: LinkState = LinkState.DISCONNECTED,
    val linkDetail: String = "Nessuna TV selezionata",
    val error: String? = null,
    val notice: String? = null,
    val pinRequest: PinRequest? = null,
    val isScanning: Boolean = false,
    val isBusy: Boolean = false,
    /** Spegnimento programmato: istante di scadenza (epoch ms) e minuti mancanti per l'interfaccia. */
    val sleepTimerEndsAt: Long? = null,
    val sleepTimerMinutesLeft: Int? = null,
    /** App installate sulla TV (pannello «App sul TV»). */
    val tvApps: List<TvAppInfo> = emptyList(),
    val tvAppsLoading: Boolean = false,
    val tvAppsBusy: Boolean = false,
    val tvAppsError: String? = null,
) {
    val selectedDevice: TvDevice? get() = devices.firstOrNull { it.id == selectedDeviceId }
    val isConnected: Boolean get() = link == LinkState.CONNECTED
}
