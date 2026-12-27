# UniRemote

Minimal Wi-Fi universal remote for Smart TVs on the local network.
Kotlin + Gradle (Kotlin DSL, Version Catalog) + Compose Multiplatform: one UI codebase for **Android** and **desktop** (Windows, macOS, Linux). No Flutter dependency.

[Leggi in italiano](README.md)

## Modules

| Module | Type | Content |
|---|---|---|
| `:core` | Kotlin JVM | Models, `RemoteCommand`, `TvAdapter`, discovery (SSDP, mDNS/JmDNS, port probes), SSDP/UPnP XML parsers, protocol serializers, IP-pinned TLS, Wake-on-LAN, JSON persistence, `RemoteController` (StateFlow) |
| `:shared-ui` | Compose Multiplatform (Android + Desktop) | Monochrome dark theme, remote screen, D-pad, volume/channels, quick row, app shortcuts (Netflix, YouTube, DAZN), sleep timer, dialogs (TV, manual IP, text, PIN, timer) |
| `:androidApp` | Android app | `ComponentActivity`, permissions, `WifiManager.MulticastLock` only during discovery, Wi-Fi lock while connected, release APK |
| `:desktopApp` | Desktop JVM app | Resizable 360×720 `Window`, keyboard shortcuts, native packaging |

Versions (in `gradle/libs.versions.toml`): Kotlin 2.2.20, Android Gradle Plugin 8.13.0, Compose Multiplatform 1.9.0, Gradle 8.14.3, OkHttp 4.12.0, JmDNS 3.5.12, Paho MQTT 1.2.5, BouncyCastle 1.83, kotlinx-coroutines 1.10.2, kotlinx-serialization 1.9.0.

## Requirements

- JDK 17 or newer (tested with JDK 21).
- Android SDK with platform **API 36** and build-tools **36.0.0**. Set the path in `local.properties` (`sdk.dir=...`, use `/` even on Windows) or in the `ANDROID_HOME` variable.
- Internet connection on the first build (Gradle downloads dependencies).
- For the MSI package on Windows, **WiX Toolset 3.x** must be in the PATH; without WiX use `createDistributable` (ready-to-run app folder).

## Opening in Android Studio

1. `File > Open` and select the root folder (the one with `settings.gradle.kts`).
2. Wait for the Gradle Sync (JDK 17+ set in `Settings > Build Tools > Gradle`).
3. The `androidApp` run configuration installs the app on a device/emulator.
4. For desktop: `./gradlew :desktopApp:run` or `Run` on the configuration created by `desktopApp` (main class `uniremote.desktop.MainKt`).

## Gradle commands

```bash
# :core unit tests (SSDP/UPnP parsing, payloads, persistence, TLS)
./gradlew :core:test

# Android APK (release). Without a keystore it is signed with the debug key.
./gradlew :androidApp:assembleRelease
./gradlew :androidApp:assembleDebug        # debug variant (applicationId com.uniremote.app.debug)

# Desktop: run, app folder and package for the current OS
./gradlew :desktopApp:run
./gradlew :desktopApp:createDistributable
./gradlew :desktopApp:packageDistributionForCurrentOS   # Msi on Windows (needs WiX), Dmg on macOS, Deb on Linux
```

On Windows use `gradlew.bat` instead of `./gradlew`.

### Generated files

| Build | Path |
|---|---|
| Release APK | `androidApp/build/outputs/apk/release/androidApp-release.apk` |
| Debug APK | `androidApp/build/outputs/apk/debug/androidApp-debug.apk` |
| Desktop app (runnable folder) | `desktopApp/build/compose/binaries/main/app/UniRemote/UniRemote.exe` (Windows), `.../UniRemote.app` (macOS), `.../UniRemote/bin/UniRemote` (Linux) |
| Installer | `desktopApp/build/compose/binaries/main/msi/` (Msi), `dmg/`, `deb/` |

