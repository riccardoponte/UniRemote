# UniRemote

Telecomando universale Wi-Fi minimalista per Smart TV sulla rete locale.
Kotlin + Gradle (Kotlin DSL, Version Catalog) + Compose Multiplatform: un solo codice UI per **Android** e **desktop** (Windows, macOS, Linux). Nessuna dipendenza da Flutter.

[Read in English](README.en.md)

## Moduli

| Modulo | Tipo | Contenuto |
|---|---|---|
| `:core` | Kotlin JVM | Modelli, `RemoteCommand`, `TvAdapter`, discovery (SSDP, mDNS/JmDNS, probe porte), parser SSDP/XML UPnP, serializzatori dei protocolli, TLS pinnato per IP, Wake-on-LAN, persistenza JSON, `RemoteController` (StateFlow) |
| `:shared-ui` | Compose Multiplatform (Android + Desktop) | Tema scuro monocromatico, schermata telecomando, D-pad, volume/canali, riga rapida, app rapide (Netflix, YouTube, DAZN), timer di spegnimento, dialoghi (TV, IP manuale, testo, PIN, timer) |
| `:androidApp` | App Android | `ComponentActivity`, permessi, `WifiManager.MulticastLock` solo durante la discovery, Wi-Fi lock mentre è collegata, APK release |
| `:desktopApp` | App desktop JVM | `Window` 360×720 ridimensionabile, scorciatoie da tastiera, packaging nativo |

Versioni (in `gradle/libs.versions.toml`): Kotlin 2.2.20, Android Gradle Plugin 8.13.0, Compose Multiplatform 1.9.0, Gradle 8.14.3, OkHttp 4.12.0, JmDNS 3.5.12, Paho MQTT 1.2.5, BouncyCastle 1.83, kotlinx-coroutines 1.10.2, kotlinx-serialization 1.9.0.

## Requisiti

- JDK 17 o superiore (provato con JDK 21).
- Android SDK con platform **API 36** e build-tools **36.0.0**. Indicare il percorso in `local.properties` (`sdk.dir=...`, con slash `/` anche su Windows) oppure nella variabile `ANDROID_HOME`.
- Connessione a Internet al primo build (Gradle scarica le dipendenze).
- Per il pacchetto MSI su Windows serve **WiX Toolset 3.x** nel PATH; senza WiX usare `createDistributable` (cartella app avviabile).

## Apertura in Android Studio

1. `File > Open` e selezionare la cartella radice (quella con `settings.gradle.kts`).
2. Attendere il Gradle Sync (JDK 17+ impostato in `Settings > Build Tools > Gradle`).
3. La configurazione di avvio `androidApp` installa l'app su dispositivo/emulatore.
4. Per il desktop: `./gradlew :desktopApp:run` oppure `Run` sulla configurazione creata da `desktopApp` (main class `uniremote.desktop.MainKt`).

## Comandi Gradle

```bash
# Test unitari di :core (parsing SSDP/UPnP, payload, persistenza, TLS)
./gradlew :core:test

# APK Android (release). Senza keystore viene firmato con la chiave di debug.
./gradlew :androidApp:assembleRelease
./gradlew :androidApp:assembleDebug        # variante debug (applicationId com.uniremote.app.debug)

# Desktop: avvio, cartella app e pacchetto per il sistema corrente
./gradlew :desktopApp:run
./gradlew :desktopApp:createDistributable
./gradlew :desktopApp:packageDistributionForCurrentOS   # Msi su Windows (serve WiX), Dmg su macOS, Deb su Linux
```

Su Windows usare `gradlew.bat` al posto di `./gradlew`.

### File generati

| Build | Percorso |
|---|---|
| APK release | `androidApp/build/outputs/apk/release/androidApp-release.apk` |
| APK debug | `androidApp/build/outputs/apk/debug/androidApp-debug.apk` |
| App desktop (cartella avviabile) | `desktopApp/build/compose/binaries/main/app/UniRemote/UniRemote.exe` (Windows), `.../UniRemote.app` (macOS), `.../UniRemote/bin/UniRemote` (Linux) |
| Installer | `desktopApp/build/compose/binaries/main/msi/` (Msi), `dmg/`, `deb/` |

### Firma della release Android

Senza configurazione la release usa la chiave di debug (installabile, non pubblicabile). Per firmarla davvero creare un keystore:

```bash
keytool -genkeypair -v -keystore uniremote-release.jks -alias uniremote -keyalg RSA -keysize 2048 -validity 10000
```

