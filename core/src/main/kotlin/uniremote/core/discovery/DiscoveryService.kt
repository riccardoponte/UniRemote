package uniremote.core.discovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import uniremote.core.model.TvBrand
import uniremote.core.protocol.RokuProtocol
import uniremote.core.protocol.SsdpMessage
import uniremote.core.protocol.SsdpParser
import uniremote.core.protocol.UpnpDeviceDescription
import uniremote.core.protocol.UpnpSoap
import uniremote.core.protocol.UpnpXml
import uniremote.core.protocol.VidaaProtocol
import uniremote.core.store.SavedDevice
import uniremote.core.util.IpValidator
import uniremote.core.util.MacAddress
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener

/** Scoperta delle TV: SSDP, mDNS e probe delle porte note. */
interface TvDiscovery {
    suspend fun discover(): List<SavedDevice>

    /** Probe rapido di un singolo IP; [forcedBrand] salta il rilevamento automatico. */
    suspend fun probeManual(ip: String, mac: String? = null, forcedBrand: TvBrand? = null): List<SavedDevice>
}

data class MdnsRecord(
    val serviceType: String,
    val name: String,
    val host: String?,
    val addresses: List<String>,
    val txt: Map<String, String>,
)

class DiscoveryService(
    private val ssdpTimeoutMs: Long = 3_000,
    private val mdnsTimeoutMs: Long = 3_500,
    private val httpTimeoutMs: Long = 1_800,
    private val portTimeoutMs: Int = 350,
) : TvDiscovery {

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(httpTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(httpTimeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(httpTimeoutMs + 600, TimeUnit.MILLISECONDS)
        .build()

    private class DiscoveryHints(val ip: String) {
        var friendlyName: String? = null
        var manufacturer: String? = null
        var model: String? = null
        var udn: String? = null
        var mac: String? = null
        var description: UpnpDeviceDescription? = null
        var upnpDescriptionUrl: String? = null
        var samsungHint = false
        var androidTvHint = false
        var vidaaHint = false
        var rokuHint = false
        val searchTargets = mutableSetOf<String>()
        val mdnsTypes = mutableSetOf<String>()
    }

    override suspend fun discover(): List<SavedDevice> = coroutineScope {
        val ssdpDeferred = async(Dispatchers.IO) { runCatching { ssdpDiscover(ssdpTimeoutMs) }.getOrDefault(emptyList()) }
        val mdnsDeferred = async(Dispatchers.IO) { runCatching { mdnsDiscover(mdnsTimeoutMs) }.getOrDefault(emptyList()) }
        val ssdp = ssdpDeferred.await()
        val mdns = mdnsDeferred.await()
        val hints = buildHints(ssdp, mdns)
        classifyAll(hints.values.toList(), forcedBrand = null)
    }

    override suspend fun probeManual(ip: String, mac: String?, forcedBrand: TvBrand?): List<SavedDevice> {
        val cleanIp = ip.trim()
        val seed = DiscoveryHints(cleanIp)
        seed.mac = MacAddress.normalize(mac)
        val responses = withContext(Dispatchers.IO) { runCatching { ssdpProbeUnicast(cleanIp) }.getOrDefault(emptyList()) }
        val hints = buildHints(responses, emptyList(), seed)
        val found = classifyAll(hints.values.toList(), forcedBrand)
        if (found.isNotEmpty()) return found
        return listOfNotNull(classify(seed, forcedBrand))
    }

    // ------------------------------------------------------------------ ipotesi e classificazione

    private suspend fun buildHints(
        ssdp: List<Pair<String, SsdpMessage>>,
        mdns: List<MdnsRecord>,
        seed: DiscoveryHints? = null,
    ): Map<String, DiscoveryHints> {
        val byIp = LinkedHashMap<String, DiscoveryHints>()
        if (seed != null) byIp[seed.ip] = seed
        fun hints(ip: String) = byIp.getOrPut(ip) { DiscoveryHints(ip) }

        for (record in mdns) {
            for (ip in record.addresses) {
                if (!IpValidator.isValidIPv4(ip)) continue
                val h = hints(ip)
                h.mdnsTypes += record.serviceType
                h.friendlyName = h.friendlyName ?: record.name
                when (record.serviceType) {
                    MDNS_ANDROID_TV -> {
                        h.androidTvHint = true
                        h.udn = h.udn ?: record.txt["id"]
                        h.friendlyName = record.txt["fn"] ?: h.friendlyName
                        MacAddress.normalize(record.txt["bt"])?.let { h.mac = h.mac ?: it }
                    }
                    MDNS_GOOGLECAST -> {
                        h.friendlyName = record.txt["fn"] ?: h.friendlyName
                        h.model = h.model ?: record.txt["md"]
                        h.udn = h.udn ?: record.txt["id"]
                    }
                    MDNS_AIRPLAY -> h.model = h.model ?: record.txt["model"]
                    MDNS_AMZN -> h.friendlyName = record.txt["fn"] ?: h.friendlyName
                }
            }
        }

        val locations = ssdp.mapNotNull { it.second.location?.takeIf { loc -> loc.startsWith("http", ignoreCase = true) } }.distinct()
        val descriptions: Map<String, UpnpDeviceDescription?> = coroutineScope {
            locations.map { location -> async(Dispatchers.IO) { location to fetchDescription(location) } }.awaitAll().toMap()
        }

        for ((ip, message) in ssdp) {
            val h = hints(ip)
            message.st?.let { h.searchTargets += it }
            message.nt?.let { h.searchTargets += it }
            h.udn = h.udn ?: SsdpParser.uuidFromUsn(message.usn)
            val location = message.location
            val description = location?.let { descriptions[it] }
            if (description != null) applyDescription(h, description, location)
            applyTextHints(h, listOfNotNull(message.st, message.nt, message.server, message.usn))
        }
        return byIp
    }

    private fun applyDescription(h: DiscoveryHints, description: UpnpDeviceDescription, location: String?) {
        if (h.description == null) {
            h.description = description
            h.upnpDescriptionUrl = h.upnpDescriptionUrl ?: location
        }
        h.friendlyName = h.friendlyName ?: description.friendlyName
        h.manufacturer = h.manufacturer ?: description.manufacturer
        h.model = h.model ?: description.modelName
        h.udn = h.udn ?: SsdpParser.uuidFromUdn(description.udn)
        h.mac = h.mac ?: description.macAddress ?: description.vidaaMac
        if (description.vidaaMqttPort != null || description.modelDescriptionPairs.containsKey("transport_protocol")) {
            h.vidaaHint = true
        }
        applyTextHints(h, listOfNotNull(description.manufacturer, description.modelName, description.modelDescription, description.deviceType, description.udn))
    }

    private fun applyTextHints(h: DiscoveryHints, parts: List<String>) {
        val text = parts.joinToString(" ").lowercase()
        if (text.contains("samsung")) h.samsungHint = true
        if (text.contains("roku")) h.rokuHint = true
        if (text.contains("androidtvremote") || text.contains("androidtv") || text.contains("googlecast")) h.androidTvHint = true
        if (text.contains("hisense") || text.contains("vidaa")) h.vidaaHint = true
    }

    private suspend fun classifyAll(hints: List<DiscoveryHints>, forcedBrand: TvBrand?): List<SavedDevice> = coroutineScope {
        hints.map { h ->
            async(Dispatchers.IO) { runCatching { classify(h, forcedBrand) }.getOrNull() }
        }.awaitAll().filterNotNull()
    }

    private suspend fun classify(h: DiscoveryHints, forcedBrand: TvBrand?): SavedDevice? {
        val ports = probePorts(h.ip)
        val description = h.description
        val renderingControl = description?.renderingControl()
        val rokuInfo = if (RokuProtocol.PORT in ports) fetchRokuInfo(h.ip) else null

        val brand: TvBrand = forcedBrand ?: when {
            8002 in ports -> TvBrand.SAMSUNG
            3000 in ports || 3001 in ports -> TvBrand.LG
            6466 in ports || 6467 in ports -> TvBrand.ANDROID_TV
            VidaaProtocol.PORT in ports || h.vidaaHint -> TvBrand.HISENSE_VIDAA
            rokuInfo != null -> TvBrand.ROKU
            renderingControl != null && description != null -> TvBrand.DLNA
            else -> return null
        }

        val mac = h.mac ?: rokuInfo?.mac
        val model = rokuInfo?.model ?: h.model ?: description?.modelName
        val name = when (brand) {
            TvBrand.ROKU -> rokuInfo?.name ?: h.friendlyName ?: "Roku ${h.ip}"
            TvBrand.DLNA -> h.friendlyName ?: model ?: "Renderer DLNA ${h.ip}"
            else -> h.friendlyName ?: model ?: "${brand.displayName} ${h.ip}"
        }.trim().take(64)
        val key = when (brand) {
            TvBrand.ROKU -> rokuInfo?.serial ?: h.udn ?: h.ip
            TvBrand.HISENSE_VIDAA -> mac ?: h.udn ?: h.ip
            else -> h.udn ?: h.ip
        }
        val descriptionUrl = h.upnpDescriptionUrl
        val controlUrl = if (renderingControl?.controlUrl != null && descriptionUrl != null) {
            UpnpSoap.resolveUrl(descriptionUrl, renderingControl.controlUrl)
        } else {
            null
        }
        return SavedDevice(
            id = "${brand.name.lowercase()}:$key",
            brand = brand,
            name = name,
            ip = h.ip,
            model = model,
            mac = mac,
            upnpDescriptionUrl = descriptionUrl,
            upnpControlUrl = controlUrl,
            upnpServiceType = renderingControl?.serviceType,
            paired = false,
        )
    }

    // ------------------------------------------------------------------ probe di rete

    private suspend fun probePorts(ip: String, ports: List<Int> = PROBE_PORTS): Set<Int> = coroutineScope {
        ports.map { port ->
            async(Dispatchers.IO) { if (isPortOpen(ip, port, portTimeoutMs)) port else null }
        }.awaitAll().filterNotNull().toSet()
    }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), timeoutMs)
            true
        }
    } catch (e: Exception) {
        false
    }

    private fun fetchDescription(location: String): UpnpDeviceDescription? = try {
        val request = Request.Builder().url(location).get().build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty()
            if (body.length > MAX_XML_CHARS) null else UpnpXml.parseDescription(body)
        }
    } catch (e: Exception) {
        null
    }

    private fun fetchRokuInfo(ip: String): RokuProtocol.DeviceInfo? = try {
        val request = Request.Builder().url(RokuProtocol.deviceInfoUrl(ip)).get().build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else RokuProtocol.parseDeviceInfo(response.body?.string().orEmpty())
        }
    } catch (e: Exception) {
        null
    }

    // ------------------------------------------------------------------ SSDP

    private fun ssdpDiscover(timeoutMs: Long): List<Pair<String, SsdpMessage>> {
        val results = LinkedHashMap<String, Pair<String, SsdpMessage>>()
        DatagramSocket().use { socket ->
            socket.soTimeout = 350
            socket.broadcast = true
            val target = InetSocketAddress(InetAddress.getByName(SsdpParser.MULTICAST_ADDRESS), SsdpParser.MULTICAST_PORT)
            val start = System.currentTimeMillis()
            var lastSend = Long.MIN_VALUE
            while (System.currentTimeMillis() - start < timeoutMs) {
                val elapsed = System.currentTimeMillis() - start
                if (lastSend == Long.MIN_VALUE || elapsed - lastSend >= 900) {
                    lastSend = elapsed
                    for (searchTarget in SEARCH_TARGETS) {
                        val data = SsdpParser.buildMSearch(searchTarget, mxSeconds = 2).toByteArray(Charsets.UTF_8)
                        runCatching { socket.send(DatagramPacket(data, data.size, target)) }
                    }
                }
                val buffer = ByteArray(8192)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                    val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val message = SsdpParser.parse(raw) ?: continue
                    if (!message.isResponse) continue
                    val ip = packet.address?.hostAddress ?: continue
                    val key = "${message.usn}|${message.st}|$ip"
                    results.putIfAbsent(key, ip to message)
                } catch (e: SocketTimeoutException) {
                    // continua fino alla scadenza
                }
            }
        }
        return results.values.toList()
    }

    private fun ssdpProbeUnicast(ip: String, timeoutMs: Long = 1_300): List<Pair<String, SsdpMessage>> {
        val results = LinkedHashMap<String, Pair<String, SsdpMessage>>()
        DatagramSocket().use { socket ->
            socket.soTimeout = 250
            val target = InetSocketAddress(InetAddress.getByName(ip), SsdpParser.MULTICAST_PORT)
            val start = System.currentTimeMillis()
            var lastSend = Long.MIN_VALUE
            while (System.currentTimeMillis() - start < timeoutMs) {
                val elapsed = System.currentTimeMillis() - start
                if (lastSend == Long.MIN_VALUE || elapsed - lastSend >= 500) {
                    lastSend = elapsed
                    for (searchTarget in SEARCH_TARGETS) {
                        val data = SsdpParser.buildMSearch(searchTarget, mxSeconds = 1).toByteArray(Charsets.UTF_8)
                        runCatching { socket.send(DatagramPacket(data, data.size, target)) }
                    }
                }
                val buffer = ByteArray(8192)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                    val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val message = SsdpParser.parse(raw) ?: continue
                    if (!message.isResponse) continue
                    results.putIfAbsent("${message.usn}|${message.st}|$ip", ip to message)
                } catch (e: SocketTimeoutException) {
                    // continua fino alla scadenza
                }
            }
        }
        return results.values.toList()
    }

    // ------------------------------------------------------------------ mDNS (JmDNS)

    private fun mdnsDiscover(timeoutMs: Long): List<MdnsRecord> {
        val found = ConcurrentHashMap<String, MdnsRecord>()
        var jmdns: JmDNS? = null
        try {
            jmdns = createJmDns()
            val listener = object : ServiceListener {
                override fun serviceAdded(event: ServiceEvent) {
                    runCatching { jmdns.requestServiceInfo(event.type, event.name, true) }
                }

                override fun serviceRemoved(event: ServiceEvent) {}

                override fun serviceResolved(event: ServiceEvent) {
                    val info: ServiceInfo = event.info ?: return
                    val addresses = info.inet4Addresses.mapNotNull { it.hostAddress }.ifEmpty { info.inetAddresses.mapNotNull { it.hostAddress } }
                    if (addresses.isEmpty()) return
                    val txt = LinkedHashMap<String, String>()
                    val names = info.propertyNames
                    while (names != null && names.hasMoreElements()) {
                        val key = names.nextElement()
                        runCatching { info.getPropertyString(key) }.getOrNull()?.let { txt[key] = it }
                    }
                    val record = MdnsRecord(event.type, info.name ?: event.name, info.server, addresses, txt)
                    found["${event.type}|${event.name}|${addresses.joinToString(",")}"] = record
                }
            }
            for (type in MDNS_TYPES) jmdns.addServiceListener(type, listener)
            Thread.sleep(timeoutMs)
        } finally {
            runCatching { jmdns?.close() }
        }
        return found.values.toList()
    }

    private fun createJmDns(): JmDNS {
        val address = localIpv4Addresses().firstOrNull()
        return if (address != null) {
            runCatching { JmDNS.create(address, "uniremote") }.getOrElse { JmDNS.create() }
        } else {
            JmDNS.create()
        }
    }

    private fun localIpv4Addresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<java.net.Inet4Address>()
            .filter { it.isSiteLocalAddress }
    }.getOrDefault(emptyList())

    companion object {
        const val MDNS_ANDROID_TV = "_androidtvremote2._tcp.local."
        const val MDNS_GOOGLECAST = "_googlecast._tcp.local."
        const val MDNS_AIRPLAY = "_airplay._tcp.local."
        const val MDNS_AMZN = "_amzn-wplay._tcp.local."
        val MDNS_TYPES = listOf(MDNS_ANDROID_TV, MDNS_GOOGLECAST, MDNS_AIRPLAY, MDNS_AMZN)
        val SEARCH_TARGETS = listOf("ssdp:all", "roku:ecp", "urn:schemas-upnp-org:device:MediaRenderer:1")
        val PROBE_PORTS = listOf(8002, 8060, 3000, 3001, 6466, 6467, VidaaProtocol.PORT)
        private const val MAX_XML_CHARS = 512 * 1024
    }
}