### Android release signing

Without configuration, the release uses the debug key (installable, not publishable). To sign it properly, create a keystore:

```bash
keytool -genkeypair -v -keystore uniremote-release.jks -alias uniremote -keyalg RSA -keysize 2048 -validity 10000
```

and create `keystore.properties` in the root (it is in `.gitignore`, do not commit it):

```properties
storeFile=uniremote-release.jks
storePassword=...
keyAlias=uniremote
keyPassword=...
```

Alternatively use environment variables: `UNIREMOTE_KEYSTORE_FILE`, `UNIREMOTE_KEYSTORE_PASSWORD`, `UNIREMOTE_KEY_ALIAS`, `UNIREMOTE_KEY_PASSWORD`. `:androidApp:assembleRelease` picks up the keystore automatically.

## Local data

- **Android**: `/data/data/com.uniremote.app/files/uniremote/devices.json` and `vidaa.json`.
- **Windows**: `%APPDATA%\UniRemote\devices.json` and `vidaa.json`.
- **macOS**: `~/Library/Application Support/UniRemote/`.
- **Linux**: `~/.local/share/uniremote/`.

`devices.json` stores paired TVs, tokens/client keys, Android TV client certificate and key, MAC addresses, UPnP data and the last used TV.

## Keyboard shortcuts (desktop)

| Key | Command |
|---|---|
| Arrows | Up / Down / Left / Right |
| Enter | OK |
| Esc, Backspace | Back |
| `+` / `-` | Volume up / down |
| `M` | Mute |
| Space | Play/Pause |
| `H` / `P` | Home / Power |

With the PIN dialog open: `Esc` cancels. With the text dialog open, shortcuts are suspended.

## App shortcuts, sleep timer and reconnection

- **App shortcuts**: below the quick row there are **Netflix**, **YouTube**, **DAZN** buttons. They are enabled only if the connected TV supports them:
  - Hisense VIDAA: `applist` reads the installed app data, then `launchapp` sends `appId`, `name`, `url`, `urlType`, `storeType`; if the list does not answer it uses the fallback values (`netflix`, `youtube`, `dazn`).
  - Samsung: `ms.channel.emit` with event `ed.apps.launch` and Tizen app ids (Netflix `3201907018807`, YouTube `111299001912`, DAZN `3201806016390`).
  - LG: `ssap://system.launcher/launch` with id `netflix`, `youtube.leanback.v4`, `dazn`.
  - Roku: `POST /launch/12` (Netflix), `/launch/837` (YouTube), `/launch/158987` (DAZN).
  - Android TV and DLNA: buttons disabled.
- **Sleep timer**: button in the "Altro" panel with 15/30/45/60/90/120 minute presets. When it expires the app sends the Power command to the TV; it shows the remaining minutes and can be cancelled from the dialog (or by changing TV). On Android it also works with the app in the background while the process stays alive (Wi-Fi lock and CPU awake during the timer); closing the app by force cancels the timer.
- **Automatic reconnection**: when the app closes, the socket to the TV is closed cleanly (this frees the single remote slot, especially on Hisense VIDAA); when the app comes back to the foreground it reopens the connection, and if a command starts with a dead connection it tries to reconnect first. If the TV is off or off the network the app retries by itself every 5 seconds and reconnects as soon as the TV is reachable again. On Android Wi-Fi stays awake while the TV is connected.
- **Apps on the TV** ("Altro" panel, Hisense VIDAA only): list of the installed apps read from the TV (`applist`), with **Open** (`launchapp`) and **Uninstall** for removable apps. Uninstall uses the `uninstallapp` action of the official app (first with all app fields, then with `appId` only) and checks the list to see if the app is gone: if the firmware ignores it, the app says so. The **Add web app** section adds a website shortcut to the TV home (`uievent` → `app_install`, `StoreType` 99): it is not a store app. VIDAA is not Android and cannot install APKs or store apps from other devices: use the TV App Store for those.

