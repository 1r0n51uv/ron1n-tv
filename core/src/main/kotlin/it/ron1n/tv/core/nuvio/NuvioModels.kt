package it.ron1n.tv.core.nuvio

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Risposte del backend di Nuvio, come in ron1n-nuvio (data/remote/supabase/SupabaseModels.kt).

@Serializable
data class DeviceLoginStart(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_uri") val verificationUri: String,
    @SerialName("verification_uri_complete") val verificationUriComplete: String,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("poll_interval_seconds") val pollIntervalSeconds: Int = 3,
    val legacy: Boolean = false,
)

@Serializable
data class TvLoginStart(
    val code: String,
    @SerialName("web_url") val webUrl: String,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("poll_interval_seconds") val pollIntervalSeconds: Int = 3,
)

@Serializable
data class TvLoginPoll(
    val status: String,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("poll_interval_seconds") val pollIntervalSeconds: Int? = null,
)

@Serializable
data class NuvioUser(
    val id: String,
    val email: String? = null,
)

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("token_type") val tokenType: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    val user: NuvioUser? = null,
)

/** La sessione salvata sulla TV. */
@Serializable
data class NuvioSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val userId: String? = null,
    val email: String? = null,
) {
    /** Scaduta, o in scadenza entro un minuto. */
    fun isExpired(nowMs: Long): Boolean = nowMs >= expiresAtMs - EXPIRY_MARGIN_MS

    // I token non finiscono mai nei log.
    override fun toString(): String = "NuvioSession(userId=$userId, email=$email, expiresAtMs=$expiresAtMs)"

    companion object {
        private const val EXPIRY_MARGIN_MS = 60_000L
        private const val DEFAULT_EXPIRES_IN_S = 3_600L

        fun from(tokens: TokenResponse, nowMs: Long, previous: NuvioSession? = null) = NuvioSession(
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken.ifBlank { previous?.refreshToken.orEmpty() },
            expiresAtMs = nowMs + (tokens.expiresIn ?: DEFAULT_EXPIRES_IN_S) * 1000,
            userId = tokens.user?.id ?: previous?.userId,
            email = tokens.user?.email ?: previous?.email,
        )
    }
}

/** Un addon installato nell'account Nuvio (tabella addons). */
@Serializable
data class AccountAddon(
    val url: String,
    val name: String? = null,
    val enabled: Boolean = true,
    @SerialName("sort_order") val sortOrder: Int = 0,
)

/** Un avanzamento di visione dell'account (RPC sync_pull_watch_progress). */
@Serializable
data class WatchProgressEntry(
    @SerialName("content_id") val contentId: String,
    @SerialName("content_type") val contentType: String,
    @SerialName("video_id") val videoId: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val position: Long = 0,
    val duration: Long = 0,
    @SerialName("last_watched") val lastWatched: Long = 0,
    @SerialName("progress_key") val progressKey: String = "",
) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f

    companion object {
        fun progressKey(contentId: String, season: Int?, episode: Int?) =
            if (season != null && episode != null) "${contentId}_s${season}e$episode" else contentId
    }
}

/** Un titolo della libreria dell'account (RPC sync_pull_library). */
@Serializable
data class LibraryEntry(
    @SerialName("content_id") val contentId: String,
    @SerialName("content_type") val contentType: String,
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    @SerialName("added_at") val addedAt: Long = 0,
)

/** Una raccolta di plugin (scraper JavaScript) dell'account Nuvio. */
@Serializable
data class AccountPlugin(
    val url: String,
    val name: String? = null,
    val enabled: Boolean = true,
    @SerialName("sort_order") val sortOrder: Int = 0,
    @SerialName("repo_type") val repoType: String? = null,
    @SerialName("profile_id") val profileId: Int = 1,
)
