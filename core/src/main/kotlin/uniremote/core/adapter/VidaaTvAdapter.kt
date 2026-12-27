package uniremote.core.adapter

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.model.TvAppInfo
import uniremote.core.model.TvBrand
import uniremote.core.model.TvCapabilities
import uniremote.core.protocol.VidaaProtocol
import uniremote.core.security.Tls
import uniremote.core.store.SavedDevice
import uniremote.core.store.VidaaClientConfig
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hisense VIDAA (RemoteNOW): MQTT su TLS porta 36669.
 * - Associazione: la TV mostra un PIN di 4 cifre; il PIN viene inviato sul topic
 *   `ui_service/<client>/actions/authenticationcode`.
 * - Comandi: stringa chiave (es. `KEY_VOLUMEUP`) sul topic
 *   `/remoteapp/tv/remote_service/<client>/actions/sendkey`.
 * Credenziali e certificato client (mutual TLS) sono configurabili in `vidaa.json`.
 */
class VidaaTvAdapter(initial: SavedDevice, private val config: VidaaClientConfig) : TvAdapter, PinPairing {
    private var saved = initial
    override val id: String get() = saved.id
    override val brand: TvBrand = TvBrand.HISENSE_VIDAA
    override val name: String get() = saved.name
    override val ip: String get() = saved.ip
    override val capabilities: TvCapabilities = TvCapabilities.forBrand(TvBrand.HISENSE_VIDAA)

    @Volatile
    override var isConnected: Boolean = false
        private set

    @Volatile
    override var onConnectionLost: (() -> Unit)? = null

    @Volatile
    override var awaitingPin: Boolean = false
        private set
    override val pinLength: Int = 4
    override val pinIsHex: Boolean = false

    private var client: MqttClient? = null
    @Volatile
    private var clientId: String = ""
    @Volatile
    private var authProfile: String = "legacy"

    private val authRequested = Channel<Unit>(Channel.CONFLATED)
    private val authResults = Channel<VidaaProtocol.PairingResult>(Channel.UNLIMITED)
    private val stateReceived = Channel<Unit>(Channel.CONFLATED)
    private val tokenReceived = Channel<String>(Channel.UNLIMITED)
    private val appListReceived = Channel<List<VidaaProtocol.AppEntry>>(Channel.UNLIMITED)
    private val playing = AtomicBoolean(false)

    override suspend fun connect() = withContext(Dispatchers.IO) {
        if (isConnected) return@withContext
        ensureMqttConnected()
        var sawAuth = false
        for (attempt in 0 until 3) {
            drain(authRequested)
            publishAction("ui_service", "gettvstate", "")
            val event = withTimeoutOrNull(2_000) {
                kotlinx.coroutines.selects.select<Int> {
                    authRequested.onReceive { 1 }
                    stateReceived.onReceive { 2 }
                }
            }
            when (event) {
                2 -> {
                    isConnected = true
                    saved = saved.copy(paired = true)
                    return@withContext
                }
                1 -> {
                    sawAuth = true
                    if (attempt < 2) {
                        // Dopo un pairing riuscito la TV può metterci un attimo a riconoscere il client.
                        Thread.sleep(400)
                        continue
                    }
                }
                else -> {
                    if (sawAuth) continue
                    // Firmware 2024+: `gettvstate` non risponde; il PIN compare solo dopo `vidaa_app_connect`.
                    if (attempt == 0) {
                        publishAction("ui_service", "vidaa_app_connect", VidaaProtocol.appConnectPayload())
                        val second = withTimeoutOrNull(6_000) {
                            kotlinx.coroutines.selects.select<Int> {
                                authRequested.onReceive { 1 }
                                stateReceived.onReceive { 2 }
                            }
                        }
                        if (second == 2) {
                            isConnected = true
                            saved = saved.copy(paired = true)
                            return@withContext
                        }
                        if (second == 1) {
                            throw TvRemoteException(
                                "La TV richiede il PIN di associazione (4 cifre mostrate sullo schermo).",
                                ErrorKind.PAIRING_REQUIRED,
                            )
                        }
                    }
                    // Nessuna risposta: TV spenta, oppure occupata da un altro telecomando.
                    throw TvRemoteException(
                        "La TV Hisense non ha risposto. Controlla che sia accesa e scollega altre app telecomando.",
                        ErrorKind.TIMEOUT,
                    )
                }
            }
        }
        throw TvRemoteException(
            "La TV richiede il PIN di associazione (4 cifre mostrate sullo schermo).",
            ErrorKind.PAIRING_REQUIRED,
        )
    }

