package uniremote.core.util

/** Normalizzazione di indirizzi MAC in forma AA:BB:CC:DD:EE:FF. */
object MacAddress {
    fun normalize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val hex = raw.trim().uppercase().removePrefix("0X").filter { it.isLetterOrDigit() }
        if (hex.length != 12 || !hex.all { it in '0'..'9' || it in 'A'..'F' }) return null
        return hex.chunked(2).joinToString(":")
    }

    fun isValid(raw: String?): Boolean = normalize(raw) != null
}

object IpValidator {
    private val IPV4 = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")
    private val IPV6 = Regex("^[0-9a-fA-F:]{2,39}$")

    fun isValidIPv4(ip: String): Boolean = IPV4.matches(ip.trim())

    fun isValid(ip: String): Boolean = isValidIPv4(ip) || (ip.contains(':') && IPV6.matches(ip.trim()))
}