## Discovery

- **SSDP**: UDP `M-SEARCH` to `239.255.255.250:1900` with `ST` `ssdp:all`, `roku:ecp`, `urn:schemas-upnp-org:device:MediaRenderer:1`; parsing of `LOCATION`, `ST`, `USN`, `SERVER`; download and parsing of the UPnP description XML.
- **mDNS** (JmDNS): `_androidtvremote2._tcp.local.`, `_googlecast._tcp.local.`, `_airplay._tcp.local.`, `_amzn-wplay._tcp.local.`.
- **Port probes**: 8002 (Samsung), 3000/3001 (LG), 6466/6467 (Android TV), 36669 (VIDAA), 8060 (Roku, with `/query/device-info`); if no primary protocol answers but UPnP `RenderingControl` exists, the DLNA fallback is used.
- **Manual entry**: IP + optional MAC + optional TV type (Automatic, Samsung, LG, Android TV, Hisense, Roku). With a forced type the TV is added even in standby.
- Deduplication by IP/unique identifier (UDN, Roku serial, MAC). On Android the `MulticastLock` is acquired before SSDP/mDNS and always released in `finally`.

## Pairing by brand

### Samsung (Tizen 2016+) — WebSocket 8002
1. Select the TV: `wss://<ip>:8002/api/v2/channels/samsung.remote.control?name=<base64>` starts.
2. The TV shows a request to allow the device: press **Allow**.
3. The TV sends the `token` (`ms.channel.connect` event): it is saved and reused. Commands: `ms.remote.control` with `KEY_*` (`KEY_VOLUP`, `KEY_MUTE`, `KEY_ENTER`, `KEY_RETURN`, `KEY_HOME`, `KEY_POWER`…). Text: `SendInputString` in Base64. Apps: `ed.apps.launch`.
4. If the token is no longer valid, the app retries without token and the TV shows the request again.

### LG (webOS) — WebSocket 3000/3001
1. Select the TV: `register` (`pairingType: PROMPT`) is sent on port 3000, fallback 3001.
2. Press **Accept** on the TV: the TV returns the `client-key`, saved and reused.
3. Volume, mute, channels, play/pause, stop, rew/ff, power (`ssap://system/turnOff`), settings and text (`ssap://com.webos.service.ime/insertText`) via SSAP; Source cycles through the inputs from `getExternalInputList`/`switchInput`.
4. D-pad, OK, Back, Home, Menu use the secondary socket from `ssap://com.webos.service.networkinput/getPointerInputSocket`. Apps: `ssap://system.launcher/launch` with the app id.

### Android TV / Google TV (Sony, TCL, Philips, Hisense Android, Chromecast Google TV) — Remote v2
1. On first pairing the app generates a self-signed RSA 2048 key pair (saved in `devices.json`).
2. TLS on port **6467**: `PairingRequest` → `PairingOption` (HEXADECIMAL, 6 symbols) → `PairingConfiguration` → the TV shows a **6-character hexadecimal code**.
3. Enter the code in the dialog. The client computes `SHA-256(client modulus+exponent ‖ server modulus+exponent ‖ PIN[2..5])`, checks the prefix locally and sends `PairingSecret`; the TV replies `PairingSecretAck`. A wrong code is rejected locally without closing the session.
4. Commands: TLS on **6466** with the same client certificate, `RemoteConfigure` (bitmask PING|KEY|IME|POWER|VOLUME|APP_LINK), replies to `RemotePingRequest`, `RemoteKeyInject` with Android keycodes (HOME 3, BACK 4, D-pad 19–23, VOLUME 24/25, POWER 26, MEDIA 85/86/89/90, MUTE 91, CHANNEL 166/167, SETTINGS 176, TV_INPUT 178). Text: `RemoteImeBatchEdit`.
5. The Wake-on-LAN MAC is read from the TV certificate subject (`…/Name/MAC`). If the TV forgot the remote, remove the pairing and pair again.