    override suspend fun pair(pin: String?) = withContext(Dispatchers.IO) {
        if (pin == null) startPairing() else finishPairing(pin)
    }

    private suspend fun startPairing() {
        ensureMqttConnected()
        drain(authRequested)
        drain(stateReceived)
        drain(authResults)
        publishAction("ui_service", "gettvstate", "")
        var authorized = false
        val event = withTimeoutOrNull(1_500) {
            kotlinx.coroutines.selects.select<Int> {
                authRequested.onReceive { 1 }
                stateReceived.onReceive { 2 }
            }
        }
        if (event == 2) authorized = true
        if (event != 1 && !authorized) {
            // Firmware più recenti: il PIN compare solo dopo `vidaa_app_connect`.
            publishAction("ui_service", "vidaa_app_connect", VidaaProtocol.appConnectPayload())
            val second = withTimeoutOrNull(6_000) {
                kotlinx.coroutines.selects.select<Int> {
                    authRequested.onReceive { 1 }
                    stateReceived.onReceive { 2 }
                }
            }
            if (second == 1) {
                awaitingPin = true
                return
            }
            if (second == 2) authorized = true
        } else if (event == 1) {
            awaitingPin = true
            return
        }
        if (authorized) {
            // Il client id è già riconosciuto dalla TV: nessun PIN necessario.
            awaitingPin = false
            isConnected = true
            saved = saved.copy(paired = true)
            return
        }
        throw TvRemoteException(
            "La TV non ha mostrato il PIN di associazione. Riprova quando la TV è accesa e nessun altro telecomando è collegato.",
            ErrorKind.TIMEOUT,
        )
    }

    private suspend fun finishPairing(pin: String) {
        val clean = pin.trim()
        if (!clean.matches(Regex("\\d{4}"))) throw TvRemoteException("Il PIN della TV ha 4 cifre.", ErrorKind.INVALID_PIN)
        if (!awaitingPin) throw TvRemoteException("Nessuna associazione in corso.", ErrorKind.PAIRING_REQUIRED)
        drain(authResults)
        // Firmware 09.60: il PIN va inviato come stringa (conserva gli zeri iniziali); altri firmware lo vogliono numero.
        val payloads = buildList {
            add(VidaaProtocol.authCodePayload(clean, numeric = false))
            if (!clean.startsWith("0")) add(VidaaProtocol.authCodePayload(clean, numeric = true))
        }
        var result: VidaaProtocol.PairingResult? = null
        for ((index, payload) in payloads.withIndex()) {
            publishAction("ui_service", "authenticationcode", payload)
            result = withTimeoutOrNull(6_000) { authResults.receive() }
                ?: throw TvRemoteException("La TV non ha risposto alla verifica del PIN.", ErrorKind.TIMEOUT)
            if (result.ok) break
            val authNumRejected = result.info?.contains("authNum", ignoreCase = true) == true
            if (!authNumRejected || index == payloads.lastIndex) break
        }
        if (result == null || !result.ok) {
            val msg = if (result?.info?.contains("authNum", ignoreCase = true) == true) {
                "PIN non accettato o scaduto: il codice dura circa 30 secondi. Riprova."
            } else {
                result?.info ?: "PIN non accettato dalla TV. Controlla il codice e riprova."
            }
            throw TvRemoteException(msg, ErrorKind.INVALID_PIN)
        }
        awaitingPin = false
        saved = saved.copy(paired = true)
        if (authProfile != "legacy") {
            // Firmware 2024+: dopo il PIN la TV rilascia accesstoken/refreshtoken. Il collegamento
            // associato usa il token come password e solo allora riceve stato e comandi.
            drain(tokenReceived)
            runCatching { publish(VidaaProtocol.topicGetToken(clientId), VidaaProtocol.tokenRequestPayload()) }
            runCatching { publishAction("ui_service", "authenticationcodeclose", VidaaProtocol.authClosePayload()) }
            val access = withTimeoutOrNull(12_000) { tokenReceived.receive() } ?: saved.vidaaAccessToken
            if (access != null) {
                reconnectWithToken(clientId, access)
                return
            }
        } else {
            runCatching { publishAction("ui_service", "authenticationcodeclose", VidaaProtocol.authClosePayload()) }
        }
    }

