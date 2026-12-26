package uniremote.core.model

import uniremote.core.store.SavedDevice

/** Modello leggero usato dall'interfaccia: unisce dispositivi salvati e TV appena scoperte. */
data class TvDevice(
    val id: String,
    val brand: TvBrand,
    val name: String,
    val ip: String,
    val model: String? = null,
    val mac: String? = null,
    val paired: Boolean = false,
    val saved: Boolean = false,
    val foundInLastScan: Boolean = false,
    val capabilities: TvCapabilities = TvCapabilities.forBrand(brand),
) {
    val wakeOnLanAvailable: Boolean get() = !mac.isNullOrBlank()

    companion object {
        fun from(saved: SavedDevice, foundInLastScan: Boolean, savedInStore: Boolean): TvDevice = TvDevice(
            id = saved.id,
            brand = saved.brand,
            name = saved.name,
            ip = saved.ip,
            model = saved.model,
            mac = saved.mac,
            paired = saved.paired,
            saved = savedInStore,
            foundInLastScan = foundInLastScan,
            capabilities = TvCapabilities.forBrand(saved.brand),
        )
    }
}
