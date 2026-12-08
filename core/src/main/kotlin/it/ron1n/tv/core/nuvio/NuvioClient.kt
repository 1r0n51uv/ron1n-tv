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
    private val config: NuvioConfig,
    private val http: OkHttpClient = defaultHttpClient(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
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

    private suspend fun post(endpoint: String, body: JsonObject, accessToken: String? = null): String =
        withContext(io) {
            check(config.isConfigured) { "Nuvio non configurato: mancano URL e chiave in local.properties" }
            val request = Request.Builder()
                .url(config.baseUrl + endpoint)
                .header("apikey", config.anonKey)
                .header("Accept", "application/json")
                .apply { if (!accessToken.isNullOrBlank()) header("Authorization", "Bearer $accessToken") }
                .post(body.toString().toRequestBody(JSON_MEDIA))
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

        private val JSON_MEDIA = "application/json".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