    private fun closeCurrentClient() {
        val mqtt = client
        client = null
        if (mqtt != null) {
            runCatching { if (mqtt.isConnected) mqtt.disconnect(500) }
            runCatching { mqtt.close(true) }
        }
    }

    /** Sostituisce la sessione attuale con una nuova autenticata dal token (diritti pieni su stato e comandi). */
    private fun reconnectWithToken(cid: String, accessToken: String) {
        closeCurrentClient()
        val mac = saved.vidaaClientMac ?: VidaaProtocol.stableClientMac(saved.id)
        val identity = loadVidaaIdentity(modern = true)
        val profile = authProfile.takeIf { it in VidaaProtocol.AUTH_PROFILES && it != "legacy" } ?: "modern"
        val clock = fetchTvClock() ?: (System.currentTimeMillis() / 1000)
        val creds = VidaaProtocol.deriveCredentials(mac, clock, profile)
        connectAttempt(profile, cid, creds.username, accessToken, identity, protocolVersion = 4, explicitTopicsOnly = true, mac = mac)
    }

    /** Collega con il token salvato come password. Restituisce false se la TV rifiuta il token (scaduto). */
    private fun connectWithToken(profile: String, mac: String, token: String, identity: uniremote.core.security.ClientIdentity): Boolean {
        val clock = fetchTvClock() ?: (System.currentTimeMillis() / 1000)
        val creds = VidaaProtocol.deriveCredentials(mac, clock, profile)
        return try {
            connectAttempt(profile, creds.clientId, creds.username, token, identity, protocolVersion = 4, explicitTopicsOnly = true, mac = mac)
            true
        } catch (e: TvRemoteException) {
            if (e.kind == ErrorKind.AUTH_FAILED) false else throw e
        }
    }

    /** Usa il refreshtoken come password, chiede un nuovo accesstoken alla TV e si ricollega con quello. */
    private suspend fun refreshAccessToken(profile: String, mac: String, refresh: String, identity: uniremote.core.security.ClientIdentity): Boolean {
        val clock = fetchTvClock() ?: (System.currentTimeMillis() / 1000)
        val creds = VidaaProtocol.deriveCredentials(mac, clock, profile)
        try {
            connectAttempt(profile, creds.clientId, creds.username, refresh, identity, protocolVersion = 4, explicitTopicsOnly = true, mac = mac)
        } catch (e: TvRemoteException) {
            if (e.kind == ErrorKind.AUTH_FAILED) return false else throw e
        }
        drain(tokenReceived)
        runCatching { publish(VidaaProtocol.topicGetToken(clientId), VidaaProtocol.refreshTokenPayload(refresh)) }
        val access = withTimeoutOrNull(6_000) { tokenReceived.receive() }
        if (access == null) {
            closeCurrentClient()
            return false
        }
        reconnectWithToken(clientId, access)
        return true
    }

