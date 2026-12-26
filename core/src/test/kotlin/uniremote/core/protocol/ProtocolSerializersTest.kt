package uniremote.core.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.model.TvBrand
import uniremote.core.model.TvCapabilities
import uniremote.core.security.TvCertificate
import java.util.Base64

class ProtocolSerializersTest {

    // ------------------------------------------------------------------ Samsung

    @Test
    fun samsungNameIsBase64AndUrlDecodable() {
        val encoded = SamsungProtocol.encodeName("UniRemote")
        assertFalse(encoded.contains("="))
        assertEquals("UniRemote", SamsungProtocol.decodeName(encoded))
    }

    @Test
    fun samsungConnectUrlContainsNameAndOptionalToken() {
        val withoutToken = SamsungProtocol.connectUrl("192.168.1.30")
        assertTrue(withoutToken.startsWith("wss://192.168.1.30:8002/api/v2/channels/samsung.remote.control?name="))
        assertFalse(withoutToken.contains("token="))
        val withToken = SamsungProtocol.connectUrl("192.168.1.30", "12345678")
        assertTrue(withToken.endsWith("&token=12345678"))
    }

    @Test
    fun samsungKeyMappingAndCommandMessage() {
        assertEquals("KEY_VOLUP", SamsungProtocol.commandKey(RemoteCommand.VOLUME_UP))
        assertEquals("KEY_VOLDOWN", SamsungProtocol.commandKey(RemoteCommand.VOLUME_DOWN))
        assertEquals("KEY_MUTE", SamsungProtocol.commandKey(RemoteCommand.MUTE))
        assertEquals("KEY_ENTER", SamsungProtocol.commandKey(RemoteCommand.OK))
        assertEquals("KEY_RETURN", SamsungProtocol.commandKey(RemoteCommand.BACK))
        assertEquals("KEY_CHUP", SamsungProtocol.commandKey(RemoteCommand.CHANNEL_UP))
        assertEquals("KEY_CHDOWN", SamsungProtocol.commandKey(RemoteCommand.CHANNEL_DOWN))
        assertEquals("KEY_POWER", SamsungProtocol.commandKey(RemoteCommand.POWER))
        for (command in RemoteCommand.entries) {
            assertNotNull(command.name, SamsungProtocol.commandKey(command))
        }

        val json = Json.parseToJsonElement(SamsungProtocol.buildCommandMessage("KEY_VOLUP")).jsonObject
        assertEquals("ms.remote.control", json["method"]!!.jsonPrimitive.content)
        val params = json["params"]!!.jsonObject
        assertEquals("Click", params["Cmd"]!!.jsonPrimitive.content)
        assertEquals("KEY_VOLUP", params["DataOfCmd"]!!.jsonPrimitive.content)
        assertEquals("false", params["Option"]!!.jsonPrimitive.content)
        assertEquals("SendRemoteKey", params["TypeOfRemote"]!!.jsonPrimitive.content)
    }

    @Test
    fun samsungTextMessageUsesBase64() {
        val json = Json.parseToJsonElement(SamsungProtocol.textMessage("Ciao TV")).jsonObject
        val params = json["params"]!!.jsonObject
        assertEquals("SendInputString", params["TypeOfRemote"]!!.jsonPrimitive.content)
        assertEquals("base64", params["DataOfCmd"]!!.jsonPrimitive.content)
        assertEquals("Ciao TV", String(Base64.getDecoder().decode(params["Cmd"]!!.jsonPrimitive.content), Charsets.UTF_8))
    }

    @Test
    fun samsungTokenAndUnauthorizedEvents() {
        val connect = """{"event":"ms.channel.connect","data":{"clients":[],"id":"abc","token":"98765432"}}"""
        assertTrue(SamsungProtocol.isConnectedEvent(connect))
        assertEquals("98765432", SamsungProtocol.tokenFrom(connect))
        assertFalse(SamsungProtocol.isUnauthorizedEvent(connect))
        val denied = """{"event":"ms.channel.unauthorized"}"""
        assertTrue(SamsungProtocol.isUnauthorizedEvent(denied))
        assertNull(SamsungProtocol.tokenFrom(denied))
        assertNull(SamsungProtocol.parseEvent("not json"))
    }

