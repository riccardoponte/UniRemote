package uniremote.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpnpXmlTest {
    private val samsungRenderer = """
        <?xml version="1.0" encoding="utf-8"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:sec="http://www.sec.co.kr/">
          <specVersion><major>1</major><minor>0</minor></specVersion>
          <device>
            <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
            <friendlyName>[TV] Salotto &amp; Cucina</friendlyName>
            <manufacturer>Samsung Electronics</manufacturer>
            <modelName>UE55RU7400</modelName>
            <modelNumber>UE55RU7400UXZT</modelNumber>
            <UDN>uuid:7a1b2c3d-4e5f-6789-abcd-ef0123456789</UDN>
            <sec:MACAddress>AA:BB:CC:DD:EE:FF</sec:MACAddress>
            <serviceList>
              <service>
                <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                <serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId>
                <controlURL>/upnp/control/RenderingControl1</controlURL>
                <eventSubURL>/upnp/event/RenderingControl1</eventSubURL>
                <SCPDURL>/RenderingControl.xml</SCPDURL>
              </service>
            </serviceList>
          </device>
        </root>
    """.trimIndent()

    private val vidaaDescription = """
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <device>
            <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
            <friendlyName>Hisense 65A71FS</friendlyName>
            <manufacturer>Hisense</manufacturer>
            <modelName>65A71FS</modelName>
            <modelDescription>transport_protocol=2100
platform=1
model_name=65A71FS
macWifi=AABBCCDDEEFF
macEthernet=001122334455
mqttport=36669</modelDescription>
            <UDN>uuid:hisense-0001</UDN>
          </device>
        </root>
    """.trimIndent()

    @Test
    fun parsesRendererDescriptionWithRenderingControl() {
        val description = UpnpXml.parseDescription(samsungRenderer)
        assertNotNull(description)
        description!!
        assertEquals("[TV] Salotto & Cucina", description.friendlyName)
        assertEquals("Samsung Electronics", description.manufacturer)
        assertEquals("UE55RU7400", description.modelName)
        assertEquals("7a1b2c3d-4e5f-6789-abcd-ef0123456789", SsdpParser.uuidFromUdn(description.udn))
        assertEquals("AA:BB:CC:DD:EE:FF", description.macAddress)
        val rc = description.renderingControl()
        assertNotNull(rc)
        assertEquals("urn:schemas-upnp-org:service:RenderingControl:1", rc!!.serviceType)
        assertEquals("/upnp/control/RenderingControl1", rc.controlUrl)
        assertTrue(description.modelDescriptionPairs.isEmpty())
    }

    @Test
    fun parsesVidaaModelDescriptionBlock() {
        val description = UpnpXml.parseDescription(vidaaDescription)!!
        assertEquals(36669, description.vidaaMqttPort)
        assertEquals("AA:BB:CC:DD:EE:FF", description.vidaaMac)
        assertEquals("2100", description.modelDescriptionPairs["transport_protocol"])
        assertEquals("65A71FS", description.modelDescriptionPairs["model_name"])
        assertNull(description.renderingControl())
    }

    @Test
    fun resolvesRelativeAndAbsoluteControlUrls() {
        assertEquals(
            "http://192.168.1.40:9197/upnp/control/RenderingControl1",
            UpnpSoap.resolveUrl("http://192.168.1.40:9197/dmr", "/upnp/control/RenderingControl1"),
        )
        assertEquals(
            "http://192.168.1.40:9197/a/b.xml",
            UpnpSoap.resolveUrl("http://192.168.1.40:9197/desc/device.xml", "../a/b.xml"),
        )
        assertEquals(
            "http://192.168.1.50:8080/rc",
            UpnpSoap.resolveUrl("http://192.168.1.40:9197/dmr", "http://192.168.1.50:8080/rc"),
        )
    }

    @Test
    fun rejectsNonUpnpXml() {
        assertNull(UpnpXml.parseDescription("not xml"))
        assertNull(UpnpXml.parseDescription("<html><body>ciao</body></html>"))
        // Nessuna risoluzione di entità esterne o DTD
        val xxe = "<?xml version=\"1.0\"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><root><device><friendlyName>&xxe;</friendlyName></device></root>"
        val parsed = UpnpXml.parseDescription(xxe)
        assertNotNull(parsed)
        assertFalse(parsed!!.friendlyName.orEmpty().contains("root:"))
    }

    @Test
    fun xmlLiteHandlesEntitiesCdataAndSelfClosingTags() {
        val root = SimpleXml.parse("<a x=\"1\" y='2'><b>uno &lt; due &#65; &#x42;</b><c/><d><![CDATA[<raw>]]></d></a>")!!
        assertEquals("a", root.localName)
        assertEquals("1", root.attributes["x"])
        assertEquals("2", root.attributes["y"])
        assertEquals("uno < due A B", root.childText("b"))
        assertNotNull(root.child("c"))
        assertNull(root.childText("c"))
        assertEquals("<raw>", root.childText("d"))
        assertEquals("<&>\"'", SimpleXml.escape("<&>\"'").let { SimpleXml.parse("<x>${it}</x>")!!.text })
    }

    @Test
    fun parsesRokuDeviceInfo() {
        val xml = """
            <device-info>
              <udn>2N005P123456</udn>
              <serial-number>YH00AB123456</serial-number>
              <device-id>S1234567890</device-id>
              <vendor-name>Roku</vendor-name>
              <model-name>65R635</model-name>
              <model-number>65R635</model-number>
              <is-tv>true</is-tv>
              <is-stick>false</is-stick>
              <power-mode>PowerOn</power-mode>
              <user-device-name>Roku TV Salotto</user-device-name>
              <wifi-mac>d8:31:34:aa:bb:cc</wifi-mac>
              <ethernet-mac>d8:31:34:aa:bb:dd</ethernet-mac>
            </device-info>
        """.trimIndent()
        val info = RokuProtocol.parseDeviceInfo(xml)
        assertNotNull(info)
        info!!
        assertEquals("Roku TV Salotto", info.name)
        assertEquals("65R635", info.model)
        assertEquals("D8:31:34:AA:BB:CC", info.mac)
        assertEquals("YH00AB123456", info.serial)
        assertTrue(info.isTv)
        assertEquals("PowerOn", info.powerMode)
        assertNull(RokuProtocol.parseDeviceInfo("<html/>"))
    }
}
