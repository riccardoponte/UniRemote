package uniremote.core.protocol

/** Messaggio SSDP (risposta M-SEARCH o NOTIFY) con header in minuscolo. */
data class SsdpMessage(val startLine: String, val headers: Map<String, String>) {
    val isResponse: Boolean get() = startLine.startsWith("HTTP/", ignoreCase = true)
    val location: String? get() = headers["location"]
    val st: String? get() = headers["st"]
    val nt: String? get() = headers["nt"]
    val usn: String? get() = headers["usn"]
    val server: String? get() = headers["server"]
    val searchTarget: String? get() = st ?: nt
    val uuid: String? get() = SsdpParser.uuidFromUsn(usn)
}

object SsdpParser {
    const val MULTICAST_ADDRESS = "239.255.255.250"
    const val MULTICAST_PORT = 1900

    fun parse(raw: String): SsdpMessage? {
        val lines = raw.trim().split(Regex("\r?\n"))
        if (lines.isEmpty()) return null
        val start = lines.first().trim()
        if (!start.startsWith("HTTP/", true) && !start.startsWith("NOTIFY", true) && !start.startsWith("M-SEARCH", true)) return null
        val headers = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        return SsdpMessage(start, headers)
    }

    fun buildMSearch(
        searchTarget: String,
        mxSeconds: Int = 3,
        userAgent: String = "UniRemote/1.0 UPnP/1.1",
    ): String = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: $MULTICAST_ADDRESS:$MULTICAST_PORT\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: $mxSeconds\r\n")
        append("ST: $searchTarget\r\n")
        append("USER-AGENT: $userAgent\r\n")
        append("\r\n")
    }

    fun uuidFromUsn(usn: String?): String? =
        usn?.let { Regex("uuid:([0-9a-fA-F\\-]+)").find(it)?.groupValues?.get(1) }

    fun uuidFromUdn(udn: String?): String? =
        udn?.let { Regex("uuid:([0-9a-fA-F\\-]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
}