e creare `keystore.properties` nella radice (è in `.gitignore`, non va committato):

```properties
storeFile=uniremote-release.jks
storePassword=...
keyAlias=uniremote
keyPassword=...
```

In alternativa variabili d'ambiente: `UNIREMOTE_KEYSTORE_FILE`, `UNIREMOTE_KEYSTORE_PASSWORD`, `UNIREMOTE_KEY_ALIAS`, `UNIREMOTE_KEY_PASSWORD`. `:androidApp:assembleRelease` usa il keystore automaticamente.

## Dati locali

- **Android**: `/data/data/com.uniremote.app/files/uniremote/devices.json` e `vidaa.json`.
- **Windows**: `%APPDATA%\UniRemote\devices.json` e `vidaa.json`.
- **macOS**: `~/Library/Application Support/UniRemote/`.
- **Linux**: `~/.local/share/uniremote/`.

`devices.json` contiene TV abbinate, token/client-key, certificato e chiave client Android TV, MAC address, dati UPnP e ultima TV usata.

## Scorciatoie da tastiera (desktop)

| Tasto | Comando |
|---|---|
| Frecce | Su / Giù / Sinistra / Destra |
| Invio | OK |
| Esc, Backspace | Back |
| `+` / `-` | Volume su / giù |
| `M` | Mute |
| Spazio | Play/Pausa |
| `H` / `P` | Home / Power |

Con il dialogo PIN aperto: `Esc` annulla. Con il dialogo testo aperto le scorciatoie sono sospese.

## App rapide, spegnimento programmato e riconnessione

- **App rapide**: sotto la riga rapida ci sono i pulsanti **Netflix**, **YouTube**, **DAZN**. Sono attivi solo se la TV collegata li supporta:
  - Hisense VIDAA: `applist` per leggere i dati dell'app installata, poi `launchapp` con `appId`, `name`, `url`, `urlType`, `storeType`; se l'elenco non risponde usa i valori noti (`netflix`, `youtube`, `dazn`).
  - Samsung: `ms.channel.emit` con evento `ed.apps.launch` e app id Tizen (Netflix `3201907018807`, YouTube `111299001912`, DAZN `3201806016390`).
  - LG: `ssap://system.launcher/launch` con id `netflix`, `youtube.leanback.v4`, `dazn`.
  - Roku: `POST /launch/12` (Netflix), `/launch/837` (YouTube), `/launch/158987` (DAZN).
  - Android TV e DLNA: pulsanti disattivati.