### Hisense (VIDAA) — MQTT TLS 36669
1. MQTT connection (default 3.1 `MQIsdp`) on `ssl://<ip>:36669`, subscription to `/remoteapp/mobile/broadcast/#` and `/remoteapp/mobile/<client>/#` (if wildcards are rejected, explicit topics are subscribed).
2. Start pairing: `gettvstate`, then `vidaa_app_connect`; the TV shows a **4-digit PIN**.
3. The PIN is sent as `{"authNum":"1234"}` on topic `…/ui_service/<client>/actions/authenticationcode`; the TV replies `result: 1`. After pairing the client is recognized by its client id (`<mac>$normal`).
4. Keys: key string (`KEY_POWER`, `KEY_VOLUMEUP`, `KEY_VOLUMEDOWN`, `KEY_MUTE`, `KEY_CHANNELUP`, `KEY_CHANNELDOWN`, `KEY_OK`, `KEY_RETURNS` = back, `KEY_HOME`, `KEY_INPUT`, `KEY_PLAY`/`KEY_PAUSE`, `KEY_STOP`, `KEY_BACKS`, `KEY_FORWARDS`) published on `/remoteapp/tv/remote_service/<client>/actions/sendkey`. Text: for each character the app publishes `Lit_<character>` (`Lit_SPACE` for space, `Lit_BACKSPACE` to delete) on `/remoteapp/tv/remote_service/<client>/actions/input`, with a 180 ms pause between characters; text goes into a text field already selected on the TV (on-screen keyboard visible).
5. **Apps**: the TV receives `applist`, replies on `/remoteapp/mobile/<client>/ui_service/data/applist`, then the app publishes `launchapp` with the fields of the found app (`appId`, `name`, `url`, `urlType`, `storeType`).
6. **Automatic connection**: the app tries in order the profiles used by VIDAA firmware: `modern` and `middle` (dynamic credentials derived from the TV clock read from the `Date` HTTP header of the UPnP description, ports 18400/38400), `remotenow` and finally `legacy` (static credentials). For dynamic profiles it uses the client certificate of the official «VIDAA Smart TV» app (`CN=VidaaAppAndroidV01`, extracted from `res/raw/client_mobile_android.p12` of the official APK `com.universal.remote.multi`); for `legacy` the RemoteNOW certificate (`CN=remoteclientmobile`). Client id and username follow the exact format of the official app (`<mac>$his$<6 chars>_vidaacommon_001` and `his$<value>`). If `gettvstate` does not answer (09.60 firmware), the app uses `vidaa_app_connect` to show the PIN; a `vidaa_app_connect` reply with `connect_result: 1` means the client is already authorized (no PIN). After the PIN the TV issues `accesstoken` and `refreshtoken` (topic `tokenissuance`): the paired connection uses the token as password, renews it with `gettoken` and stores it in `devices.json`. The PIN is sent as a string, so leading zeros are kept. The working profile is saved per TV. Both certificates are bundled in the app and presented only to the TV IP. To use a different certificate, create `vidaa.json` in the data folder:
   ```json
   {
     "useTls": true,
     "username": "hisenseservice",
     "password": "multimqttservice",
     "clientId": null,
     "clientCertPemPath": "C:/path/cert_client.pem",
     "clientKeyPemPath": "C:/path/key_client.pem",
     "mqttProtocolVersion": 3,
     "keepAliveSeconds": 30
   }
   ```
   If `clientCertPemPath`/`clientKeyPemPath` are set or username/password/clientId are changed, the app uses only those values (one attempt, no automatic profiles).

