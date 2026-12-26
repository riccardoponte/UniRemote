package uniremote.core.protocol

import uniremote.core.util.MacAddress
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/** Wake-on-LAN: magic packet (6 × 0xFF + 16 × MAC) via UDP. */
object WakeOnLan {
    const val DEFAULT_PORT = 9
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

    fun send(
        mac: String,
        broadcastAddress: String = DEFAULT_BROADCAST,
        port: Int = DEFAULT_PORT,
        repeats: Int = 3,
        intervalMs: Long = 100,
    ) {
        val packet = buildMagicPacket(mac)
        DatagramSocket().use { socket ->
            socket.broadcast = true
            val target = InetSocketAddress(InetAddress.getByName(broadcastAddress), port)
            val count = repeats.coerceAtLeast(1)
            repeat(count) { index ->
                socket.send(DatagramPacket(packet, packet.size, target))
                if (index < count - 1) Thread.sleep(intervalMs)
            }
        }
    }
}
