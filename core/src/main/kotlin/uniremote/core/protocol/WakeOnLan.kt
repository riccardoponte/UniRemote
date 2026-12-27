package uniremote.core.protocol

import uniremote.core.util.MacAddress
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/** Wake-on-LAN: magic packet (6 × 0xFF + 16 × MAC) via UDP. */
object WakeOnLan {
    const val DEFAULT_PORT = 9
    const val ALT_PORT = 7
    const val DEFAULT_BROADCAST = "255.255.255.255"
    const val PACKET_SIZE = 102

    fun buildMagicPacket(mac: String): ByteArray {
        val normalized = MacAddress.normalize(mac) ?: throw IllegalArgumentException("MAC address non valido: $mac")
        val macBytes = normalized.split(":").map { it.toInt(16).toByte() }
        val packet = ByteArray(PACKET_SIZE)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (rep in 0 until 16) {
            for (j in 0 until 6) packet[6 + rep * 6 + j] = macBytes[j]
        }
        return packet
    }

    /** Indirizzi broadcast a cui inviare il pacchetto: broadcast generale e, se noto l'IP della TV, quello della sua rete /24. */
    fun broadcastTargets(ip: String? = null): List<String> {
        val targets = mutableListOf(DEFAULT_BROADCAST)
        val parts = ip?.trim()?.split(".")?.takeIf { it.size == 4 && it.all { p -> p.toIntOrNull() in 0..255 } }
        if (parts != null) {
            val directed = "${parts[0]}.${parts[1]}.${parts[2]}.255"
            if (directed !in targets) targets.add(0, directed)
        }
        return targets
    }

    fun send(
        mac: String,
        ip: String? = null,
        broadcastAddress: String? = null,
        port: Int? = null,
        repeats: Int = 3,
        intervalMs: Long = 100,
    ) {
        val packet = buildMagicPacket(mac)
        val targets = if (broadcastAddress != null) listOf(broadcastAddress) else broadcastTargets(ip)
        val ports = if (port != null) listOf(port) else listOf(DEFAULT_PORT, ALT_PORT)
        var lastError: Exception? = null
        var sent = 0
        DatagramSocket().use { socket ->
            socket.broadcast = true
            for (target in targets) {
                for (targetPort in ports) {
                    try {
                        val address = InetSocketAddress(InetAddress.getByName(target), targetPort)
                        repeat(repeats.coerceAtLeast(1)) { index ->
                            socket.send(DatagramPacket(packet, packet.size, address))
                            if (index < repeats - 1) Thread.sleep(intervalMs)
                        }
                        sent++
                    } catch (e: Exception) {
                        lastError = e
                    }
                }
            }
        }
        if (sent == 0) throw lastError ?: IllegalStateException("Invio Wake-on-LAN non riuscito")
    }
}