    private suspend fun ensureMqttConnected() {
        if (client?.isConnected == true) return
        val customConfig = !config.clientCertPemPath.isNullOrBlank() || !config.clientKeyPemPath.isNullOrBlank() ||
            config.username != VidaaProtocol.LEGACY_USERNAME || config.password != VidaaProtocol.LEGACY_PASSWORD ||
            !config.clientId.isNullOrBlank()
        if (customConfig) {
            // Configurazione manuale in vidaa.json: un solo tentativo con i valori indicati.
            val cid = config.clientId?.takeIf { it.isNotBlank() } ?: saved.vidaaClientId?.takeIf { it.isNotBlank() } ?: VidaaProtocol.generateClientId()
            connectAttempt(
                profile = "legacy",
                cid = cid,
                username = config.username,
                password = config.password,
                identity = loadVidaaIdentity(modern = false),
                protocolVersion = config.mqttProtocolVersion,
                explicitTopicsOnly = false,
                mac = "",
            )
            return
        }
        // Automatico: prova i profili dei firmware 2024+ (credenziali dinamiche) e poi il legacy.
        val mac = saved.vidaaClientMac?.takeIf { it.matches(Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$")) }
            ?: VidaaProtocol.stableClientMac(saved.id)
        val clock = fetchTvClock() ?: (System.currentTimeMillis() / 1000)
        val preferred = saved.vidaaAuthProfile?.takeIf { it in VidaaProtocol.AUTH_PROFILES }
        val order = listOfNotNull(preferred) + VidaaProtocol.AUTH_PROFILES.filter { it != preferred }
        var lastError: TvRemoteException? = null
        for (profile in order) {
            val modern = profile != "legacy"
            val identity = try {
                loadVidaaIdentity(modern = modern)
            } catch (e: TvRemoteException) {
                lastError = e
                continue
            }
            try {
                if (modern) {
                    // Associata: il token salvato è la password del collegamento.
                    val access = saved.vidaaAccessToken?.takeIf { it.isNotBlank() }
                    if (access != null && connectWithToken(profile, mac, access, identity)) return
                    // Access token scaduto: rinnovo con il refreshtoken.
                    val refresh = saved.vidaaRefreshToken?.takeIf { it.isNotBlank() }
                    if (refresh != null && refreshAccessToken(profile, mac, refresh, identity)) return
                    if (access != null || refresh != null) {
                        saved = saved.copy(vidaaAccessToken = null, vidaaRefreshToken = null)
                        drain(tokenReceived)
                    }
                    // Non associata (o token non più validi): credenziali dinamiche; la TV chiederà il PIN.
                    val creds = VidaaProtocol.deriveCredentials(mac, clock, profile)
                    connectAttempt(profile, creds.clientId, creds.username, creds.password, identity, protocolVersion = 4, explicitTopicsOnly = true, mac = mac)
                } else {
                    val cid = saved.vidaaClientId?.takeIf { it.isNotBlank() } ?: VidaaProtocol.generateClientId()
                    connectAttempt(profile, cid, VidaaProtocol.LEGACY_USERNAME, VidaaProtocol.LEGACY_PASSWORD, identity, protocolVersion = config.mqttProtocolVersion, explicitTopicsOnly = false, mac = "")
                }
                return
            } catch (e: TvRemoteException) {
                lastError = e
                // TV spenta o irraggiungibile: inutile provare altri profili.
                if (e.kind == ErrorKind.TV_OFFLINE || e.kind == ErrorKind.TIMEOUT) throw e
            }
        }
        throw lastError ?: TvRemoteException("Connessione MQTT alla TV non riuscita.", ErrorKind.TV_OFFLINE)
    }

    private fun connectAttempt(
        profile: String,
        cid: String,
        username: String,
        password: String,
        identity: uniremote.core.security.ClientIdentity?,
        protocolVersion: Int,
        explicitTopicsOnly: Boolean,
        mac: String,
    ) {
        val scheme = if (config.useTls) "ssl" else "tcp"
        val serverUri = "$scheme://$ip:${VidaaProtocol.PORT}"
        val mqtt = try {
            MqttClient(serverUri, cid, MemoryPersistence())
        } catch (e: Exception) {
            throw TvRemoteException("Client id MQTT non valido: ${e.message}", ErrorKind.GENERAL, e)
        }
        val options = MqttConnectOptions().apply {
            isCleanSession = true
            userName = username
            this.password = password.toCharArray()
            connectionTimeout = 5
            keepAliveInterval = config.keepAliveSeconds.coerceAtLeast(10)
            isAutomaticReconnect = false
            mqttVersion = if (protocolVersion == 4) MqttConnectOptions.MQTT_VERSION_3_1_1 else MqttConnectOptions.MQTT_VERSION_3_1
            if (config.useTls) {
                socketFactory = Tls.sslContextForIp(ip, identity).socketFactory
            }
        }
        mqtt.setCallback(object : MqttCallback {
            override fun connectionLost(cause: Throwable?) {
                if (this@VidaaTvAdapter.client !== mqtt) return
                val wasConnected = isConnected
                isConnected = false
                if (wasConnected) onConnectionLost?.invoke()
            }

            override fun messageArrived(topic: String?, message: MqttMessage?) {
                if (topic == null) return
                val payload = String(message?.payload ?: ByteArray(0), Charsets.UTF_8)
                handleMessage(topic, payload)
            }

            override fun deliveryComplete(token: IMqttDeliveryToken?) {}
        })
        try {
            mqtt.connect(options)
        } catch (e: Exception) {
            runCatching { mqtt.disconnectForcibly(0, 500) }
            runCatching { mqtt.close(true) }
            throw mapConnectError(e)
        }
        client = mqtt
        clientId = cid
        authProfile = profile
        saved = saved.copy(
            vidaaClientId = if (profile == "legacy") cid else saved.vidaaClientId,
            vidaaAuthProfile = profile,
            vidaaClientMac = mac.takeIf { it.isNotBlank() } ?: saved.vidaaClientMac,
        )
        subscribeTopics(mqtt, explicitTopicsOnly)
    }

    /** Legge l'orologio della TV dall'header HTTP `Date` della descrizione UPnP (porte 18400 / 38400). */
    private fun fetchTvClock(): Long? {
        val http = okhttp3.OkHttpClient.Builder()
            .connectTimeout(2, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(2, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        for (port in listOf(18400, 38400)) {
            try {
                val request = okhttp3.Request.Builder().url(VidaaProtocol.rendererDescriptionUrl(ip, port)).get().build()
                http.newCall(request).execute().use { response ->
                    val date = response.header("Date") ?: return@use
                    VidaaProtocol.parseHttpDateSeconds(date)?.let { return it }
                }
            } catch (_: Exception) {
                // porta non disponibile: si prova la successiva
            }
        }
        return null
    }

    private fun loadVidaaIdentity(modern: Boolean = false): uniremote.core.security.ClientIdentity {
        val certPath = config.clientCertPemPath?.takeIf { it.isNotBlank() }
        val keyPath = config.clientKeyPemPath?.takeIf { it.isNotBlank() }
        if (certPath != null || keyPath != null) {
            if (certPath == null || keyPath == null) {
                throw TvRemoteException("vidaa.json: indicare sia clientCertPemPath sia clientKeyPemPath.", ErrorKind.GENERAL)
            }
            return try {
                Tls.loadClientIdentity(certPath, keyPath)
            } catch (e: Exception) {
                throw TvRemoteException("Certificato client VIDAA non caricabile: ${e.message}", ErrorKind.GENERAL, e)
            }
        }
        // Nessun certificato configurato: identità dell'app VIDAA Smart TV (2024+) o RemoteNOW (firmware precedenti).
        val certPem = if (modern) uniremote.core.security.VidaaDefaults.modernClientCertPem else uniremote.core.security.VidaaDefaults.clientCertPem
        val keyPem = if (modern) uniremote.core.security.VidaaDefaults.modernClientKeyPem else uniremote.core.security.VidaaDefaults.clientKeyPem
        return try {
            uniremote.core.security.ClientIdentity(
                Tls.parseCertificate(certPem),
                Tls.parsePrivateKey(keyPem),
                certPem,
                keyPem,
            )
        } catch (e: Exception) {
            throw TvRemoteException("Certificato client VIDAA predefinito non caricabile: ${e.message}", ErrorKind.GENERAL, e)
        }
    }

    private fun subscribeTopics(mqtt: MqttClient, explicitOnly: Boolean = false) {
        if (!explicitOnly) {
            val wildcardOk = runCatching {
                mqtt.subscribe(VidaaProtocol.wildcardTopics(clientId).toTypedArray(), IntArray(2) { 0 })
            }.isSuccess
            if (wildcardOk) return
        }
        // Alcuni firmware rifiutano i wildcard: sottoscrizione esplicita, ignorando i topic negati.
        for (topic in VidaaProtocol.explicitTopics(clientId)) {
            runCatching { mqtt.subscribe(topic, 0) }
        }
    }

    private fun handleMessage(topic: String, payload: String) {
        val leaf = topic.trimEnd('/').substringAfterLast('/')
        when {
            leaf == "authentication" -> authRequested.trySend(Unit)
            leaf == "authenticationcode" -> {
                VidaaProtocol.parseAuthResult(topic, payload)?.let { authResults.trySend(it) }
            }
            leaf == "authenticationcodetoast" -> authResults.trySend(
                VidaaProtocol.PairingResult(false, "La TV è occupata da un altro telecomando: chiudilo e riprova."),
            )
            leaf == "tokenissuance" -> {
                VidaaProtocol.parseTokenPair(payload)?.let { (access, refresh) ->
                    saved = saved.copy(vidaaAccessToken = access, vidaaRefreshToken = refresh ?: saved.vidaaRefreshToken)
                    tokenReceived.trySend(access)
                }
            }
            leaf == "gettoken" -> {
                VidaaProtocol.parseToken(payload)?.let { token -> saved = saved.copy(token = token) }
            }
            // Client già autorizzato: la TV risponde a `vidaa_app_connect` con connect_result 1 (nessun PIN).
            leaf == "vidaa_app_connect" -> stateReceived.trySend(Unit)
            leaf == "state" || leaf == "gettvstate" -> stateReceived.trySend(Unit)
            leaf == "applist" -> {
                val apps = VidaaProtocol.parseAppList(payload)
                if (apps.isNotEmpty()) appListReceived.trySend(apps)
            }
        }
    }

    private fun publish(topic: String, payload: String) {
        val mqtt = client ?: throw offline(saved.name)
        if (!mqtt.isConnected) throw TvRemoteException("Collegamento MQTT con ${saved.name} interrotto.", ErrorKind.TV_OFFLINE)
        val message = MqttMessage(payload.toByteArray(Charsets.UTF_8)).apply {
            qos = 0
            isRetained = false
        }
        try {
            mqtt.publish(topic, message)
        } catch (e: MqttException) {
            throw TvRemoteException("Invio MQTT non riuscito: ${e.message ?: "errore"}", ErrorKind.TV_OFFLINE, e)
        }
    }

    private fun publishAction(service: String, action: String, payload: String) {
        publish(VidaaProtocol.topicAction(service, clientId, action), payload)
    }

    override suspend fun sendCommand(command: RemoteCommand) = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        val key = VidaaProtocol.keyFor(command, playing.get()) ?: throw unsupported(command, "Hisense VIDAA")
        publish(VidaaProtocol.topicSendKey(clientId), key)
        if (command == RemoteCommand.PLAY_PAUSE) playing.set(!playing.get())
    }

    /**
     * Scrive nel campo di testo selezionato sulla TV (tastiera a schermo aperta) con un token
     * `Lit_<carattere>` per battuta, come l'app ufficiale. La pausa evita che la TV perda caratteri.
     */
    override suspend fun sendText(text: String) = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        val tokens = VidaaProtocol.textTokens(text)
        val topic = VidaaProtocol.topicInput(clientId)
        for ((index, token) in tokens.withIndex()) {
            publish(topic, token)
            if (index != tokens.lastIndex) delay(KEYSTROKE_DELAY_MS)
        }
    }

    /**
     * Apre Netflix, YouTube o DAZN. Chiede prima l'elenco app alla TV per usare i campi
     * esatti dell'app installata (appId/url/storeType); se non risponde usa i valori noti.
     */
    override suspend fun launchApp(app: TvApp) = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        drain(appListReceived)
        runCatching { publish(VidaaProtocol.topicAppList(clientId), "") }
        val apps = withTimeoutOrNull(APP_LIST_TIMEOUT_MS) { appListReceived.receive() } ?: emptyList()
        publish(VidaaProtocol.topicLaunchApp(clientId), VidaaProtocol.launchAppPayload(app, apps))
    }

    /** Elenco app installate sulla TV. */
    override suspend fun listApps(): List<TvAppInfo> = withContext(Dispatchers.IO) {
        val entries = fetchApps(APP_LIST_LOAD_TIMEOUT_MS)
            ?: throw TvRemoteException("La TV non ha inviato l'elenco app. Riprova.", ErrorKind.TIMEOUT)
        toTvApps(entries)
    }

    /** Apre un'app presa dall'elenco della TV, con i suoi campi esatti. */
    override suspend fun launchAppInfo(app: TvAppInfo) = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        publish(VidaaProtocol.topicLaunchApp(clientId), VidaaProtocol.launchAppPayload(app))
    }