### Roku (ECP) — HTTP 8060
1. On the TV: `Settings > System > Advanced > Control by mobile apps > Network access: Enabled` (names may vary).
2. Enter the IP or wait for the scan. Commands: `POST /keypress/VolumeUp`, `VolumeDown`, `VolumeMute`, `Home`, `Back`, `Select`, `Up/Down/Left/Right`, `ChannelUp/Down`, `Play`, `Rev`, `Fwd`, `Power`. Text: `Lit_<character>` for each character. Apps: `POST /launch/<channel>` (Netflix 12, YouTube 837, DAZN 158987).
3. Name, model, serial and MAC (`wifi-mac`) are read from `GET /query/device-info` and saved.

### DLNA / UPnP RenderingControl (universal fallback)
- From the UPnP description the app gets `serviceType` and `controlURL` of `RenderingControl`; SOAP actions `GetVolume`, `SetVolume`, `GetMute`, `SetMute` (channel `Master`, volume step 5).
- Handles **volume and mute only**. It is offered only if no primary protocol answers on the TV.

### Wake-on-LAN
- **Power** button with the TV not connected (or power command failed): magic packet (6×`0xFF` + 16×MAC) via UDP broadcast `255.255.255.255` and the TV /24 network broadcast (e.g. `192.168.1.255`), ports 9 and 7, repeated 3 times.
- The MAC is saved when exposed by the protocol: Roku (`wifi-mac`), VIDAA (`modelDescription` block), Android TV certificate. Otherwise (Samsung, LG, DLNA) enter it by hand on first add (optional MAC field) or from "Altro → Accensione da app".
- **Turn on from the app** ("Altro" panel): TV settings guide, TV MAC address field and **Test power on** button. To turn on from the app the TV must have "Wake on Wireless Network" (Wi-Fi) or "Wake on LAN" (cable) enabled in Settings → Connection → Network (older models: Settings → Network), quick start if present, and stay in standby connected to power.

## Network security

- No global TLS verification is disabled. For each TV a dedicated `SSLContext` is created with `PinnedIpTrustManager` (`X509ExtendedTrustManager`): the self-signed certificate is accepted **only** if the TLS socket is connected exactly to the selected TV IP; every other check (without socket, on `SSLEngine`, to other IPs/hostnames) is rejected with `CertificateException`.
- Cleartext HTTP traffic (Roku 8060, UPnP descriptions, DLNA SOAP) is limited to the local network; on Android `usesCleartextTraffic` is enabled because these protocols need it.
- Android permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `WAKE_LOCK` (only during the sleep timer). No location permission.

## Known limitations (firmware and protocols)

