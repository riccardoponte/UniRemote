package uniremote.core.model

/** Comandi e funzioni che un adattatore può davvero eseguire. */
data class TvCapabilities(
    val commands: Set<RemoteCommand>,
    val textInput: Boolean = false,
    val wakeOnLan: Boolean = false,
    val apps: Set<TvApp> = emptySet(),
    /** Elenco app, apertura, disinstallazione e aggiunta di app web dalla TV. */
    val appManagement: Boolean = false,
) {
    fun supports(command: RemoteCommand): Boolean = command in commands
    fun supportsApp(app: TvApp): Boolean = app in apps

    companion object {
        private val FULL = RemoteCommand.entries.toSet()
        private val ALL_APPS = TvApp.entries.toSet()

        private val ROKU = setOf(
            RemoteCommand.POWER, RemoteCommand.VOLUME_UP, RemoteCommand.VOLUME_DOWN, RemoteCommand.MUTE,
            RemoteCommand.CHANNEL_UP, RemoteCommand.CHANNEL_DOWN, RemoteCommand.UP, RemoteCommand.DOWN,
            RemoteCommand.LEFT, RemoteCommand.RIGHT, RemoteCommand.OK, RemoteCommand.BACK, RemoteCommand.HOME,
            RemoteCommand.PLAY_PAUSE, RemoteCommand.REWIND, RemoteCommand.FAST_FORWARD,
        )

        private val DLNA = setOf(RemoteCommand.VOLUME_UP, RemoteCommand.VOLUME_DOWN, RemoteCommand.MUTE)

        fun forBrand(brand: TvBrand): TvCapabilities = when (brand) {
            TvBrand.SAMSUNG, TvBrand.LG -> TvCapabilities(FULL, textInput = true, wakeOnLan = true, apps = ALL_APPS)
            TvBrand.ANDROID_TV -> TvCapabilities(FULL, textInput = true, wakeOnLan = true)
            TvBrand.HISENSE_VIDAA -> TvCapabilities(FULL, textInput = true, wakeOnLan = true, apps = ALL_APPS, appManagement = true)
            TvBrand.ROKU -> TvCapabilities(ROKU, textInput = true, wakeOnLan = true, apps = ALL_APPS)
            TvBrand.DLNA -> TvCapabilities(DLNA, textInput = false, wakeOnLan = false)
            TvBrand.UNKNOWN -> TvCapabilities(emptySet())
        }
    }
}