    // ------------------------------------------------------------------ LG webOS

    @Test
    fun lgRegisterMessageContainsManifestAndOptionalKey() {
        val first = Json.parseToJsonElement(LgProtocol.registerMessage(null)).jsonObject
        assertEquals("register", first["type"]!!.jsonPrimitive.content)
        assertEquals("register_0", first["id"]!!.jsonPrimitive.content)
        val payload = first["payload"]!!.jsonObject
        assertEquals("PROMPT", payload["pairingType"]!!.jsonPrimitive.content)
        assertFalse(payload.containsKey("client-key"))
        assertTrue(payload["manifest"]!!.jsonObject.containsKey("signed"))

        val again = Json.parseToJsonElement(LgProtocol.registerMessage("client-key-123")).jsonObject
        assertEquals("client-key-123", again["payload"]!!.jsonObject["client-key"]!!.jsonPrimitive.content)
    }

    @Test
    fun lgRegisteredClientKeyParsesOldAndNewFormats() {
        assertEquals(
            "abc-def",
            LgProtocol.registeredClientKey("""{"type":"registered","payload":{"client-key":"abc-def"}}"""),
        )
        assertEquals(
            "xyz-123",
            LgProtocol.registeredClientKey("""{"id":"register_0","type":"response","payload":{"client-key":"xyz-123"}}"""),
        )
        assertNull(LgProtocol.registeredClientKey("""{"type":"error","error":"denied"}"""))
        assertNull(LgProtocol.registeredClientKey("garbage"))
    }

    @Test
    fun lgRequestsAndPointerButtons() {
        val request = Json.parseToJsonElement(LgProtocol.request("req_1", "ssap://audio/volumeUp")).jsonObject
        assertEquals("request", request["type"]!!.jsonPrimitive.content)
        assertEquals("ssap://audio/volumeUp", request["uri"]!!.jsonPrimitive.content)
        assertEquals("req_1", request["id"]!!.jsonPrimitive.content)

        val button = Json.parseToJsonElement(LgProtocol.pointerButton("ENTER")).jsonObject
        assertEquals("button", button["type"]!!.jsonPrimitive.content)
        assertEquals("ENTER", button["name"]!!.jsonPrimitive.content)

        assertEquals("UP", LgProtocol.pointerButtonFor(RemoteCommand.UP))
        assertEquals("ENTER", LgProtocol.pointerButtonFor(RemoteCommand.OK))
        assertEquals("BACK", LgProtocol.pointerButtonFor(RemoteCommand.BACK))
        assertNull(LgProtocol.pointerButtonFor(RemoteCommand.VOLUME_UP))
        assertEquals("ssap://audio/volumeUp", LgProtocol.ssapUriFor(RemoteCommand.VOLUME_UP))
        assertEquals("ssap://tv/channelDown", LgProtocol.ssapUriFor(RemoteCommand.CHANNEL_DOWN))
        assertEquals("ssap://media.controls/stop", LgProtocol.ssapUriFor(RemoteCommand.STOP))
    }

    @Test
    fun lgPointerSocketPathAndUrl() {
        val message = LgProtocol.parse("""{"id":"req_2","type":"response","payload":{"socketPath":"ws://192.168.1.20:3000/resources/xyz"}}""")!!
        assertEquals("ws://192.168.1.20:3000/resources/xyz", LgProtocol.pointerSocketPath(message))
        assertEquals(
            "wss://192.168.1.20:3000/resources/xyz",
            LgProtocol.pointerUrl("/resources/xyz", "192.168.1.20", 3000, secure = true),
        )
        assertEquals(
            "ws://192.168.1.20:3000/resources/xyz",
            LgProtocol.pointerUrl("ws://192.168.1.20:3000/resources/xyz", "192.168.1.20", 3000, secure = true),
        )
        val mute = LgProtocol.setMutePayload(true)
        assertEquals("true", mute["mute"]!!.jsonPrimitive.content)
        assertEquals(0, LgProtocol.insertTextPayload("ciao")["replace"]!!.jsonPrimitive.content.toInt())
    }