    /**
     * Tenta la disinstallazione con l'azione `uninstallapp` dell'app ufficiale. Il firmware può
     * ignorarla: il risultato si verifica rileggendo l'elenco app. Prova prima con tutti i campi
     * dell'app, poi con il solo appId.
     */
    override suspend fun uninstallApp(app: TvAppInfo): Boolean = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        val attempts = listOf(VidaaProtocol.uninstallPayload(app), VidaaProtocol.uninstallIdPayload(app.appId))
        for (payload in attempts) {
            runCatching { publish(VidaaProtocol.topicUninstallApp(clientId), payload) }
            delay(1_200)
            val after = fetchApps(APP_LIST_LOAD_TIMEOUT_MS) ?: continue
            if (after.none { it.appId?.trim() == app.appId }) return@withContext true
        }
        false
    }

    /**
     * Aggiunge alla home della TV una scorciatoia web (`uievent` -> `app_install`, StoreType 99).
     * La TV può impiegare qualche secondo ad aggiungerla: si ricontrolla l'elenco app.
     */
    override suspend fun installWebApp(name: String, url: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConnected) throw offline(saved.name)
        val cleanName = name.trim()
        val cleanUrl = url.trim().let {
            if (it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)) it else "https://$it"
        }
        val id = VidaaProtocol.webAppTileId(cleanUrl)
        publish(VidaaProtocol.topicUiEvent(clientId), VidaaProtocol.webAppInstallPayload(cleanName, id, cleanUrl))
        for (attempt in 0 until 4) {
            delay(if (attempt == 0) 2_000L else 1_500L)
            val list = fetchApps(APP_LIST_LOAD_TIMEOUT_MS) ?: continue
            val added = list.any {
                it.appId?.trim() == id ||
                    (it.url?.trim() == cleanUrl && it.name?.trim()?.equals(cleanName, ignoreCase = true) == true)
            }
            if (added) return@withContext true
        }
        false
    }

    /** Chiede l'elenco app alla TV; null se non risponde entro il tempo indicato. */
    private suspend fun fetchApps(timeoutMs: Long): List<VidaaProtocol.AppEntry>? {
        if (!isConnected) throw offline(saved.name)
        drain(appListReceived)
        runCatching { publish(VidaaProtocol.topicAppList(clientId), "") }
        return withTimeoutOrNull(timeoutMs) { appListReceived.receive() }
    }

    private fun toTvApps(entries: List<VidaaProtocol.AppEntry>): List<TvAppInfo> = entries
        .mapNotNull { entry ->
            val id = entry.appId?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = entry.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            TvAppInfo(id, name, entry.url, entry.urlType, entry.storeType, entry.removable)
        }
        .distinctBy { it.appId }
        .sortedBy { it.name.lowercase() }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        if (awaitingPin) runCatching { publishAction("ui_service", "authenticationcodeclose", VidaaProtocol.authClosePayload()) }
        awaitingPin = false
        isConnected = false
        val mqtt = client
        client = null
        if (mqtt != null) {
            runCatching { if (mqtt.isConnected) mqtt.disconnect(500) }
            runCatching { mqtt.close(true) }
        }
    }

    override fun exportState(): SavedDevice = saved.copy(vidaaClientId = clientId.takeIf { it.isNotBlank() } ?: saved.vidaaClientId)

    private fun drain(channel: Channel<*>) {
        while (channel.tryReceive().isSuccess) {
            // svuota i segnali rimasti da tentativi precedenti
        }
    }

    private fun mapConnectError(e: Exception): TvRemoteException {
        val cause = e.cause ?: e
        if (cause is javax.net.ssl.SSLException || e.cause is javax.net.ssl.SSLException) {
            return TvRemoteException(
                "Handshake TLS rifiutato dalla TV. Controlla che la TV sia accesa e raggiungibile; se il problema resta indica certificato e chiave con clientCertPemPath e clientKeyPemPath in vidaa.json (vedi README).",
                ErrorKind.AUTH_FAILED,
                e,
            )
        }
        if (e is MqttException) {
            val reason = e.reasonCode
            if (reason == 4 || reason == 5) {
                return TvRemoteException(
                    "La TV ha rifiutato le credenziali MQTT (codice $reason). Controlla che la TV sia accesa, che data e ora della TV siano corrette e che nessun'altra app telecomando sia collegata, poi riprova.",
                    ErrorKind.AUTH_FAILED,
                    e,
                )
            }
            return TvRemoteException(
                "Impossibile raggiungere la TV su $ip: è spenta o non è collegata alla rete Wi-Fi. Accendila: il collegamento riparte da solo.",
                ErrorKind.TV_OFFLINE,
                e,
            )
        }
        return TvRemoteException(
            "Impossibile raggiungere la TV su $ip: è spenta o non è collegata alla rete Wi-Fi. Accendila: il collegamento riparte da solo.",
            ErrorKind.TV_OFFLINE,
            e,
        )
    }

    private companion object {
        /** Pausa tra due caratteri: l'app ufficiale usa ~200 ms per non far perdere tasti alla TV. */
        const val KEYSTROKE_DELAY_MS = 180L

        /** Attesa massima dell'elenco app prima di usare i valori predefiniti. */
        const val APP_LIST_TIMEOUT_MS = 1_500L

        /** Attesa dell'elenco app per il pannello «App sul TV». */
        const val APP_LIST_LOAD_TIMEOUT_MS = 3_000L
    }
}
