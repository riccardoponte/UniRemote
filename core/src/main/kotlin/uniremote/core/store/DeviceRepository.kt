package uniremote.core.store

import kotlinx.serialization.json.Json
import java.io.File

/** Persistenza JSON su file: dispositivi, token/chiavi di pairing, ultimo dispositivo usato. */
class DeviceRepository(private val directory: File) {
    private val devicesFile = File(directory, "devices.json")
    private val vidaaFile = File(directory, "vidaa.json")
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var store = DeviceStoreFile()
    private var vidaa = VidaaClientConfig()

    init {
        directory.mkdirs()
        load()
    }

    val devices: List<SavedDevice> get() = store.devices
    val lastDeviceId: String? get() = store.lastDeviceId
    val vidaaConfig: VidaaClientConfig get() = vidaa

    @Synchronized
    fun find(id: String): SavedDevice? = store.devices.firstOrNull { it.id == id }

    @Synchronized
    fun upsert(device: SavedDevice) {
        val list = store.devices.toMutableList()
        val index = list.indexOfFirst { it.id == device.id }
        if (index >= 0) list[index] = device else list.add(device)
        store = store.copy(devices = list)
        persistDevices()
    }

    @Synchronized
    fun replaceAll(devices: List<SavedDevice>) {
        store = store.copy(devices = devices)
        persistDevices()
    }

    @Synchronized
    fun setLastDeviceId(id: String?) {
        store = store.copy(lastDeviceId = id)
        persistDevices()
    }

    @Synchronized
    fun remove(id: String) {
        store = store.copy(
            devices = store.devices.filterNot { it.id == id },
            lastDeviceId = store.lastDeviceId?.takeIf { it != id },
        )
        persistDevices()
    }

    @Synchronized
    fun updateVidaaConfig(config: VidaaClientConfig) {
        vidaa = config
        runCatching { writeAtomically(vidaaFile, json.encodeToString(VidaaClientConfig.serializer(), config)) }
    }

    private fun persistDevices() {
        runCatching { writeAtomically(devicesFile, json.encodeToString(DeviceStoreFile.serializer(), store)) }
    }

    private fun load() {
        store = runCatching {
            if (devicesFile.isFile) json.decodeFromString(DeviceStoreFile.serializer(), devicesFile.readText()) else DeviceStoreFile()
        }.getOrElse { DeviceStoreFile() }
        vidaa = runCatching {
            if (vidaaFile.isFile) json.decodeFromString(VidaaClientConfig.serializer(), vidaaFile.readText()) else VidaaClientConfig()
        }.getOrElse { VidaaClientConfig() }
    }

    private fun writeAtomically(target: File, text: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (target.exists() && !target.delete()) {
            target.writeText(text)
            tmp.delete()
            return
        }
        if (!tmp.renameTo(target)) {
            target.writeText(text)
            tmp.delete()
        }
    }
}

/** Unisce le TV scoperte sulla rete con i dispositivi salvati, senza perdere i token. */
object DeviceMerger {
    data class MergeResult(val stored: List<SavedDevice>, val fresh: List<SavedDevice>)

    fun matches(saved: SavedDevice, discovered: SavedDevice): Boolean =
        saved.id == discovered.id || (saved.ip == discovered.ip && saved.brand == discovered.brand)

    fun merge(stored: List<SavedDevice>, discovered: List<SavedDevice>): MergeResult {
        val updated = stored.toMutableList()
        val fresh = mutableListOf<SavedDevice>()
        for (d in discovered) {
            val index = updated.indexOfFirst { matches(it, d) }
            if (index >= 0) {
                val s = updated[index]
                updated[index] = s.copy(
                    ip = d.ip,
                    name = d.name.ifBlank { s.name },
                    model = d.model ?: s.model,
                    mac = d.mac ?: s.mac,
                    upnpDescriptionUrl = d.upnpDescriptionUrl ?: s.upnpDescriptionUrl,
                    upnpControlUrl = d.upnpControlUrl ?: s.upnpControlUrl,
                    upnpServiceType = d.upnpServiceType ?: s.upnpServiceType,
                )
            } else if (fresh.none { matches(it, d) }) {
                fresh.add(d)
            }
        }
        return MergeResult(updated, fresh)
    }
}
