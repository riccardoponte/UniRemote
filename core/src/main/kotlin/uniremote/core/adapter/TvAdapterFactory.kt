package uniremote.core.adapter

import uniremote.core.model.TvBrand
import uniremote.core.store.DeviceRepository
import uniremote.core.store.SavedDevice

/** Crea l'adattatore giusto per il tipo di TV e indica se serve ancora il pairing. */
class TvAdapterFactory(private val repository: DeviceRepository) {
    fun create(device: SavedDevice): TvAdapter = when (device.brand) {
        TvBrand.SAMSUNG -> SamsungTvAdapter(device)
        TvBrand.LG -> LgTvAdapter(device)
        TvBrand.ANDROID_TV -> AndroidTvAdapter(device)
        TvBrand.HISENSE_VIDAA -> VidaaTvAdapter(device, repository.vidaaConfig)
        TvBrand.ROKU -> RokuTvAdapter(device)
        TvBrand.DLNA -> UpnpRenderingAdapter(device)
        TvBrand.UNKNOWN -> throw TvRemoteException("Tipo di TV non supportato.", ErrorKind.UNSUPPORTED)
    }

    fun needsPairing(device: SavedDevice): Boolean = when (device.brand) {
        TvBrand.ANDROID_TV -> !device.paired
        TvBrand.HISENSE_VIDAA -> !device.paired
        TvBrand.SAMSUNG -> device.token.isNullOrBlank()
        TvBrand.LG -> device.clientKey.isNullOrBlank()
        else -> false
    }
}
