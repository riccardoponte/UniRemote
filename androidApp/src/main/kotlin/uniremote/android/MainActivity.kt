package uniremote.android

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import uniremote.core.controller.LinkState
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
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = DeviceRepository(File(filesDir, "uniremote"))
        val discovery = MulticastAwareDiscovery(DiscoveryService(), applicationContext)
        controller = RemoteController(repository = repository, discovery = discovery)
        // Wi-Fi tenuto attivo mentre la TV è collegata (o c'è un timer): la connessione MQTT/WebSocket
        // non cade quando si passa a un'altra app. CPU tenuta attiva solo con lo spegnimento programmato.
        uiScope.launch {
            controller.state.collect { state ->
                val keepWifi = state.link != LinkState.DISCONNECTED || state.sleepTimerEndsAt != null
                val keepCpu = state.sleepTimerEndsAt != null
                updateLocks(keepWifi = keepWifi, keepCpu = keepCpu)
            }
        }
        setContent { UniRemoteApp(controller = controller) }
    }

    override fun onStart() {
        super.onStart()
        controller.start()
        // Al ritorno nell'app riapre il collegamento se il socket era caduto in background.
        controller.onForeground()
    }

    override fun onDestroy() {
        controller.shutdown()
        uiScope.cancel()
        releaseMulticastLock()
        releaseLocks()
        super.onDestroy()
    }

    private fun updateLocks(keepWifi: Boolean, keepCpu: Boolean) {
        if (keepWifi) {
            if (wifiLock == null) {
                val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                if (wifi != null) {
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    wifiLock = wifi.createWifiLock(mode, "uniremote-connection").apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                }
            }
        } else {
            releaseWifiLock()
        }
        if (keepCpu) {
            if (wakeLock == null) {
                val power = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (power != null) {
                    wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "uniremote:sleep-timer").apply {
                        setReferenceCounted(false)
                        acquire(12 * 60 * 60 * 1000L)
                    }
                }
            }
        } else {
            releaseWakeLock()
        }
    }

    private fun releaseWifiLock() {
        val lock = wifiLock ?: return
        wifiLock = null
        runCatching { if (lock.isHeld) lock.release() }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        wakeLock = null
        runCatching { if (lock.isHeld) lock.release() }
    }

    private fun releaseLocks() {
        releaseWifiLock()
        releaseWakeLock()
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
