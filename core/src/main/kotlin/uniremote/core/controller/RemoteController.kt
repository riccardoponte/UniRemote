package uniremote.core.controller

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uniremote.core.adapter.ErrorKind
import uniremote.core.adapter.PinPairing
import uniremote.core.adapter.TvAdapter
import uniremote.core.adapter.TvAdapterFactory
import uniremote.core.adapter.TvRemoteException
import uniremote.core.adapter.unsupported
import uniremote.core.discovery.DiscoveryService
import uniremote.core.discovery.TvDiscovery
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.model.TvAppInfo
import uniremote.core.model.TvBrand
import uniremote.core.model.TvDevice
import uniremote.core.protocol.WakeOnLan
import uniremote.core.store.DeviceMerger
import uniremote.core.store.DeviceRepository
import uniremote.core.store.SavedDevice
import uniremote.core.util.IpValidator
import uniremote.core.util.MacAddress
import kotlin.coroutines.coroutineContext

/**
 * Cervello dell'app: scoperta, connessione, pairing, invio comandi e persistenza.
 * Espone tutto lo stato con un unico StateFlow.
 */
class RemoteController(
    private val repository: DeviceRepository,
    private val discovery: TvDiscovery = DiscoveryService(),
    private val adapterFactory: TvAdapterFactory = TvAdapterFactory(repository),
    private val wakeOnLan: (String, String?) -> Unit = { mac, ip -> WakeOnLan.send(mac, ip) },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(RemoteUiState())
    val state: StateFlow<RemoteUiState> = _state.asStateFlow()

    private val commandMutex = Mutex()
    @Volatile
    private var activeAdapter: TvAdapter? = null
    private var connectionJob: Job? = null
    private var scanJob: Job? = null
    private var sleepJob: Job? = null
    private var retryJob: Job? = null
    private var discoveredDrafts: List<SavedDevice> = emptyList()
    private var discoveredIds: Set<String> = emptySet()
    private var started = false
    private var manualJob: Job? = null

    /** Carica i dispositivi salvati e si collega all'ultima TV usata. */
    fun start() {
        if (started) return
        started = true
        val stored = repository.devices
        val last = repository.lastDeviceId?.let { id -> stored.firstOrNull { it.id == id } }
            ?: stored.lastOrNull { it.paired }
        refreshDevices(selectedId = last?.id)
        if (last != null) selectDevice(last.id)
    }

    fun shutdown() {
        connectionJob?.cancel()
        scanJob?.cancel()
        manualJob?.cancel()
        sleepJob?.cancel()
        sleepJob = null
        retryJob?.cancel()
        retryJob = null
        val adapter = activeAdapter
        activeAdapter = null
        // Disconnessione sincrona: chiudendo l'app il socket verso la TV va chiuso davvero,
        // altrimenti la TV tiene occupato l'unico slot telecomando e il client successivo non riceve risposte.
        if (adapter != null) {
            runBlocking { runCatching { withTimeoutOrNull(2_000) { adapter.disconnect() } } }
        }
        scope.cancel()
    }

    // ------------------------------------------------------------------ lista dispositivi

    private fun savedFor(id: String): SavedDevice? = repository.find(id) ?: discoveredDrafts.firstOrNull { it.id == id }

    private fun refreshDevices(selectedId: String? = _state.value.selectedDeviceId) {
        val stored = repository.devices.map { TvDevice.from(it, foundInLastScan = it.id in discoveredIds, savedInStore = true) }
        val fresh = discoveredDrafts
            .filter { draft -> repository.devices.none { DeviceMerger.matches(it, draft) } }
            .map { TvDevice.from(it, foundInLastScan = true, savedInStore = false) }
        val devices = stored + fresh
        _state.update { it.copy(devices = devices, selectedDeviceId = selectedId?.takeIf { id -> devices.any { it.id == id } }) }
    }

    // ------------------------------------------------------------------ scansione

    fun scan() {
        if (scanJob?.isActive == true) return
        scanJob = scope.launch {
            _state.update { it.copy(isScanning = true, error = null, notice = null) }
            try {
                val drafts = discovery.discover()
                applyDiscovery(drafts)
                _state.update {
                    it.copy(
                        isScanning = false,
                        notice = if (drafts.isEmpty()) "Nessuna TV trovata. Controlla che sia accesa e sulla stessa rete Wi-Fi." else "Trovate ${drafts.size} TV",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isScanning = false, error = "Scansione non riuscita: ${e.message ?: "errore sconosciuto"}") }
            }
        }
    }

    private fun applyDiscovery(drafts: List<SavedDevice>) {
        val result = DeviceMerger.merge(repository.devices, drafts)
        repository.replaceAll(result.stored)
        discoveredDrafts = result.fresh
        val matchedStored = drafts.mapNotNull { draft -> result.stored.firstOrNull { DeviceMerger.matches(it, draft) }?.id }.toSet()
        discoveredIds = matchedStored + drafts.map { it.id }
        refreshDevices()
    }

    /** Inserimento manuale: probe rapido delle porte note e dei protocolli. */
    fun addManualDevice(ip: String, mac: String?, forcedBrand: TvBrand?) {
        val cleanIp = ip.trim()
        if (!IpValidator.isValidIPv4(cleanIp)) {
            _state.update { it.copy(error = "Indirizzo IP non valido: «$cleanIp». Esempio: 192.168.1.50") }
            return
        }
        if (!mac.isNullOrBlank() && !MacAddress.isValid(mac)) {
            _state.update { it.copy(error = "MAC address non valido: «$mac». Esempio: AA:BB:CC:DD:EE:FF") }
            return
        }
        manualJob?.cancel()
        manualJob = scope.launch {
            _state.update { it.copy(isBusy = true, error = null, notice = null) }
            try {
                val drafts = discovery.probeManual(cleanIp, mac, forcedBrand)
                if (drafts.isEmpty()) {
                    _state.update {
                        it.copy(
                            isBusy = false,
                            error = "Nessuna TV supportata risponde su $cleanIp. Controlla l'IP, che la TV sia accesa e sulla stessa rete, oppure scegli il tipo di TV.",
                        )
                    }
                    return@launch
                }
                val result = DeviceMerger.merge(repository.devices, drafts)
                repository.replaceAll(result.stored)
                discoveredDrafts = (discoveredDrafts + result.fresh).distinctBy { it.id }
                val targetId = drafts.firstNotNullOf { draft ->
                    result.stored.firstOrNull { DeviceMerger.matches(it, draft) }?.id ?: result.fresh.firstOrNull { it.id == draft.id }?.id
                }
                discoveredIds = discoveredIds + targetId
                refreshDevices()
                _state.update { it.copy(isBusy = false) }
                selectDevice(targetId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isBusy = false, error = "Inserimento non riuscito: ${e.message ?: "errore sconosciuto"}") }
            }
        }
    }

    // ------------------------------------------------------------------ selezione e connessione

    fun selectDevice(id: String, silent: Boolean = false) {
        if (_state.value.selectedDeviceId != id) cancelSleepTimer()
        if (!silent) retryJob?.cancel()
        connectionJob?.cancel()
        connectionJob = scope.launch {
            val previous = activeAdapter
            activeAdapter = null
            if (previous != null) runCatching { previous.disconnect() }
            _state.update {
                if (silent) it.copy(selectedDeviceId = id)
                else it.copy(
                    selectedDeviceId = id,
                    link = LinkState.CONNECTING,
                    linkDetail = "Connessione in corso…",
                    error = null,
                    notice = null,
                    pinRequest = null,
                    isBusy = true,
                    tvApps = emptyList(),
                    tvAppsLoading = false,
                    tvAppsBusy = false,
                    tvAppsError = null,
                )
            }
            refreshDevices(selectedId = id)
            val saved = savedFor(id)
            if (saved == null) {
                fail("Dispositivo non trovato.")
                return@launch
            }
            val adapter = try {
                adapterFactory.create(saved)
            } catch (e: TvRemoteException) {
                fail(e.message ?: "Tipo di TV non supportato.")
                return@launch
            }
            adapter.onConnectionLost = { onAdapterLost(adapter) }
            activeAdapter = adapter
            try {
                if (adapterFactory.needsPairing(saved)) {
                    pairAndConnect(adapter, saved)
                } else {
                    try {
                        adapter.connect()
                    } catch (e: TvRemoteException) {
                        if (e.kind == ErrorKind.PAIRING_REQUIRED) {
                            pairAndConnect(adapter, saved)
                            return@launch
                        }
                        throw e
                    }
                    onConnected(adapter, saved)
                }
            } catch (e: CancellationException) {
                runCatching { adapter.disconnect() }
                throw e
            } catch (e: TvRemoteException) {
                adapterFailed(adapter, saved, e)
            } catch (e: Exception) {
                adapterFailed(adapter, saved, TvRemoteException(e.message ?: "Errore imprevisto", ErrorKind.GENERAL, e))
            }
        }
    }

    private suspend fun pairAndConnect(adapter: TvAdapter, saved: SavedDevice) {
        _state.update {
            it.copy(
                link = LinkState.PAIRING,
                linkDetail = pairingDetail(adapter.brand),
                isBusy = true,
                pinRequest = null,
                error = null,
            )
        }
        adapter.pair(null)
        coroutineContext.ensureActive()
        persistAdapter(adapter, saved)
        val pinPairing = adapter as? PinPairing
        if (pinPairing != null && pinPairing.awaitingPin) {
            _state.update {
                it.copy(
                    isBusy = false,
                    linkDetail = "In attesa del codice…",
                    pinRequest = pinRequestFor(adapter.brand, saved, pinPairing),
                )
            }
            return
        }
        adapter.connect()
        onConnected(adapter, saved)
    }

    private fun pairingDetail(brand: TvBrand): String = when (brand) {
        TvBrand.SAMSUNG -> "Premi «Consenti» sulla TV Samsung…"
        TvBrand.LG -> "Premi «Accetta» sulla TV LG…"
        TvBrand.ANDROID_TV, TvBrand.HISENSE_VIDAA -> "Associazione in corso…"
        else -> "Connessione in corso…"
    }

    private fun pinRequestFor(brand: TvBrand, saved: SavedDevice, pinPairing: PinPairing): PinRequest =
        if (pinPairing.pinIsHex) {
            PinRequest(
                deviceId = saved.id,
                deviceName = saved.name,
                title = "Codice di associazione",
                message = "Inserisci il codice esadecimale di ${pinPairing.pinLength} caratteri mostrato sulla TV.",
                length = pinPairing.pinLength,
                hexOnly = true,
            )
        } else {
            PinRequest(
                deviceId = saved.id,
                deviceName = saved.name,
                title = "PIN di associazione",
                message = "Inserisci il PIN di ${pinPairing.pinLength} cifre mostrato sulla TV Hisense.",
                length = pinPairing.pinLength,
                hexOnly = false,
            )
        }

    private suspend fun onConnected(adapter: TvAdapter, saved: SavedDevice) {
        coroutineContext.ensureActive()
        persistAdapter(adapter, saved)
        val base = repository.find(adapter.id) ?: saved
        val updated = base.copy(paired = true, lastUsedAt = System.currentTimeMillis())
        repository.upsert(updated)
        repository.setLastDeviceId(updated.id)
        discoveredDrafts = discoveredDrafts.filterNot { it.id == updated.id }
        discoveredIds = discoveredIds + updated.id
        refreshDevices(selectedId = updated.id)
        _state.update {
            it.copy(
                selectedDeviceId = updated.id,
                link = LinkState.CONNECTED,
                linkDetail = "Connessa · ${updated.ip}",
                error = null,
                notice = null,
                pinRequest = null,
                isBusy = false,
            )
        }
    }

    private suspend fun adapterFailed(adapter: TvAdapter, saved: SavedDevice, e: TvRemoteException) {
        runCatching { persistAdapter(adapter, saved) }
        runCatching { adapter.disconnect() }
        // L'adattatore resta attivo: con il MAC salvato il tasto POWER può comunque inviare il Wake-on-LAN.
        _state.update {
            it.copy(
                link = LinkState.DISCONNECTED,
                linkDetail = e.message ?: "Non connessa",
                error = e.message ?: "Connessione non riuscita",
                pinRequest = null,
                isBusy = false,
            )
        }
        // TV spenta o non in rete: riprova da solo, senza toccare l'interfaccia, finché non torna raggiungibile.
        if (activeAdapter === adapter && (e.kind == ErrorKind.TV_OFFLINE || e.kind == ErrorKind.TIMEOUT)) {
            scheduleRetry(saved.id, RECONNECT_DELAY_MS)
        }
    }

    /** Riprova il collegamento dopo [delayMs] se la TV è ancora disconnessa. */
    private fun scheduleRetry(deviceId: String, delayMs: Long) {
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(delayMs)
            val now = _state.value
            if (now.selectedDeviceId != deviceId || now.pinRequest != null || now.isBusy) return@launch
            if (now.link != LinkState.DISCONNECTED) return@launch
            selectDevice(deviceId, silent = true)
        }
    }

    private fun fail(message: String) {
        _state.update { it.copy(link = LinkState.DISCONNECTED, linkDetail = message, error = message, isBusy = false) }
    }

    /** Salva su disco i dati aggiornati dall'adattatore (token, client-key, certificato, MAC). */
    private fun persistAdapter(adapter: TvAdapter, fallback: SavedDevice) {
        val exported = adapter.exportState()
        val base = repository.find(adapter.id) ?: discoveredDrafts.firstOrNull { it.id == adapter.id } ?: fallback
        var updated = base
        if (exported != null) {
            updated = base.copy(
                name = exported.name.ifBlank { base.name },
                model = exported.model ?: base.model,
                mac = exported.mac ?: base.mac,
                token = exported.token ?: base.token,
                clientKey = exported.clientKey ?: base.clientKey,
                tlsClientCertPem = exported.tlsClientCertPem ?: base.tlsClientCertPem,
                tlsClientKeyPem = exported.tlsClientKeyPem ?: base.tlsClientKeyPem,
                upnpDescriptionUrl = exported.upnpDescriptionUrl ?: base.upnpDescriptionUrl,
                upnpControlUrl = exported.upnpControlUrl ?: base.upnpControlUrl,
                upnpServiceType = exported.upnpServiceType ?: base.upnpServiceType,
                vidaaClientId = exported.vidaaClientId ?: base.vidaaClientId,
                vidaaAuthProfile = exported.vidaaAuthProfile ?: base.vidaaAuthProfile,
                vidaaClientMac = exported.vidaaClientMac ?: base.vidaaClientMac,
                vidaaAccessToken = exported.vidaaAccessToken ?: base.vidaaAccessToken,
                vidaaRefreshToken = exported.vidaaRefreshToken ?: base.vidaaRefreshToken,
                paired = base.paired || exported.paired,
                lastVolume = exported.lastVolume ?: base.lastVolume,
            )
        }
        repository.upsert(updated)
        discoveredDrafts = discoveredDrafts.filterNot { it.id == updated.id }
        refreshDevices()
    }

    // ------------------------------------------------------------------ pairing con PIN

    fun submitPin(pin: String) {
        val request = _state.value.pinRequest ?: return
        val adapter = activeAdapter ?: return
        val saved = savedFor(request.deviceId) ?: return
        val clean = pin.trim().let { if (request.hexOnly) it.uppercase() else it }
        val valid = clean.length == request.length && clean.all { if (request.hexOnly) it in "0123456789ABCDEF" else it.isDigit() }
        if (!valid) {
            _state.update {
                it.copy(
                    pinRequest = request.copy(
                        error = if (request.hexOnly) "Servono ${request.length} caratteri esadecimali (0-9, A-F)." else "Servono ${request.length} cifre.",
                    )
                )
            }
            return
        }
        scope.launch {
            _state.update { it.copy(isBusy = true, pinRequest = request.copy(error = null)) }
            try {
                adapter.pair(clean)
                persistAdapter(adapter, saved)
                val pinPairing = adapter as? PinPairing
                if (pinPairing != null && pinPairing.awaitingPin) {
                    _state.update {
                        it.copy(isBusy = false, pinRequest = request.copy(error = "Codice non accettato. Controlla il codice e riprova."))
                    }
                    return@launch
                }
                _state.update { it.copy(pinRequest = null, link = LinkState.CONNECTING, linkDetail = "Connessione in corso…") }
                adapter.connect()
                onConnected(adapter, saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TvRemoteException) {
                if (e.kind == ErrorKind.INVALID_PIN) {
                    _state.update { it.copy(isBusy = false, pinRequest = request.copy(error = e.message ?: "Codice errato.")) }
                } else {
                    adapterFailed(adapter, saved, e)
                }
            } catch (e: Exception) {
                adapterFailed(adapter, saved, TvRemoteException(e.message ?: "Errore durante l'associazione", ErrorKind.GENERAL, e))
            }
        }
    }

    fun cancelPin() {
        _state.value.pinRequest ?: return
        _state.update { it.copy(pinRequest = null) }
        connectionJob?.cancel()
        scope.launch {
            val adapter = activeAdapter
            activeAdapter = null
            if (adapter != null) runCatching { adapter.disconnect() }
            _state.update {
                it.copy(
                    link = LinkState.DISCONNECTED,
                    linkDetail = it.selectedDevice?.let { d -> "Non connessa · ${d.ip}" } ?: "Nessuna TV selezionata",
                    isBusy = false,
                    pinRequest = null,
                )
            }
        }
    }

    /**
     * Chiamata quando l'app torna in primo piano: riapre il collegamento.
     * Dopo il background il socket verso la TV può essere scaduto anche se l'app lo crede ancora aperto,
     * quindi si riparte da una sessione pulita (i token salvati evitano un nuovo PIN).
     */
    fun onForeground() {
        if (!started) return
        val now = _state.value
        if (now.pinRequest != null || now.isBusy) return
        if (now.link == LinkState.CONNECTING || now.link == LinkState.PAIRING) return
        if (connectionJob?.isActive == true) return
        val id = now.selectedDeviceId ?: return
        val device = now.selectedDevice ?: return
        if (!device.paired) return
        selectDevice(id)
    }

    /** Il collegamento è caduto mentre l'app era aperta o in background. */
    private fun onAdapterLost(adapter: TvAdapter) {
        if (activeAdapter !== adapter) return
        var lost = false
        _state.update {
            if (it.link != LinkState.CONNECTED) it
            else {
                lost = true
                it.copy(link = LinkState.DISCONNECTED, linkDetail = "Collegamento interrotto", error = null)
            }
        }
        // TV spenta o socket scaduto: riprova in silenzio, così il telecomando torna pronto da solo.
        if (lost) _state.value.selectedDeviceId?.let { scheduleRetry(it, RECONNECT_DELAY_MS) }
    }

    /** Ricollega subito l'adattatore attivo (senza cambiare schermata) e restituisce true se è pronto. */
    private suspend fun reconnectInline(adapter: TvAdapter, saved: SavedDevice): Boolean {
        _state.update {
            it.copy(link = LinkState.CONNECTING, linkDetail = "Riconnessione in corso…", error = null, notice = null, pinRequest = null)
        }
        return try {
            runCatching { adapter.disconnect() }
            adapter.connect()
            onConnected(adapter, saved)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: TvRemoteException) {
            adapterFailed(adapter, saved, e)
            false
        } catch (e: Exception) {
            adapterFailed(adapter, saved, TvRemoteException(e.message ?: "Errore imprevisto", ErrorKind.GENERAL, e))
            false
        }
    }

    /**
     * Garantisce un collegamento attivo prima di un comando. Se il socket è caduto
     * (tipico dopo il ritorno dal background) prova una riconnessione silenziosa.
     */
    private suspend fun readyForCommand(device: TvDevice, adapter: TvAdapter?): Boolean {
        if (adapter == null) return false
        val now = _state.value
        if (adapter.isConnected && now.link == LinkState.CONNECTED) return true
        if (now.pinRequest != null || now.isBusy || connectionJob?.isActive == true) return false
        val saved = savedFor(device.id) ?: return false
        return reconnectInline(adapter, saved)
    }

    // ------------------------------------------------------------------ comandi

    fun send(command: RemoteCommand) {
        scope.launch {
            commandMutex.withLock {
                val now = _state.value
                val device = now.selectedDevice
                val adapter = activeAdapter
                if (device == null) {
                    _state.update { it.copy(error = "Seleziona una TV per usare il telecomando.") }
                    return@withLock
                }
                if (command == RemoteCommand.POWER) {
                    handlePower(device, adapter)
                    return@withLock
                }
                if (adapter == null || !readyForCommand(device, adapter)) {
                    if (_state.value.error == null) {
                        _state.update { it.copy(error = "La TV non è collegata. Seleziona la TV e riprova.") }
                    }
                    return@withLock
                }
                if (!adapter.capabilities.supports(command)) {
                    _state.update { it.copy(error = "${device.name}: ${unsupported(command, device.brand.displayName).message}") }
                    return@withLock
                }
                try {
                    adapter.sendCommand(command)
                } catch (e: TvRemoteException) {
                    commandFailed(adapter, e)
                } catch (e: Exception) {
                    _state.update { it.copy(error = e.message ?: "Invio comando non riuscito.") }
                }
            }
        }
    }

    private suspend fun handlePower(device: TvDevice, adapter: TvAdapter?) {
        val connected = adapter != null && adapter.isConnected && _state.value.link == LinkState.CONNECTED
        if (connected && adapter!!.capabilities.supports(RemoteCommand.POWER)) {
            try {
                adapter.sendCommand(RemoteCommand.POWER)
                return
            } catch (e: TvRemoteException) {
                if (device.wakeOnLanAvailable) {
                    wake(device)
                } else {
                    commandFailed(adapter, e)
                }
                return
            }
        }
        if (device.wakeOnLanAvailable) {
            wake(device)
            return
        }
        _state.update {
            it.copy(error = "TV non collegata e MAC sconosciuto: impossibile inviare il Wake-on-LAN. Accendi la TV o aggiungila con il MAC address.")
        }
    }

    private fun wake(device: TvDevice) {
        try {
            wakeOnLan(device.mac!!, device.ip)
            _state.update {
                it.copy(
                    notice = "Accensione inviata a ${device.name} (${device.mac}). Se non si accende, controlla le impostazioni della TV in «Altro → Accensione da app».",
                    error = null,
                )
            }
        } catch (e: Exception) {
            _state.update { it.copy(error = "Invio Wake-on-LAN non riuscito: ${e.message ?: "errore di rete"}") }
        }
    }

    /** Invia subito il Wake-on-LAN alla TV selezionata (pulsante «Prova accensione»). */
    fun wakeTv() {
        val device = _state.value.selectedDevice
        if (device == null) {
            _state.update { it.copy(error = "Nessuna TV selezionata.") }
            return
        }
        if (!device.wakeOnLanAvailable) {
            _state.update { it.copy(error = "Serve il MAC address della TV: inseriscilo in «Altro → Accensione da app».") }
            return
        }
        wake(device)
    }

    /** Salva a mano il MAC address della TV selezionata (usato per il Wake-on-LAN). */
    fun updateDeviceMac(raw: String?) {
        val device = _state.value.selectedDevice ?: return
        val normalized = MacAddress.normalize(raw)
        if (normalized == null) {
            _state.update { it.copy(error = "MAC address non valido: «${raw ?: ""}». Esempio: AA:BB:CC:DD:EE:FF") }
            return
        }
        val stored = repository.find(device.id)
        if (stored != null) {
            repository.upsert(stored.copy(mac = normalized))
        } else {
            discoveredDrafts = discoveredDrafts.map { if (it.id == device.id) it.copy(mac = normalized) else it }
        }
        refreshDevices(selectedId = device.id)
        _state.update { it.copy(notice = "MAC address salvato: $normalized", error = null) }
    }

    private suspend fun commandFailed(adapter: TvAdapter, e: TvRemoteException) {
        val offlineNow = (e.kind == ErrorKind.TV_OFFLINE || e.kind == ErrorKind.NETWORK || e.kind == ErrorKind.TIMEOUT) && !adapter.isConnected
        _state.update {
            it.copy(
                error = e.message ?: "Comando non riuscito.",
                link = if (offlineNow) LinkState.DISCONNECTED else it.link,
                linkDetail = if (offlineNow) "Non connessa" else it.linkDetail,
            )
        }
    }

    fun sendText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        scope.launch {
            commandMutex.withLock {
                val now = _state.value
                val device = now.selectedDevice ?: return@withLock
                val adapter = activeAdapter
                if (adapter == null || !readyForCommand(device, adapter)) {
                    if (_state.value.error == null) {
                        _state.update { it.copy(error = "La TV non è collegata. Seleziona la TV e riprova.") }
                    }
                    return@withLock
                }
                if (!adapter.capabilities.textInput) {
                    _state.update { it.copy(error = "L'invio di testo non è disponibile su ${device.brand.displayName}.") }
                    return@withLock
                }
                try {
                    adapter.sendText(clean)
                    _state.update { it.copy(notice = "Testo inviato a ${device.name}", error = null) }
                } catch (e: TvRemoteException) {
                    commandFailed(adapter, e)
                } catch (e: Exception) {
                    _state.update { it.copy(error = e.message ?: "Invio testo non riuscito.") }
                }
            }
        }
    }

    /** Apre Netflix, YouTube o DAZN sulla TV collegata. */
    fun launchApp(app: TvApp) {
        scope.launch {
            commandMutex.withLock {
                val now = _state.value
                val device = now.selectedDevice ?: return@withLock
                val adapter = activeAdapter
                if (adapter == null || !readyForCommand(device, adapter)) {
                    if (_state.value.error == null) {
                        _state.update { it.copy(error = "La TV non è collegata. Seleziona la TV e riprova.") }
                    }
                    return@withLock
                }
                if (!adapter.capabilities.supportsApp(app)) {
                    _state.update { it.copy(error = "${app.displayName} non è disponibile su ${device.brand.displayName}.") }
                    return@withLock
                }
                try {
                    adapter.launchApp(app)
                    _state.update { it.copy(notice = "Apro ${app.displayName} su ${device.name}", error = null) }
                } catch (e: TvRemoteException) {
                    commandFailed(adapter, e)
                } catch (e: Exception) {
                    _state.update { it.copy(error = e.message ?: "Apertura app non riuscita.") }
                }
            }
        }
    }

    // ------------------------------------------------------------------ app sul TV

    /** Chiede alla TV l'elenco delle app installate. */
    fun loadTvApps() {
        val now = _state.value
        val device = now.selectedDevice ?: return
        val adapter = activeAdapter ?: return
        if (!adapter.capabilities.appManagement) {
            _state.update { it.copy(tvAppsError = "La gestione app non è supportata su ${device.brand.displayName}.") }
            return
        }
        if (now.tvAppsLoading) return
        scope.launch {
            _state.update { it.copy(tvAppsLoading = true, tvAppsError = null) }
            commandMutex.withLock {
                try {
                    if (!readyForCommand(device, adapter)) {
                        _state.update { it.copy(tvAppsLoading = false, tvAppsError = it.error ?: "La TV non è collegata.") }
                        return@withLock
                    }
                    val apps = adapter.listApps()
                    _state.update { it.copy(tvApps = apps, tvAppsLoading = false, tvAppsError = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TvRemoteException) {
                    _state.update { it.copy(tvAppsLoading = false, tvAppsError = e.message ?: "Elenco app non disponibile.") }
                } catch (e: Exception) {
                    _state.update { it.copy(tvAppsLoading = false, tvAppsError = e.message ?: "Elenco app non disponibile.") }
                }
            }
        }
    }

    /** Apre un'app presa dall'elenco della TV. */
    fun openTvApp(app: TvAppInfo) {
        scope.launch {
            commandMutex.withLock {
                val now = _state.value
                val device = now.selectedDevice ?: return@withLock
                val adapter = activeAdapter ?: return@withLock
                if (!readyForCommand(device, adapter)) {
                    if (_state.value.error == null) {
                        _state.update { it.copy(error = "La TV non è collegata. Seleziona la TV e riprova.") }
                    }
                    return@withLock
                }
                try {
                    adapter.launchAppInfo(app)
                    _state.update { it.copy(notice = "Apro ${app.name} su ${device.name}", error = null) }
                } catch (e: TvRemoteException) {
                    commandFailed(adapter, e)
                } catch (e: Exception) {
                    _state.update { it.copy(error = e.message ?: "Apertura app non riuscita.") }
                }
            }
        }
    }

    /** Tenta di disinstallare un'app dalla TV; il risultato è verificato sull'elenco app. */
    fun uninstallTvApp(app: TvAppInfo) {
        scope.launch {
            commandMutex.withLock {
                val now = _state.value
                val device = now.selectedDevice ?: return@withLock
                val adapter = activeAdapter ?: return@withLock
                if (!adapter.capabilities.appManagement) {
                    _state.update { it.copy(tvAppsError = "La gestione app non è supportata su ${device.brand.displayName}.") }
                    return@withLock
                }
                _state.update { it.copy(tvAppsBusy = true, tvAppsError = null) }
                try {
                    if (!readyForCommand(device, adapter)) {
                        _state.update { it.copy(tvAppsBusy = false, tvAppsError = it.error ?: "La TV non è collegata.") }
                        return@withLock
                    }
                    val removed = adapter.uninstallApp(app)
                    if (removed) {
                        val apps = runCatching { adapter.listApps() }.getOrNull()
                        _state.update { state ->
                            state.copy(
                                tvAppsBusy = false,
                                tvApps = apps ?: state.tvApps.filterNot { a -> a.appId == app.appId },
                                tvAppsError = null,
                                notice = "«${app.name}» disinstallata dalla TV.",
                                error = null,
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                tvAppsBusy = false,
                                tvAppsError = "La TV non ha disinstallato «${app.name}». Probabilmente questo firmware non permette la disinstallazione da remoto.",
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TvRemoteException) {
                    _state.update { it.copy(tvAppsBusy = false, tvAppsError = e.message ?: "Disinstallazione non riuscita.") }
                } catch (e: Exception) {
                    _state.update { it.copy(tvAppsBusy = false, tvAppsError = e.message ?: "Disinstallazione non riuscita.") }
                }
            }
        }
    }

    /** Aggiunge alla home della TV una scorciatoia web (non un'app dello store). */
    fun installWebApp(name: String, url: String) {
        val cleanName = name.trim()
        val cleanUrl = url.trim()
        if (cleanName.isEmpty() || cleanUrl.isEmpty()) {
            _state.update { it.copy(tvAppsError = "Servono un nome e un indirizzo web.") }
            return
        }
        scope.launch {
            commandMutex.withLock {
                val now = _state.value
                val device = now.selectedDevice ?: return@withLock
                val adapter = activeAdapter ?: return@withLock
                if (!adapter.capabilities.appManagement) {
                    _state.update { it.copy(tvAppsError = "La gestione app non è supportata su ${device.brand.displayName}.") }
                    return@withLock
                }
                _state.update { it.copy(tvAppsBusy = true, tvAppsError = null) }
                try {
                    if (!readyForCommand(device, adapter)) {
                        _state.update { it.copy(tvAppsBusy = false, tvAppsError = it.error ?: "La TV non è collegata.") }
                        return@withLock
                    }
                    val added = adapter.installWebApp(cleanName, cleanUrl)
                    val apps = runCatching { adapter.listApps() }.getOrNull()
                    if (added) {
                        _state.update { state ->
                            state.copy(
                                tvAppsBusy = false,
                                tvApps = apps ?: state.tvApps,
                                tvAppsError = null,
                                notice = "App web «$cleanName» aggiunta alla home della TV.",
                                error = null,
                            )
                        }
                    } else {
                        _state.update { state ->
                            state.copy(
                                tvAppsBusy = false,
                                tvApps = apps ?: state.tvApps,
                                tvAppsError = "La TV non ha aggiunto la scorciatoia «$cleanName». Su questo firmware può servire riavviare la TV; se non compare, il firmware non accetta app web esterne.",
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TvRemoteException) {
                    _state.update { it.copy(tvAppsBusy = false, tvAppsError = e.message ?: "Aggiunta app web non riuscita.") }
                } catch (e: Exception) {
                    _state.update { it.copy(tvAppsBusy = false, tvAppsError = e.message ?: "Aggiunta app web non riuscita.") }
                }
            }
        }
    }

    // ------------------------------------------------------------------ spegnimento programmato

    /** Programma lo spegnimento della TV tra [minutes] minuti (comando Power allo scadere). */
    fun setSleepTimer(minutes: Int) {
        if (minutes <= 0) return
        sleepJob?.cancel()
        val endsAt = System.currentTimeMillis() + minutes * 60_000L
        _state.update {
            it.copy(
                sleepTimerEndsAt = endsAt,
                sleepTimerMinutesLeft = minutes,
                notice = "Spegnimento programmato tra $minutes min",
                error = null,
            )
        }
        sleepJob = scope.launch {
            while (true) {
                val remaining = endsAt - System.currentTimeMillis()
                if (remaining <= 0) break
                val left = ((remaining + 59_999) / 60_000).toInt().coerceAtLeast(1)
                _state.update { state ->
                    if (state.sleepTimerEndsAt == endsAt) state.copy(sleepTimerMinutesLeft = left) else state
                }
                delay(minOf(remaining, 15_000L))
            }
            if (_state.value.sleepTimerEndsAt == endsAt) fireSleepTimer()
        }
    }

    fun cancelSleepTimer() {
        val wasActive = _state.value.sleepTimerEndsAt != null
        sleepJob?.cancel()
        sleepJob = null
        _state.update {
            it.copy(
                sleepTimerEndsAt = null,
                sleepTimerMinutesLeft = null,
                notice = if (wasActive) "Spegnimento programmato annullato" else it.notice,
            )
        }
    }

    private suspend fun fireSleepTimer() {
        _state.update {
            it.copy(sleepTimerEndsAt = null, sleepTimerMinutesLeft = null, notice = "Spegnimento programmato: spengo la TV…", error = null)
        }
        commandMutex.withLock {
            val now = _state.value
            val device = now.selectedDevice
            val adapter = activeAdapter
            if (device == null || adapter == null) {
                _state.update { it.copy(error = "Spegnimento programmato non riuscito: nessuna TV selezionata.") }
                return@withLock
            }
            if (!readyForCommand(device, adapter)) {
                if (_state.value.error == null) {
                    _state.update { it.copy(error = "Spegnimento programmato non riuscito: TV non collegata.") }
                }
                return@withLock
            }
            if (!adapter.capabilities.supports(RemoteCommand.POWER)) {
                _state.update { it.copy(error = "Spegnimento non supportato su ${device.brand.displayName}.") }
                return@withLock
            }
            try {
                adapter.sendCommand(RemoteCommand.POWER)
                _state.update { it.copy(notice = "TV spenta (spegnimento programmato).", error = null) }
            } catch (e: TvRemoteException) {
                commandFailed(adapter, e)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Spegnimento programmato non riuscito.") }
            }
        }
    }

    // ------------------------------------------------------------------ azioni UI

    fun forgetDevice(id: String) {
        val wasSelected = _state.value.selectedDeviceId == id
        if (wasSelected) {
            cancelSleepTimer()
            retryJob?.cancel()
            retryJob = null
            connectionJob?.cancel()
            scope.launch {
                val adapter = activeAdapter
                activeAdapter = null
                if (adapter != null) runCatching { adapter.disconnect() }
            }
        }
        repository.remove(id)
        discoveredDrafts = discoveredDrafts.filterNot { it.id == id }
        discoveredIds = discoveredIds - id
        refreshDevices(selectedId = if (wasSelected) null else _state.value.selectedDeviceId)
        if (wasSelected) {
            _state.update {
                it.copy(
                    selectedDeviceId = null,
                    link = LinkState.DISCONNECTED,
                    linkDetail = "Nessuna TV selezionata",
                    pinRequest = null,
                    isBusy = false,
                )
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    private companion object {
        /** Attesa tra due tentativi automatici quando la TV è spenta o non raggiungibile. */
        const val RECONNECT_DELAY_MS = 5_000L
    }
}
