package uniremote.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SsdpParserTest {
    private val response = "HTTP/1.1 200 OK\r\n" +
        "CACHE-CONTROL: max-age=1800\r\n" +
        "EXT:\r\n" +
        "LOCATION: http://192.168.1.40:9197/dmr\r\n" +
        "SERVER: Linux/4.9 UPnP/1.0 SamsungUPnP/1.0\r\n" +
        "ST: urn:dial-multiscreen-org:service:dial:1\r\n" +
        "USN: uuid:c5a4c1b2-1111-4222-8333-444455556666::urn:dial-multiscreen-org:service:dial:1\r\n" +
        "\r\n"

    @Test
    fun parsesMSearchResponse() {
        val message = SsdpParser.parse(response)
        assertTrue(message != null)
        assertTrue(message!!.isResponse)
        assertEquals("http://192.168.1.40:9197/dmr", message.location)
        assertEquals("urn:dial-multiscreen-org:service:dial:1", message.st)
        assertEquals("Linux/4.9 UPnP/1.0 SamsungUPnP/1.0", message.server)
        assertEquals("c5a4c1b2-1111-4222-8333-444455556666", message.uuid)
        assertEquals("urn:dial-multiscreen-org:service:dial:1", message.searchTarget)
    }

    @Test
    fun parsesNotifyWithNtAndLowercaseHeaders() {
        val notify = "NOTIFY * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nNT: upnp:rootdevice\r\nNTS: ssdp:alive\r\nUSN: uuid:roku:ecp:2N005P123456\r\nlocation: http://192.168.1.77:8060/dial/dd.xml\r\n"
        val message = SsdpParser.parse(notify)
        assertTrue(message != null)
        assertFalse(message!!.isResponse)
        assertEquals("upnp:rootdevice", message.searchTarget)
        assertEquals("http://192.168.1.77:8060/dial/dd.xml", message.location)
        assertNull(message.st)
        assertFalse(message.isResponse)
    }

    @Test
    fun rejectsGarbage() {
        assertNull(SsdpParser.parse(""))
        assertNull(SsdpParser.parse("hello world\r\nLOCATION: http://x"))
        assertNull(SsdpParser.parse("<xml/>"))
    }

    @Test
    fun buildsValidMSearch() {
        val raw = SsdpParser.buildMSearch("roku:ecp", mxSeconds = 2)
        assertTrue(raw.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue(raw.contains("HOST: 239.255.255.250:1900\r\n"))
        assertTrue(raw.contains("MAN: \"ssdp:discover\"\r\n"))
        assertTrue(raw.contains("MX: 2\r\n"))
        assertTrue(raw.contains("ST: roku:ecp\r\n"))
        assertTrue(raw.endsWith("\r\n\r\n"))
        val parsed = SsdpParser.parse(raw)!!
        assertTrue(parsed.startLine.startsWith("M-SEARCH"))
        assertEquals("ssdp:discover", parsed.headers["man"]!!.trim('"'))
        assertEquals("roku:ecp", parsed.st)
    }

    @Test
    fun extractsUuidFromUsnAndUdn() {
        assertEquals("abc-123", SsdpParser.uuidFromUsn("uuid:abc-123::urn:schemas-upnp-org:device:MediaRenderer:1"))
        assertEquals("abc-123", SsdpParser.uuidFromUdn("uuid:abc-123"))
        assertNull(SsdpParser.uuidFromUsn("roku:ecp"))
        assertNull(SsdpParser.uuidFromUdn(null))
    }
}
