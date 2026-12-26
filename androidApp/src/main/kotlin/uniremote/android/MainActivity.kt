package uniremote.android

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import uniremote.core.controller.RemoteController
import uniremote.core.discovery.DiscoveryService
import uniremote.core.discovery.TvDiscovery
import uniremote.core.model.TvBrand
import uniremote.core.store.DeviceRepository
import uniremote.core.store.SavedDevice
import uniremote.ui.UniRemoteApp
import java.io.File

/**
 * Entry point Android. Gestisce il MulticastLock solo durante la discovery:
 * il lock viene acquisito prima della scansione e rilasciato sempre nel `finally`.
 */
class MainActivity : ComponentActivity() {
    private lateinit var controller: RemoteController
    private var multicastLock: WifiManager.MulticastLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = DeviceRepository(File(filesDir, "uniremote"))
        val discovery = MulticastAwareDiscovery(DiscoveryService(), applicationContext)
        controller = RemoteController(repository = repository, discovery = discovery)
        setContent { UniRemoteApp(controller = controller) }
    }

    override fun onStart() {
        super.onStart()
        controller.start()
    }

    override fun onDestroy() {
        controller.shutdown()
        releaseMulticastLock()
        super.onDestroy()
    }

    private fun acquireMulticastLock() {
        releaseMulticastLock()
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        multicastLock = wifi.createMulticastLock("uniremote-discovery").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseMulticastLock() {
        val lock = multicastLock ?: return
        multicastLock = null
        runCatching { if (lock.isHeld) lock.release() }
    }

    /** Wrappa la discovery SSDP/mDNS con il MulticastLock (solo per la durata della scansione). */
    private inner class MulticastAwareDiscovery(
        private val delegate: TvDiscovery,
        context: Context,
    ) : TvDiscovery {
        private val appContext = context.applicationContext

        override suspend fun discover(): List<SavedDevice> {
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("uniremote-discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            return try {
                delegate.discover()
            } finally {
                if (lock != null) runCatching { if (lock.isHeld) lock.release() }
            }
        }

        override suspend fun probeManual(ip: String, mac: String?, forcedBrand: TvBrand?): List<SavedDevice> =
            delegate.probeManual(ip, mac, forcedBrand)
    }
}
