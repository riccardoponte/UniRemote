package uniremote.core.adapter

import uniremote.core.model.RemoteCommand
import uniremote.core.model.TvApp
import uniremote.core.model.TvAppInfo
import uniremote.core.model.TvBrand
import uniremote.core.model.TvCapabilities
import uniremote.core.store.SavedDevice

/** Interfaccia comune a tutti i protocolli (Samsung, LG, Android TV, VIDAA, Roku, DLNA). */
interface TvAdapter {
    val id: String
    val brand: TvBrand
    val name: String
    val ip: String
    val capabilities: TvCapabilities

    suspend fun connect()
    suspend fun disconnect()
    suspend fun sendCommand(command: RemoteCommand)
    suspend fun sendText(text: String)

    /** Apre un'app con pulsante rapido (Netflix, YouTube, DAZN). */
    suspend fun launchApp(app: TvApp) {
        throw unsupportedApp(app, brand.displayName)
    }

    /** Elenco delle app installate sulla TV. */
    suspend fun listApps(): List<TvAppInfo> = throw appManagementUnsupported(brand.displayName)

    /** Apre un'app presa dall'elenco della TV. */
    suspend fun launchAppInfo(app: TvAppInfo) {
        throw appManagementUnsupported(brand.displayName)
    }

    /** Tenta di disinstallare un'app. True se la TV l'ha rimossa dall'elenco. */
    suspend fun uninstallApp(app: TvAppInfo): Boolean = throw appManagementUnsupported(brand.displayName)

    /** Aggiunge alla home della TV una scorciatoia web. True se la TV l'ha aggiunta. */
    suspend fun installWebApp(name: String, url: String): Boolean = throw appManagementUnsupported(brand.displayName)

    /**
     * Avvia o completa l'associazione.
     * - `pin == null`: avvia il pairing (prompt sulla TV oppure codice mostrato sullo schermo).
     * - `pin != null`: invia il codice inserito dall'utente.
     */
    suspend fun pair(pin: String? = null)

    /** Stato aggiornato da salvare su disco (token, chiavi, MAC). Null se non c'è nulla di nuovo. */
    fun exportState(): SavedDevice? = null

    /** True se l'adattatore può inviare comandi in questo momento. */
    val isConnected: Boolean get() = false

    /** Chiamata quando il collegamento cade dopo essere stato attivo (es. app in background). */
    var onConnectionLost: (() -> Unit)?
        get() = null
        set(@Suppress("UNUSED_PARAMETER") value) {}
}

/** Adattatori che si completano con un codice mostrato sulla TV. */
interface PinPairing {
    val awaitingPin: Boolean
    val pinLength: Int
    val pinIsHex: Boolean
}

enum class ErrorKind {
    TIMEOUT,
    TV_OFFLINE,
    PAIRING_REQUIRED,
    PAIRING_REJECTED,
    INVALID_PIN,
    AUTH_FAILED,
    UNSUPPORTED,
    PROTOCOL,
    NETWORK,
    GENERAL,
}

class TvRemoteException(
    message: String,
    val kind: ErrorKind = ErrorKind.GENERAL,
    cause: Throwable? = null,
) : Exception(message, cause)

internal fun offline(name: String): TvRemoteException =
    TvRemoteException("$name non è collegata. Seleziona la TV o riprova la connessione.", ErrorKind.TV_OFFLINE)

internal fun unsupported(command: RemoteCommand, brand: String): TvRemoteException =
    TvRemoteException("Comando $command non supportato da $brand.", ErrorKind.UNSUPPORTED)

internal fun unsupportedApp(app: TvApp, brand: String): TvRemoteException =
    TvRemoteException("L'apertura di ${app.displayName} non è supportata da $brand.", ErrorKind.UNSUPPORTED)

internal fun appManagementUnsupported(brand: String): TvRemoteException =
    TvRemoteException("La gestione app non è supportata da $brand.", ErrorKind.UNSUPPORTED)
