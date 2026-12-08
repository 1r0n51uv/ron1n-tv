package it.ron1n.tv.core.nuvio

/**
 * Dove sta l'account Nuvio. URL e chiave anon arrivano da local.properties sul mini PC,
 * mai da git. Le pagine web sono quelle su cui il telefono approva il login (default di Nuvio).
 */
data class NuvioConfig(
    val supabaseUrl: String,
    val anonKey: String,
    val deviceLoginWebBaseUrl: String = DEFAULT_DEVICE_LOGIN_WEB_BASE_URL,
    val tvLoginWebBaseUrl: String = DEFAULT_TV_LOGIN_WEB_BASE_URL,
) {
    val baseUrl: String get() = supabaseUrl.trim().trimEnd('/')
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && anonKey.isNotBlank()

    companion object {
        const val DEFAULT_DEVICE_LOGIN_WEB_BASE_URL = "https://nuvio.tv/link"
        const val DEFAULT_TV_LOGIN_WEB_BASE_URL = "https://nuvio.tv/tv-login"
    }
}
