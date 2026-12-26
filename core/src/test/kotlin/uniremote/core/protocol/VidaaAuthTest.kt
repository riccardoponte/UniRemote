package uniremote.core.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VidaaAuthTest {
    @Test
    fun modernCredentialsMatchCapturedAppVector() {
        // Valori catturati dal log di libmqttcrypt.so dell'app ufficiale (pyvidaa).
        val c = VidaaProtocol.deriveCredentials("88:b8:0a:41:bb:48", 1785895169L, "modern")
        assertEquals("88:b8:0a:41:bb:48\$his\$C23ED5_vidaacommon_001", c.clientId)
        assertEquals("his\$6239759786153422953", c.username)
        assertEquals("7D5A1D30D1EC5944FE46851B2C3C3AB0", c.password)
    }

    @Test
    fun middleAndRemoteNowProfilesUseExpectedUsername() {
        val mac = "88:b8:0a:41:bb:48"
        val ts = 1785895169L
        assertEquals("his\$6239759786153422953", VidaaProtocol.deriveCredentials(mac, ts, "middle").username)
        assertEquals("his\$1785895169", VidaaProtocol.deriveCredentials(mac, ts, "remotenow").username)
        val rem = VidaaProtocol.deriveCredentials(mac, ts, "remotenow")
        assertEquals(VidaaProtocol.deriveCredentials(mac, ts, "middle").password, rem.password)
        val legacy = VidaaProtocol.deriveCredentials(mac, ts, "legacy")
        assertEquals("hisenseservice", legacy.username)
        assertEquals("multimqttservice", legacy.password)
    }

    @Test
    fun stableClientMacIsStableAndMacShaped() {
        val a = VidaaProtocol.stableClientMac("hisense_vidaa:abc")
        val b = VidaaProtocol.stableClientMac("hisense_vidaa:abc")
        assertEquals(a, b)
        assertTrue(a.matches(Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$")))
        assertTrue(a != VidaaProtocol.stableClientMac("hisense_vidaa:def"))
    }

    @Test
    fun parsesHttpDateHeader() {
        assertEquals(1798301717L, VidaaProtocol.parseHttpDateSeconds("Sat, 26 Dec 2026 16:15:17 GMT"))
        assertNull(VidaaProtocol.parseHttpDateSeconds("non una data"))
    }

    @Test
    fun authCodePayloadNumberForModernFirmware() {
        val numeric = Json.parseToJsonElement(VidaaProtocol.authCodePayload("0421", numeric = true)).jsonObject
        assertEquals("421", numeric["authNum"]!!.jsonPrimitive.content)
        val text = Json.parseToJsonElement(VidaaProtocol.authCodePayload("0421")).jsonObject
        assertEquals("\"0421\"", text["authNum"].toString())
        assertNotNull(VidaaProtocol.tokenRequestPayload())
    }

    @Test
    fun tokenIssuanceAndRefreshPayloads() {
        val pair = VidaaProtocol.parseTokenPair("""{"accesstoken":"ACC","refreshtoken":"REF","accesstoken_duration_day":2}""")
        assertEquals("ACC" to "REF", pair)
        assertNull(VidaaProtocol.parseTokenPair("{\"result\":1}"))
        val refresh = Json.parseToJsonElement(VidaaProtocol.refreshTokenPayload("REF")).jsonObject
        assertEquals("REF", refresh["refreshtoken"]!!.jsonPrimitive.content)
    }
}