    // ------------------------------------------------------------------ Roku ECP

    @Test
    fun rokuKeyMappingAndUrls() {
        assertEquals("http://192.168.1.60:8060/query/device-info", RokuProtocol.deviceInfoUrl("192.168.1.60"))
        assertEquals("http://192.168.1.60:8060/keypress/VolumeUp", RokuProtocol.keypressUrl("192.168.1.60", "VolumeUp"))
        assertEquals("VolumeUp", RokuProtocol.keyFor(RemoteCommand.VOLUME_UP))
        assertEquals("VolumeDown", RokuProtocol.keyFor(RemoteCommand.VOLUME_DOWN))
        assertEquals("VolumeMute", RokuProtocol.keyFor(RemoteCommand.MUTE))
        assertEquals("Home", RokuProtocol.keyFor(RemoteCommand.HOME))
        assertEquals("Back", RokuProtocol.keyFor(RemoteCommand.BACK))
        assertEquals("Select", RokuProtocol.keyFor(RemoteCommand.OK))
        assertEquals("Power", RokuProtocol.keyFor(RemoteCommand.POWER))
        assertEquals("ChannelUp", RokuProtocol.keyFor(RemoteCommand.CHANNEL_UP))
        assertNull(RokuProtocol.keyFor(RemoteCommand.MENU))
    }

    // ------------------------------------------------------------------ Wake-on-LAN

