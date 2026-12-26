package uniremote.core.model

/** Comandi e funzioni che un adattatore può davvero eseguire. */
data class TvCapabilities(
    val commands: Set<RemoteCommand>,
    val textInput: Boolean = false,
    val wakeOnLan: Boolean = false,
) {
    fun supports(command: RemoteCommand): Boolean = command in commands

    companion object {
        private val FULL = RemoteCommand.entries.toSet()

        private val ROKU = setOf(
            RemoteCommand.POWER, RemoteCommand.VOLUME_UP, RemoteCommand.VOLUME_DOWN, RemoteCommand.MUTE,
            RemoteCommand.CHANNEL_UP, RemoteCommand.CHANNEL_DOWN, RemoteCommand.UP, RemoteCommand.DOWN,
            RemoteCommand.LEFT, RemoteCommand.RIGHT, RemoteCommand.OK, RemoteCommand.BACK, RemoteCommand.HOME,
            RemoteCommand.PLAY_PAUSE, RemoteCommand.REWIND, RemoteCommand.FAST_FORWARD,
        )

        private val DLNA = setOf(RemoteCommand.VOLUME_UP, RemoteCommand.VOLUME_DOWN, RemoteCommand.MUTE)

        fun forBrand(brand: TvBrand): TvCapabilities = when (brand) {
            TvBrand.SAMSUNG, TvBrand.LG, TvBrand.ANDROID_TV -> TvCapabilities(FULL, textInput = true, wakeOnLan = true)
            TvBrand.HISENSE_VIDAA -> TvCapabilities(FULL, textInput = false, wakeOnLan = true)
            TvBrand.ROKU -> TvCapabilities(ROKU, textInput = true, wakeOnLan = true)
            TvBrand.DLNA -> TvCapabilities(DLNA, textInput = false, wakeOnLan = false)
            TvBrand.UNKNOWN -> TvCapabilities(emptySet())
        }
    }
}
