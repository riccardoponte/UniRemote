package uniremote.core.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniremote.core.model.TvBrand

class DeviceRepositoryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun samsung(id: String = "samsung:tv-1", ip: String = "192.168.1.30") = SavedDevice(
        id = id,
        brand = TvBrand.SAMSUNG,
        name = "TV Salotto",
        ip = ip,
        model = "UE55RU7400",
        mac = "AA:BB:CC:DD:EE:FF",
        token = "12345678",
        paired = true,
        lastUsedAt = 1700000000000L,
    )

    private fun androidTv() = SavedDevice(
        id = "androidtv:living",
        brand = TvBrand.ANDROID_TV,
        name = "SHIELD",
        ip = "192.168.1.31",
        mac = "11:22:33:44:55:66",
        tlsClientCertPem = "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n",
        tlsClientKeyPem = "-----BEGIN PRIVATE KEY-----\nMIIB\n-----END PRIVATE KEY-----\n",
        paired = true,
    )

    private fun lg() = SavedDevice(
        id = "lg:webos-1",
        brand = TvBrand.LG,
        name = "LG Cine",
        ip = "192.168.1.32",
        clientKey = "client-key-abc",
        paired = true,
    )

    @Test
    fun savesDevicesTokensAndLastUsedDevice() {
        val dir = temp.newFolder("repo")
        val repository = DeviceRepository(dir)
        assertTrue(repository.devices.isEmpty())

        repository.upsert(samsung())
        repository.upsert(androidTv())
        repository.upsert(lg())
        repository.setLastDeviceId("samsung:tv-1")

        // Ricarica da disco: i dati devono essere identici (persistenza JSON su file).
        val reloaded = DeviceRepository(dir)
        assertEquals(3, reloaded.devices.size)
        assertEquals("samsung:tv-1", reloaded.lastDeviceId)
        val tv = reloaded.find("samsung:tv-1")
        assertNotNull(tv)
        assertEquals("12345678", tv!!.token)
        assertEquals("AA:BB:CC:DD:EE:FF", tv.mac)
        assertEquals(TvBrand.SAMSUNG, tv.brand)
        assertTrue(tv.paired)

        val shield = reloaded.find("androidtv:living")!!
        assertEquals("-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n", shield.tlsClientCertPem)
        assertTrue(shield.tlsClientKeyPem!!.startsWith("-----BEGIN PRIVATE KEY-----"))

        val lgTv = reloaded.find("lg:webos-1")!!
        assertEquals("client-key-abc", lgTv.clientKey)
    }

    @Test
    fun updatesExistingDeviceWithoutDuplicates() {
        val dir = temp.newFolder("repo-update")
        val repository = DeviceRepository(dir)
        repository.upsert(samsung())
        repository.upsert(samsung(ip = "192.168.1.99").copy(token = "99999999"))
        assertEquals(1, repository.devices.size)
        assertEquals("192.168.1.99", repository.devices.single().ip)
        assertEquals("99999999", DeviceRepository(dir).find("samsung:tv-1")!!.token)
    }

    @Test
    fun removesDeviceAndClearsLastUsed() {
        val dir = temp.newFolder("repo-remove")
        val repository = DeviceRepository(dir)
        repository.upsert(samsung())
        repository.upsert(lg())
        repository.setLastDeviceId("samsung:tv-1")
        repository.remove("samsung:tv-1")
        assertNull(repository.find("samsung:tv-1"))
        assertNull(repository.lastDeviceId)
        assertEquals(1, repository.devices.size)
        assertNull(DeviceRepository(dir).find("samsung:tv-1"))
    }

    @Test
    fun corruptedFileFallsBackToEmptyStore() {
        val dir = temp.newFolder("repo-corrupt")
        java.io.File(dir, "devices.json").writeText("{ questo non è JSON")
        val repository = DeviceRepository(dir)
        assertTrue(repository.devices.isEmpty())
        repository.upsert(samsung())
        assertEquals(1, DeviceRepository(dir).devices.size)
    }

    @Test
    fun vidaaConfigIsPersisted() {
        val dir = temp.newFolder("repo-vidaa")
        val repository = DeviceRepository(dir)
        assertEquals("hisenseservice", repository.vidaaConfig.username)
        assertEquals(36669, uniremote.core.protocol.VidaaProtocol.PORT)
        val custom = VidaaClientConfig(
            useTls = true,
            username = "custom-user",
            password = "custom-pass",
            clientId = "aa:bb:cc:dd:ee:ff\$normal",
            clientCertPemPath = "/tmp/cert.pem",
            clientKeyPemPath = "/tmp/key.pem",
            mqttProtocolVersion = 4,
            keepAliveSeconds = 45,
        )
        repository.updateVidaaConfig(custom)
        val reloaded = DeviceRepository(dir).vidaaConfig
        assertEquals("custom-user", reloaded.username)
        assertEquals("custom-pass", reloaded.password)
        assertEquals("/tmp/cert.pem", reloaded.clientCertPemPath)
        assertEquals(4, reloaded.mqttProtocolVersion)
        assertTrue(reloaded.useTls)
    }

    @Test
    fun mergerKeepsCredentialsAndUpdatesNetworkInfo() {
        val stored = samsung()
        val discovered = SavedDevice(
            id = "samsung:other-id",
            brand = TvBrand.SAMSUNG,
            name = "TV Salotto (rinominata)",
            ip = "192.168.1.30",
            model = "UE55RU7400",
            mac = null,
            paired = false,
        )
        val videoK16 = SavedDevice(id = "roku:abc", brand = TvBrand.ROKU, name = "Roku Camera", ip = "192.168.1.60", mac = "D8:31:34:AA:BB:CC")
        val result = DeviceMerger.merge(listOf(stored), listOf(discovered, videoK16))

        assertEquals(1, result.stored.size)
        val merged = result.stored.single()
        // I token esistenti non si perdono e il dispositivo mantiene il suo id.
        assertEquals("samsung:tv-1", merged.id)
        assertEquals("12345678", merged.token)
        assertEquals("AA:BB:CC:DD:EE:FF", merged.mac)
        assertTrue(merged.paired)
        assertEquals("TV Salotto (rinominata)", merged.name)
        assertEquals(1, result.fresh.size)
        assertEquals("roku:abc", result.fresh.single().id)
        assertFalse(result.fresh.single().paired)
    }
}