- **Spegnimento programmato**: pulsante nel pannello «Altro», con preset 15/30/45/60/90/120 minuti. Allo scadere l'app invia il comando Power alla TV; mostra i minuti rimanenti e si annulla dal dialogo (o cambiando TV). Su Android funziona anche con l'app in background finché il processo resta attivo (Wi-Fi lock e CPU attiva durante il timer); se si chiude forzatamente l'app, il timer si annulla.
- **Riconnessione automatica**: quando l'app viene chiusa il socket verso la TV viene chiuso in modo pulito (libera l'unico slot telecomando, soprattutto su Hisense VIDAA); al ritorno in primo piano l'app riapre il collegamento e, se un comando parte con il collegamento caduto, prova prima a ricollegarsi. Se la TV è spenta o non in rete l'app riprova da sola ogni 5 secondi e si ricollega appena torna raggiungibile. Su Android il Wi-Fi resta attivo mentre la TV è collegata.
- **App sul TV** (pannello «Altro», solo Hisense VIDAA): elenco delle app installate lette dalla TV (`applist`), con **Apri** (`launchapp`) e **Disinstalla** per le app rimovibili. La disinstallazione usa l'azione `uninstallapp` dell'app ufficiale (prima con tutti i campi dell'app, poi col solo `appId`) e verifica sull'elenco se l'app è sparita: se il firmware la ignora, l'app lo dice. La sezione **Aggiungi app web** crea sulla home della TV una scorciatoia a un sito (`uievent` → `app_install`, `StoreType` 99): non è un'app dello store. VIDAA non è Android e non permette di installare APK né app dello store da altri dispositivi: per quelle serve l'App Store sulla TV.

## Discovery

- **SSDP**: `M-SEARCH` UDP a `239.255.255.250:1900` con `ST` `ssdp:all`, `roku:ecp`, `urn:schemas-upnp-org:device:MediaRenderer:1`; parsing di `LOCATION`, `ST`, `USN`, `SERVER`; download e parsing dell'XML di descrizione UPnP.
- **mDNS** (JmDNS): `_androidtvremote2._tcp.local.`, `_googlecast._tcp.local.`, `_airplay._tcp.local.`, `_amzn-wplay._tcp.local.`.
- **Probe porte**: 8002 (Samsung), 3000/3001 (LG), 6466/6467 (Android TV), 36669 (VIDAA), 8060 (Roku, con `/query/device-info`); se nessun protocollo primario risponde ma c'è `RenderingControl` UPnP si usa il fallback DLNA.
- **Inserimento manuale**: IP + MAC opzionale + tipo TV opzionale (Automatico, Samsung, LG, Android TV, Hisense, Roku). Con tipo forzato la TV si aggiunge anche se in standby.
- Deduplica per IP/identificativo univoco (UDN, seriale Roku, MAC). Su Android il `MulticastLock` è acquisito prima di SSDP/mDNS e rilasciato sempre in `finally`.

## Pairing per marca

### Samsung (Tizen 2016+) — WebSocket 8002
1. Selezionare la TV: parte `wss://<ip>:8002/api/v2/channels/samsung.remote.control?name=<base64>`.
2. Sulla TV compare la richiesta di consentire il dispositivo: premere **Consenti**.
3. La TV invia il `token` (evento `ms.channel.connect`): viene salvato e riusato. Comandi: `ms.remote.control` con `KEY_*` (`KEY_VOLUP`, `KEY_MUTE`, `KEY_ENTER`, `KEY_RETURN`, `KEY_HOME`, `KEY_POWER`…). Testo: `SendInputString` in Base64. App: `ed.apps.launch`.
4. Se il token non è più valido l'app riprova senza token e la TV mostra di nuovo la richiesta.

### LG (webOS) — WebSocket 3000/3001
1. Selezionare la TV: invio di `register` (`pairingType: PROMPT`) sulla 3000, fallback 3001.
2. Sulla TV premere **Accetta**: la TV restituisce la `client-key`, salvata e riusata.
3. Volume, mute, canali, play/pausa, stop, rew/ff, power (`ssap://system/turnOff`), impostazioni e testo (`ssap://com.webos.service.ime/insertText`) via SSAP; Source scorre gli ingressi di `getExternalInputList`/`switchInput`.
4. D-pad, OK, Back, Home, Menu passano dal socket secondario di `ssap://com.webos.service.networkinput/getPointerInputSocket`. App: `ssap://system.launcher/launch` con l'id dell'app.

### Android TV / Google TV (Sony, TCL, Philips, Hisense Android, Chromecast Google TV) — Remote v2
1. Alla prima associazione l'app genera una coppia RSA 2048 autofirmata (salvata in `devices.json`).
2. TLS su porta **6467**: `PairingRequest` → `PairingOption` (HEXADECIMAL, 6 simboli) → `PairingConfiguration` → la TV mostra un **codice esadecimale di 6 caratteri**.
3. Inserire il codice nel dialogo. Il client calcola `SHA-256(modulus+esponente client ‖ modulus+esponente server ‖ PIN[2..5])`, verifica in locale il prefisso e invia `PairingSecret`; la TV risponde `PairingSecretAck`. Un codice errato viene rifiutato in locale senza chiudere la sessione.
4. Comandi: TLS su **6466** con lo stesso certificato client, `RemoteConfigure` (bitmask PING|KEY|IME|POWER|VOLUME|APP_LINK), risposta ai `RemotePingRequest`, `RemoteKeyInject` con i keycode Android (HOME 3, BACK 4, D-pad 19–23, VOLUME 24/25, POWER 26, MEDIA 85/86/89/90, MUTE 91, CHANNEL 166/167, SETTINGS 176, TV_INPUT 178). Testo: `RemoteImeBatchEdit`.
5. Il MAC per il Wake-on-LAN viene letto dal subject del certificato della TV (`…/Nome/MAC`). Se la TV ha dimenticato il telecomando, rimuovere l'associazione e ripetere il pairing.

### Hisense (VIDAA) — MQTT TLS 36669
1. Connessione MQTT (default 3.1 `MQIsdp`) su `ssl://<ip>:36669`, sottoscrizione `/remoteapp/mobile/broadcast/#` e `/remoteapp/mobile/<client>/#` (se i wildcard sono rifiutati si sottoscrivono i topic espliciti).
2. Avvio associazione: `gettvstate`, poi `vidaa_app_connect`; la TV mostra un **PIN di 4 cifre**.
3. Il PIN viene inviato come `{"authNum":"1234"}` sul topic `…/ui_service/<client>/actions/authenticationcode`; la TV risponde `result: 1`. Dopo il pairing il client viene riconosciuto dal suo client id (`<mac>$normal`).
4. Tasti: stringa chiave (`KEY_POWER`, `KEY_VOLUMEUP`, `KEY_VOLUMEDOWN`, `KEY_MUTE`, `KEY_CHANNELUP`, `KEY_CHANNELDOWN`, `KEY_OK`, `KEY_RETURNS` = back, `KEY_HOME`, `KEY_INPUT`, `KEY_PLAY`/`KEY_PAUSE`, `KEY_STOP`, `KEY_BACKS`, `KEY_FORWARDS`) pubblicata su `/remoteapp/tv/remote_service/<client>/actions/sendkey`. Testo: per ogni carattere viene pubblicato `Lit_<carattere>` (`Lit_SPACE` per lo spazio, `Lit_BACKSPACE` per cancellare) su `/remoteapp/tv/remote_service/<client>/actions/input`, con una pausa di 180 ms tra i caratteri; il testo va in un campo di testo già selezionato sulla TV (tastiera a schermo visibile).
5. **App**: la TV riceve `applist`, risponde su `/remoteapp/mobile/<client>/ui_service/data/applist`, poi l'app pubblica `launchapp` con i campi dell'app trovata (`appId`, `name`, `url`, `urlType`, `storeType`).
6. **Connessione automatica**: l'app prova in ordine i profili usati dai firmware VIDAA: `modern` e `middle` (credenziali dinamiche derivate dall'orologio della TV letto dall'header HTTP `Date` della descrizione UPnP, porte 18400/38400), `remotenow` e infine `legacy` (credenziali statiche). Per i profili dinamici usa il certificato client dell'app «VIDAA Smart TV» (`CN=VidaaAppAndroidV01`, estratto da `res/raw/client_mobile_android.p12` dell'APK ufficiale `com.universal.remote.multi`), per `legacy` il certificato RemoteNOW (`CN=remoteclientmobile`). Client id e username seguono il formato esatto dell'app ufficiale (`<mac>$his$<6 caratteri>_vidaacommon_001` e `his$<valore>`). Se `gettvstate` non risponde (firmware 09.60), l'app usa `vidaa_app_connect` per far comparire il PIN; la risposta `vidaa_app_connect` con `connect_result: 1` indica un client già autorizzato (nessun PIN). Dopo il PIN la TV rilascia `accesstoken` e `refreshtoken` (topic `tokenissuance`): il collegamento associato usa il token come password, lo rinnova con `gettoken` e lo salva in `devices.json`. Il PIN viene inviato come stringa, così gli zeri iniziali non si perdono. Il profilo che funziona viene salvato nella TV. Entrambi i certificati sono inclusi nell'app e presentati solo verso l'IP della TV. Per usare un certificato diverso creare `vidaa.json` nella cartella dati:
   ```json
   {
     "useTls": true,
     "username": "hisenseservice",
     "password": "multimqttservice",
     "clientId": null,
     "clientCertPemPath": "C:/percorso/cert_client.pem",
     "clientKeyPemPath": "C:/percorso/key_client.pem",
     "mqttProtocolVersion": 3,
     "keepAliveSeconds": 30
   }
   ```
   Se si impostano `clientCertPemPath`/`clientKeyPemPath` o si cambiano username/password/clientId, l'app usa solo quei valori (un tentativo, nessun profilo automatico).

### Roku (ECP) — HTTP 8060
1. Sulla TV: `Impostazioni > Sistema > Avanzate > Controllo tramite app mobile > Accesso alla rete: Abilitato` (i nomi possono variare).
2. Inserire l'IP o attendere la scansione. Comandi: `POST /keypress/VolumeUp`, `VolumeDown`, `VolumeMute`, `Home`, `Back`, `Select`, `Up/Down/Left/Right`, `ChannelUp/Down`, `Play`, `Rev`, `Fwd`, `Power`. Testo: `Lit_<carattere>` per ogni carattere. App: `POST /launch/<canale>` (Netflix 12, YouTube 837, DAZN 158987).
3. Nome, modello, seriale e MAC (`wifi-mac`) vengono letti da `GET /query/device-info` e salvati.

### DLNA / UPnP RenderingControl (fallback universale)
- Dalla descrizione UPnP si ricava `serviceType` e `controlURL` di `RenderingControl`; azioni SOAP `GetVolume`, `SetVolume`, `GetMute`, `SetMute` (canale `Master`, step volume 5).
- Gestisce **solo volume e mute**. Viene proposto solo se nessun protocollo primario risponde sulla TV.

### Wake-on-LAN
- Tasto **Power** con TV non collegata (o comando power fallito): magic packet (6×`0xFF` + 16×MAC) via UDP broadcast `255.255.255.255` e broadcast della rete /24 della TV (es. `192.168.1.255`), porte 9 e 7, ripetuto 3 volte.
- Il MAC viene salvato quando esposto dal protocollo: Roku (`wifi-mac`), VIDAA (blocco `modelDescription`), certificato della TV Android TV. Negli altri casi (Samsung, LG, DLNA) va inserito a mano alla prima aggiunta (campo MAC opzionale) o da «Altro → Accensione da app».
- **Accensione da app** (pannello «Altro»): guida alle impostazioni della TV, campo per il MAC address della TV e pulsante **Prova accensione**. Per accendersi da app la TV deve avere attivi «Wake on Wireless Network» (Wi-Fi) o «Wake on LAN» (cavo) in Impostazioni → Connessione → Rete (sui modelli più vecchi Impostazioni → Rete), l'avvio rapido se presente, e restare in standby collegata alla corrente.

## Sicurezza di rete

- Nessuna verifica TLS globale disattivata. Per ogni TV viene creato un `SSLContext` dedicato con `PinnedIpTrustManager` (`X509ExtendedTrustManager`): il certificato autofirmato è accettato **solo** se il socket TLS è connesso esattamente all'IP della TV selezionata; ogni altra verifica (senza socket, su `SSLEngine`, verso altri IP/hostname) è rifiutata con `CertificateException`.
- Il traffico HTTP in chiaro (Roku 8060, descrizioni UPnP, SOAP DLNA) è limitato alla rete locale; su Android è abilitato `usesCleartextTraffic` perché necessario a questi protocolli.
- Permessi Android: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `WAKE_LOCK` (solo durante lo spegnimento programmato). Nessun permesso di localizzazione.

## Limiti noti (firmware e protocolli)

- **Samsung**: il telecomando via WebSocket 8002 richiede TV accese e Tizen 2016+; `KEY_POWER` via rete non accende una TV spenta (serve Wake-on-LAN con MAC). `PLAY_PAUSE` usa `KEY_PLAY_BACK`; `SETTINGS` riusa `KEY_MENU`. Il MAC non è quasi mai esposto dalle TV Samsung: va inserito a mano nel dialogo IP.
- **LG webOS**: serve la porta 3000 (o 3001) raggiungibile; TV molto vecchie (NetCast) non sono supportate; il socket pointer può mancare su firmware vecchi (in tal caso i tasti direzionali non sono disponibili). Play/pausa e mute sono commutati in locale (nessuna lettura dello stato reale).
- **Android TV / Google TV**: il pairing è legato al certificato client: se si cancella `devices.json` o si pulisce il servizio "Android TV Remote Service" sulla TV bisogna ripetere il pairing. L'invio testo dipende dal campo attivo (IME). Su alcuni firmware il nome mostrato è quello del certificato TV. Il MAC nel certificato può mancare (niente WoL fino a inserimento manuale).
- **Hisense VIDAA**: protocollo non documentato ufficialmente. I firmware fino al 2023 circa accettano il certificato RemoteNOW e le credenziali legacy; i firmware **2024+** richiedono il certificato `CN=VidaaAppAndroidV01` e credenziali dinamiche legate all'orologio della TV. UniRemote gestisce entrambi i casi automaticamente (profilo salvato dopo il primo collegamento riuscito). Verificato su firmware **V0000.09.60B.Q0516**: connessione MQTT, PIN a schermo e comandi funzionanti. Se la TV risponde `codice 4/5` con tutti i profili: verificare che la TV sia accesa, che l'orologio/data della TV siano corretti, che nessun'altra app telecomando sia collegata in quel momento e che il firmware non abbia cambiato lo schema di autenticazione. Il PIN dura circa 30 secondi; un solo telecomando può essere collegato alla volta. L'invio testo funziona solo con un campo già selezionato sulla TV (tastiera a schermo visibile); `SETTINGS` riusa `KEY_MENU`; il tasto Power via rete non accende la TV (usare WoL con il MAC da `modelDescription`).
- **Roku**: ECP non ha un tasto Play/Pausa (si invia `Play`), né Menu, Source, Stop o Impostazioni: questi comandi risultano disabilitati nell'interfaccia. I player Roku senza supporto al tasto `Power` potrebbero richiedere `PowerOff`. Il MAC è disponibile solo per TV collegate via Wi-Fi (`wifi-mac`) o Ethernet.
- **DLNA RenderingControl**: solo volume e mute; il volume max è 100 e lo stato è letto all'avvio. Il tasto Power non è gestito (nessun WoL se il MAC è assente).
- **Wake-on-LAN**: funziona solo con TV con WoL attivo, cavo o Wi-Fi che lo supportano, e MAC corretto. Android 10+ non permette di leggere il MAC di altri dispositivi: per Samsung/LG/Android TV va inserito manualmente alla prima aggiunta.
- **Rete**: telefono/PC e TV devono stare sulla stessa subnet; reti con isolamento client (guest Wi-Fi, VLAN) bloccano SSDP/mDNS e le porte dirette. Su Android il ``MulticastLock`` è attivo solo durante la scansione.
- **Testo**: non disponibile su DLNA. Su Hisense VIDAA il testo viene digitato nel campo selezionato sulla TV, un carattere alla volta: prima va toccato il campo (così compare la tastiera a schermo), poi si preme «Testo» nell'app.
- **App rapide**: non disponibili su Android TV e DLNA. I pulsanti dipendono dall'app installata sulla TV e dalla regione: se un'app non c'è, la TV può ignorare il comando o mostrare un errore. Su Hisense VIDAA l'apertura usa l'elenco app della TV; se l'elenco non risponde prova i valori noti (`netflix`, `youtube`, `dazn`). Su Samsung gli app id possono variare tra modelli e firmware.
- **Spegnimento programmato**: usa il comando Power, quindi la TV deve accettarlo da telecomando (su Hisense accende solo con Wake-on-LAN ma si spegne normalmente). Il timer è gestito dall'app: se il processo viene chiuso forzatamente (swipe via dall'elenco app) il timer si perde.

## Test

`./gradlew :core:test` esegue i test JUnit in `core/src/test`:

- `SsdpParserTest`: parsing risposte M-SEARCH/NOTIFY, header, UUID, costruzione M-SEARCH.
- `UpnpXmlTest`: descrizione UPnP con `RenderingControl`, blocco `modelDescription` VIDAA, risoluzione `controlURL`, XML con entità/CDATA/self-closing, rifiuto XXE/DTD, `device-info` Roku.
- `ProtocolSerializersTest`: payload Samsung (URL, tasti, JSON, Base64, eventi/token, avvio app), LG (register, client-key vecchi/nuovi formati, SSAP, pointer socket, avvio app), Roku (tasti, URL, testo, avvio app), VIDAA (topic, PIN, token, tasti, testo, avvio app), DLNA RenderingControl (SOAP `SetVolume`/`GetVolume`/`SetMute`/`GetMute`, risposte), Wake-on-LAN (magic packet), Android TV Remote v2 (pairing, secret, messaggi protobuf, keycode, framing).
- `DeviceRepositoryTest`: persistenza JSON di dispositivi, token, chiavi, ultimo dispositivo usato, rimozione, file corrotto, configurazione `vidaa.json`, fusione discovery/salvati.
- `VidaaAuthTest`: credenziali dinamiche VIDAA verificate su valori catturati dall'app ufficiale (`libmqttcrypt.so`), profili MIDDLE/RemoteNow/legacy, MAC stabile del client, parsing dell'header HTTP `Date`, PIN numerico.
- `VidaaDefaultsTest`: i certificati client VIDAA inclusi si caricano e corrispondono alla propria chiave.
- `TlsSecurityTest`: rifiuto di verifiche TLS senza socket/estranei, confronto IP stretto, certificato client autofirmato e round-trip PEM (PKCS#8 e PKCS#1).

Gli adapter sono stati scritti seguendo le specifiche pubbliche dei protocolli e verificati con i test sulle serializzazioni. Non sono stati provati con TV fisiche di tutte le marche; una prova manuale su una Hisense con firmware V0000.09.60B.Q0516 ha confermato collegamento MQTT, associazione con PIN e comandi.