- **Samsung**: the WebSocket 8002 remote needs the TV on and Tizen 2016+; `KEY_POWER` over the network does not turn on a TV that is off (Wake-on-LAN with MAC is needed). `PLAY_PAUSE` uses `KEY_PLAY_BACK`; `SETTINGS` reuses `KEY_MENU`. Samsung TVs almost never expose the MAC: enter it by hand in the IP dialog.
- **LG webOS**: port 3000 (or 3001) must be reachable; very old TVs (NetCast) are not supported; the pointer socket may be missing on old firmware (in that case directional keys are unavailable). Play/pause and mute are toggled locally (no real state read).
- **Android TV / Google TV**: pairing is bound to the client certificate: if `devices.json` is deleted or the "Android TV Remote Service" on the TV is cleared, pairing must be repeated. Text input depends on the active field (IME). On some firmware the shown name is the TV certificate one. The certificate MAC may be missing (no WoL until manual entry).
- **Hisense VIDAA**: protocol not officially documented. Firmware up to about 2023 accepts the RemoteNOW certificate and legacy credentials; **2024+** firmware requires the `CN=VidaaAppAndroidV01` certificate and dynamic credentials tied to the TV clock. UniRemote handles both cases automatically (profile saved after the first successful connection). Verified on firmware **V0000.09.60B.Q0516**: MQTT connection, on-screen PIN and commands work. If the TV replies `code 4/5` with all profiles: check the TV is on, the TV clock/date is correct, no other remote app is connected at that moment, and the firmware has not changed the authentication scheme. The PIN lasts about 30 seconds; only one remote can be connected at a time. Text input works only with a field already selected on the TV (on-screen keyboard visible); `SETTINGS` reuses `KEY_MENU`; the Power button over the network does not turn on the TV (use WoL with the MAC from `modelDescription`).
- **Roku**: ECP has no Play/Pause key (it sends `Play`), nor Menu, Source, Stop or Settings: these commands are disabled in the UI. Roku players without `Power` key support may need `PowerOff`. The MAC is available only for TVs connected via Wi-Fi (`wifi-mac`) or Ethernet.
- **DLNA RenderingControl**: volume and mute only; max volume is 100 and state is read at startup. Power is not handled (no WoL if the MAC is missing).
- **Wake-on-LAN**: works only with WoL-enabled TVs, wired or Wi-Fi that support it, and the correct MAC. Android 10+ does not allow reading other devices' MAC: for Samsung/LG/Android TV enter it manually on first add.
- **Network**: phone/PC and TV must be on the same subnet; networks with client isolation (guest Wi-Fi, VLAN) block SSDP/mDNS and direct ports. On Android the `MulticastLock` is active only during scanning.
- **Text**: not available on DLNA. On Hisense VIDAA text is typed into the selected TV field, one character at a time: first touch the field on the TV (so the on-screen keyboard appears), then press «Testo» in the app.
- **App shortcuts**: not available on Android TV and DLNA. The buttons depend on the app installed on the TV and on the region: if an app is missing, the TV may ignore the command or show an error. On Hisense VIDAA launch uses the TV app list; if the list does not answer it tries the fallback values (`netflix`, `youtube`, `dazn`). On Samsung app ids can vary between models and firmware.
- **Sleep timer**: it uses the Power command, so the TV must accept it from a remote (on Hisense it only turns on via Wake-on-LAN, but it turns off normally). The timer is managed by the app: if the process is closed by force (swipe away from the app list) the timer is lost.

## Tests

`./gradlew :core:test` runs the JUnit tests in `core/src/test`:

- `SsdpParserTest`: M-SEARCH/NOTIFY response parsing, headers, UUID, M-SEARCH building.
- `UpnpXmlTest`: UPnP description with `RenderingControl`, VIDAA `modelDescription` block, `controlURL` resolution, XML with entities/CDATA/self-closing tags, XXE/DTD rejection, Roku `device-info`.
- `ProtocolSerializersTest`: Samsung payloads (URL, keys, JSON, Base64, events/token, app launch), LG (register, old/new client-key formats, SSAP, pointer socket, app launch), Roku (keys, URLs, text, app launch), VIDAA (topics, PIN, token, keys, text, app launch), DLNA RenderingControl (SOAP `SetVolume`/`GetVolume`/`SetMute`/`GetMute`, responses), Wake-on-LAN (magic packet), Android TV Remote v2 (pairing, secret, protobuf messages, keycodes, framing).
- `VidaaAuthTest`: dynamic VIDAA credentials verified against values captured from the official app (`libmqttcrypt.so`), MIDDLE/RemoteNow/legacy profiles, stable client MAC, HTTP `Date` parsing, numeric PIN payload.
- `VidaaDefaultsTest`: bundled VIDAA client certificates parse correctly and match their keys.
- `DeviceRepositoryTest`: JSON persistence of devices, tokens, keys, last used device, removal, corrupted file, `vidaa.json` config, discovery/saved merge.
- `TlsSecurityTest`: rejection of TLS checks without socket/foreign peers, strict IP comparison, self-signed client certificate and PEM round-trip (PKCS#8 and PKCS#1).

The adapters were written from public protocol specifications and verified with serialization tests. They have not been tested against physical TVs of every brand; a manual test against a Hisense TV with firmware V0000.09.60B.Q0516 confirmed MQTT connection, PIN pairing and commands.