    @Test
    fun wakeOnLanMagicPacketLayout() {
        val packet = WakeOnLan.buildMagicPacket("aa-bb-cc-dd-ee-ff")
        assertEquals(102, packet.size)
        assertEquals(6, packet.copyOfRange(0, 6).count { (it.toInt() and 0xFF) == 0xFF })
        val mac = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte())
        for (rep in 0 until 16) {
            assertArrayEquals(mac, packet.copyOfRange(6 + rep * 6, 6 + rep * 6 + 6))
        }
        assertArrayEquals(packet, WakeOnLan.buildMagicPacket("AABB.CCDD.EEFF"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun wakeOnLanRejectsInvalidMac() {
        WakeOnLan.buildMagicPacket("AA:BB:CC:DD:EE")
    }

    // ------------------------------------------------------------------ Hisense VIDAA

    @Test
    fun vidaaTopicsAndPayloads() {
        val client = "aa:bb:cc:dd:ee:ff\$normal"
        assertEquals("/remoteapp/tv/remote_service/$client/actions/sendkey", VidaaProtocol.topicSendKey(client))
        assertEquals("/remoteapp/tv/ui_service/$client/actions/authenticationcode", VidaaProtocol.topicAction("ui_service", client, "authenticationcode"))
        assertEquals("/remoteapp/tv/platform_service/$client/data/gettoken", VidaaProtocol.topicGetToken(client))
        assertTrue(VidaaProtocol.wildcardTopics(client).contains("/remoteapp/mobile/broadcast/#"))

        val auth = Json.parseToJsonElement(VidaaProtocol.authCodePayload("0421")).jsonObject
        assertEquals("0421", auth["authNum"]!!.jsonPrimitive.content)
        val connect = Json.parseToJsonElement(VidaaProtocol.appConnectPayload()).jsonObject
        assertEquals(2, connect["app_version"]!!.jsonPrimitive.content.toInt())
        assertEquals("KEY_VOLUMEUP", VidaaProtocol.keyFor(RemoteCommand.VOLUME_UP, playing = false))
        assertEquals("KEY_VOLUMEUP", VidaaProtocol.keyFor(RemoteCommand.VOLUME_UP, playing = false))
        assertEquals("KEY_MUTE", VidaaProtocol.keyFor(RemoteCommand.MUTE, playing = false))
        assertEquals("KEY_CHANNELUP", VidaaProtocol.keyFor(RemoteCommand.CHANNEL_UP, playing = false))
        assertEquals("KEY_RETURNS", VidaaProtocol.keyFor(RemoteCommand.BACK, playing = false))
        assertEquals("KEY_PLAY", VidaaProtocol.keyFor(RemoteCommand.PLAY_PAUSE, playing = false))
        assertEquals("KEY_PAUSE", VidaaProtocol.keyFor(RemoteCommand.PLAY_PAUSE, playing = true))
        assertEquals("KEY_FORWARDS", VidaaProtocol.keyFor(RemoteCommand.FAST_FORWARD, playing = false))
        for (command in RemoteCommand.entries) assertNotNull(command.name, VidaaProtocol.keyFor(command, playing = false))
    }

    @Test
    fun vidaaTextInputTokens() {
        val client = "aa:bb:cc:dd:ee:ff\$normal"
        assertEquals("/remoteapp/tv/remote_service/$client/actions/input", VidaaProtocol.topicInput(client))
        assertEquals(
            listOf("Lit_n", "Lit_o", "Lit_m", "Lit_e", "Lit_@", "Lit_m", "Lit_a", "Lit_i", "Lit_l", "Lit_.", "Lit_i", "Lit_t"),
            VidaaProtocol.textTokens("nome@mail.it"),
        )
        assertEquals(listOf("Lit_P", "Lit_a", "Lit_s", "Lit_s", "Lit_SPACE", "Lit_1", "Lit_!"), VidaaProtocol.textTokens("Pass 1!"))
        assertEquals(listOf("Lit__", "Lit_-"), VidaaProtocol.textTokens("_-"))
        assertEquals(listOf("Lit_a", "Lit_ENTER", "Lit_b", "Lit_TAB"), VidaaProtocol.textTokens("a\nb\t"))
        assertTrue(uniremote.core.model.TvCapabilities.forBrand(uniremote.core.model.TvBrand.HISENSE_VIDAA).textInput)
    }

    @Test
    fun vidaaPairingResultAndTokenParsing() {
        val ok = VidaaProtocol.parseAuthResult("/remoteapp/mobile/x/ui_service/data/authenticationcode", """{"result":1,"info":""}""")
        assertEquals(true, ok?.ok)
        val wrong = VidaaProtocol.parseAuthResult("/remoteapp/mobile/x/ui_service/data/authenticationcode", """{"result":100,"info":"Wrong authNum!!"}""")
        assertEquals(false, wrong?.ok)
        assertEquals("Wrong authNum!!", wrong?.info)
        assertNull(VidaaProtocol.parseAuthResult("/remoteapp/mobile/x/ui_service/data/state", """{"result":1}"""))
        assertEquals("tok12345", VidaaProtocol.parseToken("""{"accesstoken":"tok12345","refreshtoken":"r"}"""))
        assertNull(VidaaProtocol.parseToken("{}"))
        assertTrue(VidaaProtocol.generateClientId().endsWith("\$normal"))
    }

    @Test
    fun appLaunchPayloads() {
        val netflix = Json.parseToJsonElement(VidaaProtocol.launchAppPayload(TvApp.NETFLIX)).jsonObject
        assertEquals("netflix", netflix["url"]!!.jsonPrimitive.content)
        assertEquals("37", netflix["urlType"]!!.jsonPrimitive.content)
        assertEquals("/remoteapp/tv/ui_service/x/actions/launchapp", VidaaProtocol.topicLaunchApp("x"))
        assertEquals("/remoteapp/tv/ui_service/x/actions/applist", VidaaProtocol.topicAppList("x"))
        val entries = VidaaProtocol.parseAppList("""[{"appId":"42","name":"DAZN","url":"dazn_app","urlType":37,"storeType":99}]""")
        assertEquals(1, entries.size)
        val dazn = Json.parseToJsonElement(VidaaProtocol.launchAppPayload(TvApp.DAZN, entries)).jsonObject
        assertEquals("42", dazn["appId"]!!.jsonPrimitive.content)
        assertEquals("dazn_app", dazn["url"]!!.jsonPrimitive.content)
        assertEquals("99", dazn["storeType"]!!.jsonPrimitive.content)

        val samsung = Json.parseToJsonElement(SamsungProtocol.launchAppMessage(TvApp.YOUTUBE)).jsonObject
        assertEquals("ms.channel.emit", samsung["method"]!!.jsonPrimitive.content)
        val params = samsung["params"]!!.jsonObject
        assertEquals("ed.apps.launch", params["event"]!!.jsonPrimitive.content)
        assertEquals("111299001912", params["data"]!!.jsonObject["appId"]!!.jsonPrimitive.content)
        assertEquals("netflix", LgProtocol.launchAppPayload(TvApp.NETFLIX)["id"]!!.jsonPrimitive.content)
        assertEquals("dazn", LgProtocol.launchAppPayload(TvApp.DAZN)["id"]!!.jsonPrimitive.content)
        assertEquals("http://192.168.1.60:8060/launch/12", RokuProtocol.launchUrl("192.168.1.60", RokuProtocol.channelIdFor(TvApp.NETFLIX)))
        assertTrue(TvCapabilities.forBrand(TvBrand.HISENSE_VIDAA).supportsApp(TvApp.DAZN))
        assertTrue(TvCapabilities.forBrand(TvBrand.SAMSUNG).supportsApp(TvApp.NETFLIX))
        assertTrue(TvCapabilities.forBrand(TvBrand.ROKU).supportsApp(TvApp.YOUTUBE))
        assertFalse(TvCapabilities.forBrand(TvBrand.ANDROID_TV).supportsApp(TvApp.NETFLIX))
        assertFalse(TvCapabilities.forBrand(TvBrand.DLNA).supportsApp(TvApp.DAZN))
    }

    // ------------------------------------------------------------------ DLNA / UPnP RenderingControl

    @Test
    fun upnpSoapSetVolumeEnvelope() {
        val envelope = UpnpSoap.setVolumeEnvelope("urn:schemas-upnp-org:service:RenderingControl:1", 42)
        assertTrue(envelope.contains("<u:SetVolume xmlns:u=\"urn:schemas-upnp-org:service:RenderingControl:1\">"))
        assertTrue(envelope.contains("<InstanceID>0</InstanceID>"))
        assertTrue(envelope.contains("<Channel>Master</Channel>"))
        assertTrue(envelope.contains("<DesiredVolume>42</DesiredVolume>"))
        assertTrue(envelope.contains("</u:SetVolume>"))
        assertEquals("\"urn:schemas-upnp-org:service:RenderingControl:1#SetVolume\"", UpnpSoap.soapAction("urn:schemas-upnp-org:service:RenderingControl:1", "SetVolume"))

        val clamped = UpnpSoap.setVolumeEnvelope("urn:schemas-upnp-org:service:RenderingControl:2", 250)
        assertTrue(clamped.contains("<DesiredVolume>100</DesiredVolume>"))
        assertTrue(clamped.contains("xmlns:u=\"urn:schemas-upnp-org:service:RenderingControl:2\""))
    }

    @Test
    fun upnpSoapSetMuteAndGetEnvelopes() {
        val setMute = UpnpSoap.setMuteEnvelope("urn:schemas-upnp-org:service:RenderingControl:1", muted = true)
        assertTrue(setMute.contains("<u:SetMute"))
        assertTrue(setMute.contains("<DesiredMute>1</DesiredMute>"))
        val unmute = UpnpSoap.setMuteEnvelope("urn:schemas-upnp-org:service:RenderingControl:1", muted = false)
        assertTrue(unmute.contains("<DesiredMute>0</DesiredMute>"))
        assertTrue(UpnpSoap.getVolumeEnvelope("urn:schemas-upnp-org:service:RenderingControl:1").contains("<u:GetVolume"))
        assertTrue(UpnpSoap.getMuteEnvelope("urn:schemas-upnp-org:service:RenderingControl:1").contains("<u:GetMute"))
    }

    @Test
    fun upnpSoapParsesResponses() {
        val volumeResponse = """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:GetVolumeResponse xmlns:u="urn:schemas-upnp-org:service:RenderingControl:1"><CurrentVolume>37</CurrentVolume></u:GetVolumeResponse></s:Body></s:Envelope>"""
        assertEquals(37, UpnpSoap.parseVolumeResponse(volumeResponse))
        assertEquals(true, UpnpSoap.parseMuteResponse("<x><CurrentMute>1</CurrentMute></x>"))
        assertEquals(false, UpnpSoap.parseMuteResponse("<x><CurrentMute>0</CurrentMute></x>"))
        assertNull(UpnpSoap.parseVolumeResponse("<x/>"))
    }

    // ------------------------------------------------------------------ Android TV Remote v2

    @Test
    fun androidTvPairingMessagesEncodeExpectedFields() {
        val request = ProtoReader.parse(AndroidTvProtocol.pairingRequest("UniRemote")).associateBy { it.number }
        assertEquals(2, request[1]?.asInt())
        assertEquals(200, request[2]?.asInt())
        val inner = ProtoReader.parse(request[10]!!.bytes!!).associateBy { it.number }
        assertEquals("atvremote", inner[1]?.asString())
        assertEquals("UniRemote", inner[2]?.asString())

        val options = ProtoReader.parse(AndroidTvProtocol.pairingOptions()).associateBy { it.number }
        val optionBody = ProtoReader.parse(options[20]!!.bytes!!).associateBy { it.number }
        assertEquals(1, optionBody[3]?.asInt())
        val encoding = ProtoReader.parse(optionBody[1]!!.bytes!!).associateBy { it.number }
        assertEquals(3, encoding[1]?.asInt())
        assertEquals(6, encoding[2]?.asInt())

        val configuration = ProtoReader.parse(AndroidTvProtocol.pairingConfiguration()).associateBy { it.number }
        val configBody = ProtoReader.parse(configuration[30]!!.bytes!!).associateBy { it.number }
        assertEquals(1, configBody[2]?.asInt())

        val secret = ProtoReader.parse(AndroidTvProtocol.pairingSecret(ByteArray(32) { 7 })).associateBy { it.number }
        val secretBody = ProtoReader.parse(secret[40]!!.bytes!!).associateBy { it.number }
        assertEquals(32, secretBody[1]!!.bytes!!.size)
    }

    @Test
    fun androidTvPairingMessageParsing() {
        // RequestAck (campo 11), Options (20), ConfigurationAck (31), SecretAck (41)
        fun probe(field: Int, status: Int = 200): ByteArray =
            ProtoWriter().varint(1, 2).varint(2, status).message(field, ByteArray(0)).toByteArray()
        assertEquals(AndroidTvProtocol.PairingKind.REQUEST_ACK, AndroidTvProtocol.parsePairingMessage(probe(11)).kind)
        assertEquals(AndroidTvProtocol.PairingKind.OPTIONS, AndroidTvProtocol.parsePairingMessage(probe(20)).kind)
        assertEquals(AndroidTvProtocol.PairingKind.CONFIGURATION_ACK, AndroidTvProtocol.parsePairingMessage(probe(31)).kind)
        val ack = AndroidTvProtocol.parsePairingMessage(probe(41))
        assertEquals(AndroidTvProtocol.PairingKind.SECRET_ACK, ack.kind)
        assertEquals(200, ack.status)
        assertEquals(402, AndroidTvProtocol.parsePairingMessage(probe(41, 402)).status)
    }

    @Test
    fun androidTvRemoteMessageCodec() {
        val configure = AndroidTvProtocol.parseRemoteMessage(AndroidTvProtocol.remoteConfigure(611, "TV", "Vendor"))
        assertTrue(configure is AndroidTvProtocol.Incoming.Configure)
        configure as AndroidTvProtocol.Incoming.Configure
        assertEquals(611, configure.code1)
        assertEquals("TV", configure.model)
        assertEquals("Vendor", configure.vendor)

        assertEquals(AndroidTvProtocol.Incoming.SetActive, AndroidTvProtocol.parseRemoteMessage(AndroidTvProtocol.remoteSetActive(615)))
        val startMessage = ProtoWriter().message(40, ProtoWriter().bool(1, true).toByteArray()).toByteArray()
        assertEquals(AndroidTvProtocol.Incoming.Start(true), AndroidTvProtocol.parseRemoteMessage(startMessage))
        val stopMessage = ProtoWriter().message(40, ProtoWriter().bool(1, false).toByteArray()).toByteArray()
        assertEquals(AndroidTvProtocol.Incoming.Start(false), AndroidTvProtocol.parseRemoteMessage(stopMessage))
        val pingRequest = ProtoWriter().message(8, ProtoWriter().varint(1, 77).varint(2, 0).toByteArray()).toByteArray()
        assertEquals(AndroidTvProtocol.Incoming.PingRequest(77), AndroidTvProtocol.parseRemoteMessage(pingRequest))
        assertEquals(AndroidTvProtocol.Incoming.Error, AndroidTvProtocol.parseRemoteMessage(ProtoWriter().message(3, ByteArray(0)).toByteArray()))

        val keyInject = ProtoReader.parse(AndroidTvProtocol.remoteKeyInject(24)).single()
        assertEquals(10, keyInject.number)
        val body = ProtoReader.parse(keyInject.bytes!!).associateBy { it.number }
        assertEquals(24, body[1]?.asInt())
        assertEquals(3, body[2]?.asInt())

        val ping = ProtoReader.parse(AndroidTvProtocol.remotePingResponse(77)).single()
        assertEquals(9, ping.number)
        assertEquals(77, ProtoReader.parse(ping.bytes!!).single().asInt())

        val ime = ProtoReader.parse(AndroidTvProtocol.remoteImeBatchEdit(3, 5, "ciao")).single()
        assertEquals(21, ime.number)
        val batch = ProtoReader.parse(ime.bytes!!).associateBy { it.number }
        assertEquals(3, batch[1]?.asInt())
        assertEquals(5, batch[2]?.asInt())
        val editInfo = ProtoReader.parse(batch[3]!!.bytes!!).associateBy { it.number }
        assertEquals(1, editInfo[1]?.asInt())
        val imeObject = ProtoReader.parse(editInfo[2]!!.bytes!!).associateBy { it.number }
        assertEquals(4, imeObject[1]?.asInt())
        assertEquals(4, imeObject[2]?.asInt())
        assertEquals("ciao", imeObject[3]?.asString())
    }

    @Test
    fun androidTvKeyCodes() {
        assertEquals(26, AndroidTvProtocol.keyCodeFor(RemoteCommand.POWER))
        assertEquals(3, AndroidTvProtocol.keyCodeFor(RemoteCommand.HOME))
        assertEquals(4, AndroidTvProtocol.keyCodeFor(RemoteCommand.BACK))
        assertEquals(19, AndroidTvProtocol.keyCodeFor(RemoteCommand.UP))
        assertEquals(20, AndroidTvProtocol.keyCodeFor(RemoteCommand.DOWN))
        assertEquals(21, AndroidTvProtocol.keyCodeFor(RemoteCommand.LEFT))
        assertEquals(22, AndroidTvProtocol.keyCodeFor(RemoteCommand.RIGHT))
        assertEquals(23, AndroidTvProtocol.keyCodeFor(RemoteCommand.OK))
        assertEquals(24, AndroidTvProtocol.keyCodeFor(RemoteCommand.VOLUME_UP))
        assertEquals(25, AndroidTvProtocol.keyCodeFor(RemoteCommand.VOLUME_DOWN))
        assertEquals(91, AndroidTvProtocol.keyCodeFor(RemoteCommand.MUTE))
        assertEquals(166, AndroidTvProtocol.keyCodeFor(RemoteCommand.CHANNEL_UP))
        assertEquals(167, AndroidTvProtocol.keyCodeFor(RemoteCommand.CHANNEL_DOWN))
        assertEquals(85, AndroidTvProtocol.keyCodeFor(RemoteCommand.PLAY_PAUSE))
        assertEquals(176, AndroidTvProtocol.keyCodeFor(RemoteCommand.SETTINGS))
        for (command in RemoteCommand.entries) assertNotNull(command.name, AndroidTvProtocol.keyCodeFor(command))
    }

    @Test
    fun androidTvNameAndMacFromCertificateSubject() {
        val shield = AndroidTvProtocol.parseTvNameAndMac("CN=atvremote/darcy/darcy/SHIELD Android TV/AA:BB:CC:DD:EE:FF")
        assertEquals("SHIELD Android TV", shield.first)
        assertEquals("AA:BB:CC:DD:EE:FF", shield.second)
        val nexus = AndroidTvProtocol.parseTvNameAndMac("dnQualifier=fugu/fugu/Nexus Player,CN=atvremote,OU=Android,11:22:33:44:55:66")
        assertEquals("Nexus Player", nexus.first)
        assertEquals("11:22:33:44:55:66", nexus.second)
    }

    @Test
    fun androidTvPairingSecretMatchesCode() {
        val client = TvCertificate.generateClientIdentity("UniRemoteTest")
        val server = TvCertificate.generateClientIdentity("AndroidTV")
        val pinSuffix = "4F2A"
        // Il primo byte del digest è il prefisso esadecimale del codice mostrato dalla TV.
        val probe = AndroidTvProtocol.computePairingSecret(client.certificate, server.certificate, "00$pinSuffix")
        val prefix = "%02X".format(probe[0].toInt() and 0xFF)
        val code = prefix + pinSuffix
        val secret = AndroidTvProtocol.computePairingSecret(client.certificate, server.certificate, code)
        assertArrayEquals(probe, secret)
        assertTrue(AndroidTvProtocol.pairingCodeMatches(secret, code))
        val wrongCode = "%02X".format(((secret[0].toInt() and 0xFF) + 1) and 0xFF) + pinSuffix
        assertFalse(AndroidTvProtocol.pairingCodeMatches(secret, wrongCode))
    }

    @Test
    fun protoStreamFramesAndParsesMessages() {
        val first = AndroidTvProtocol.remoteKeyInject(24)
        val second = AndroidTvProtocol.remoteSetActive(615)
        val stream = ProtoStream(java.io.ByteArrayInputStream(ProtoStream.frame(first) + ProtoStream.frame(second)))
        assertArrayEquals(first, stream.readMessage())
        assertArrayEquals(second, stream.readMessage())
        assertNull(stream.readMessage())
        // Messaggio lungo (>127 byte): la lunghezza usa due byte di varint
        val long = ByteArray(300) { 1 }
        val framed = ProtoStream.frame(long)
        assertArrayEquals(long, ProtoStream(java.io.ByteArrayInputStream(framed)).readMessage())
    }
}
