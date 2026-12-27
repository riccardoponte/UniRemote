package uniremote.core.model

/** App presente sulla TV, come riportata dall'elenco app del televisore. */
data class TvAppInfo(
    val appId: String,
    val name: String,
    val url: String? = null,
    val urlType: Int? = null,
    val storeType: Int? = null,
    /** True se la TV permette di rimuoverla (app dello store rimovibile oppure app web). */
    val removable: Boolean = false,
) {
    /** Scorciatoia web (apre un sito) invece di un'app nativa dello store. */
    val isWebApp: Boolean get() = !url.isNullOrBlank() && url.startsWith("http", ignoreCase = true)
}
