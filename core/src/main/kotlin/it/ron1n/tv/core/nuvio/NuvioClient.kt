package it.ron1n.tv.core.nuvio

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Le chiamate al backend di Nuvio (Supabase via REST), senza supabase-kt.
 * Logica presa da ron1n-nuvio: core/auth/AuthManager.kt e DeviceSessionRegistration.kt.
 */
class NuvioClient(
    /** Letta a ogni chiamata: sulla TV arriva dalla pagina di configurazione, non è nell'APK. */
    private val configProvider: () -> NuvioConfig,
    private val http: OkHttpClient = defaultHttpClient(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(config: NuvioConfig, http: OkHttpClient = defaultHttpClient(), io: CoroutineDispatcher = Dispatchers.IO) :
        this({ config }, http, io)

    private val config: NuvioConfig get() = configProvider()
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /**
     * Avvia il login col QR. Se il server non ha ancora start_device_login_session,
     * ripiega su start_tv_login_session come fa Nuvio.
     */
    suspend fun startDeviceLogin(deviceNonce: String, deviceName: String?): DeviceLoginStart {
        val params = buildJsonObject {
            put("p_device_nonce", deviceNonce)
            put("p_redirect_base_url", config.deviceLoginWebBaseUrl)
            put("p_device_type", "tv")
            if (!deviceName.isNullOrBlank()) put("p_device_name", deviceName)
        }
        return try {
            json.decodeFromString<List<DeviceLoginStart>>(post(START_DEVICE_LOGIN, params)).firstOrNull()
                ?: throw IllegalStateException("Risposta vuota da start_device_login_session")
        } catch (error: NuvioApiException) {
            if (!error.isMissingFunction("start_device_login_session")) throw error
            val legacy = startTvLogin(deviceNonce, deviceName)
            DeviceLoginStart(
                deviceCode = legacy.code,
                userCode = legacy.code,
                verificationUri = config.tvLoginWebBaseUrl,
                verificationUriComplete = legacy.webUrl,
                expiresAt = legacy.expiresAt,
                pollIntervalSeconds = legacy.pollIntervalSeconds,
                legacy = true,
            )
        }
    }

    private suspend fun startTvLogin(deviceNonce: String, deviceName: String?): TvLoginStart {
        fun params(withName: Boolean) = buildJsonObject {
            put("p_device_nonce", deviceNonce)
            put("p_redirect_base_url", config.tvLoginWebBaseUrl)
            if (withName && !deviceName.isNullOrBlank()) put("p_device_name", deviceName)
        }
        val body = try {
            post(START_TV_LOGIN, params(withName = true))
        } catch (error: NuvioApiException) {
            // Server più vecchi non conoscono p_device_name.
            val oldSignature = !deviceName.isNullOrBlank() &&
                error.isMissingFunction("start_tv_login_session") &&
                error.responseBody.contains("p_device_name")
            if (!oldSignature) throw error
            post(START_TV_LOGIN, params(withName = false))
        }
        return json.decodeFromString<List<TvLoginStart>>(body).firstOrNull()
            ?: throw IllegalStateException("Risposta vuota da start_tv_login_session")
    }

    suspend fun pollLogin(code: String, deviceNonce: String): TvLoginPoll {
        val params = buildJsonObject {
            put("p_code", code)
            put("p_device_nonce", deviceNonce)
        }
        return json.decodeFromString<List<TvLoginPoll>>(post(POLL_TV_LOGIN, params)).firstOrNull()
            ?: throw IllegalStateException("Risposta vuota da poll_tv_login_session")
    }

    suspend fun exchangeLogin(code: String, deviceNonce: String): TokenResponse {
        val payload = buildJsonObject {
            put("code", code)
            put("device_nonce", deviceNonce)
        }
        return json.decodeFromString(post(EXCHANGE_TV_LOGIN, payload))
    }

    suspend fun refresh(refreshToken: String): TokenResponse {
        val payload = buildJsonObject { put("refresh_token", refreshToken) }
        return json.decodeFromString(post(REFRESH, payload))
    }

    suspend fun registerDevice(accessToken: String, params: JsonObject) {
        post(REGISTER_DEVICE, params, accessToken)
    }

    /** Il proprietario dei dati sincronizzati (RPC get_sync_owner): può differire dall'utente con account collegati. */
    suspend fun syncOwner(accessToken: String): String =
        json.decodeFromString<String>(post(SYNC_OWNER, buildJsonObject { }, accessToken))

    /** Gli addon dell'account, nell'ordine dell'app Nuvio. Sola lettura: si gestiscono solo lì. */
    suspend fun accountAddons(accessToken: String, ownerId: String, profileId: Int = 1): List<AccountAddon> {
        val query = "?select=url,name,enabled,sort_order" +
            "&user_id=eq." + java.net.URLEncoder.encode(ownerId, "UTF-8") +
            "&profile_id=eq.$profileId&order=sort_order.asc"
        return json.decodeFromString<List<AccountAddon>>(get(ADDONS + query, accessToken))
            .sortedBy { it.sortOrder }
    }

    /** Gli avanzamenti di visione del profilo (uno solo in ron1n-tv). */
    suspend fun watchProgress(accessToken: String, profileId: Int = 1): List<WatchProgressEntry> =
        json.decodeFromString(post(PULL_WATCH_PROGRESS, buildJsonObject { put("p_profile_id", profileId) }, accessToken))

    /** Salva un avanzamento sull'account (come Nuvio: chiave "id" o "id_sXeY"). */
    suspend fun pushWatchProgress(accessToken: String, entry: WatchProgressEntry, originClientId: String, profileId: Int = 1) {
        val params = buildJsonObject {
            put("p_entries", kotlinx.serialization.json.buildJsonArray {
                add(buildJsonObject {
                    put("content_id", entry.contentId)
                    put("content_type", entry.contentType)
                    put("video_id", entry.videoId)
                    entry.season?.let { put("season", it) }
                    entry.episode?.let { put("episode", it) }
                    put("position", entry.position)
                    put("duration", entry.duration)
                    put("last_watched", entry.lastWatched)
                    put("progress_key", entry.progressKey)
                })
            })
            put("p_profile_id", profileId)
            put("p_origin_client_id", originClientId)
        }
        post(PUSH_WATCH_PROGRESS, params, accessToken)
    }

    /** Toglie avanzamenti dall'account (RPC sync_delete_watch_progress). */
    suspend fun forgetWatchProgress(accessToken: String, keys: List<String>, originClientId: String, profileId: Int = 1) {
        val params = buildJsonObject {
            put("p_keys", kotlinx.serialization.json.buildJsonArray { keys.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            put("p_profile_id", profileId)
            put("p_origin_client_id", originClientId)
        }
        post(DELETE_WATCH_PROGRESS, params, accessToken)
    }

    /** La libreria del profilo, a pagine. */
    suspend fun library(accessToken: String, profileId: Int = 1, pageSize: Int = 200, maxItems: Int = 1000): List<LibraryEntry> {
        val all = mutableListOf<LibraryEntry>()
        var offset = 0
        while (all.size < maxItems) {
            val params = buildJsonObject {
                put("p_profile_id", profileId)
                put("p_limit", pageSize)
                put("p_offset", offset)
            }
            val page = json.decodeFromString<List<LibraryEntry>>(post(PULL_LIBRARY, params, accessToken))
            all += page
            if (page.size < pageSize) break
            offset += pageSize
        }
        return all
    }

    /** Le raccolte di plugin dell'account (tabella plugins), in sola lettura. */
    suspend fun accountPlugins(accessToken: String, ownerId: String): List<AccountPlugin> {
        // Tutti i profili: in Nuvio le raccolte possono stare sul profilo principale o su un altro.
        val query = "?select=url,name,enabled,sort_order,repo_type,profile_id" +
            "&user_id=eq." + java.net.URLEncoder.encode(ownerId, "UTF-8") +
            "&order=profile_id.asc,sort_order.asc"
        return json.decodeFromString<List<AccountPlugin>>(get(PLUGINS + query, accessToken)).distinctBy { it.url.trim().trimEnd('/').lowercase() }
    }

    private suspend fun get(endpoint: String, accessToken: String? = null): String = send(endpoint, null, accessToken)

    private suspend fun post(endpoint: String, body: JsonObject, accessToken: String? = null): String =
        send(endpoint, body, accessToken)

    private suspend fun send(endpoint: String, body: JsonObject?, accessToken: String?): String =
        withContext(io) {
            check(config.isConfigured) { "Nuvio non configurato: mancano URL e chiave in local.properties" }
            val request = Request.Builder()
                .url(config.baseUrl + endpoint)
                .header("apikey", config.anonKey)
                .header("Accept", "application/json")
                .apply { if (!accessToken.isNullOrBlank()) header("Authorization", "Bearer $accessToken") }
                .apply { if (body != null) post(body.toString().toRequestBody(JSON_MEDIA)) }
                .build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw NuvioApiException(endpoint, response.code, text)
                text
            }
        }

    companion object {
        const val START_DEVICE_LOGIN = "/rest/v1/rpc/start_device_login_session"
        const val START_TV_LOGIN = "/rest/v1/rpc/start_tv_login_session"
        const val POLL_TV_LOGIN = "/rest/v1/rpc/poll_tv_login_session"
        const val EXCHANGE_TV_LOGIN = "/functions/v1/tv-logins-exchange"
        const val REFRESH = "/auth/v1/token?grant_type=refresh_token"
        const val REGISTER_DEVICE = "/rest/v1/rpc/register_current_device"
        const val SYNC_OWNER = "/rest/v1/rpc/get_sync_owner"
        const val ADDONS = "/rest/v1/addons"
        const val PLUGINS = "/rest/v1/plugins"
        const val PULL_WATCH_PROGRESS = "/rest/v1/rpc/sync_pull_watch_progress"
        const val PULL_LIBRARY = "/rest/v1/rpc/sync_pull_library"
        const val PUSH_WATCH_PROGRESS = "/rest/v1/rpc/sync_push_watch_progress"
        const val DELETE_WATCH_PROGRESS = "/rest/v1/rpc/sync_delete_watch_progress"

        private val JSON_MEDIA = "application/json".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
