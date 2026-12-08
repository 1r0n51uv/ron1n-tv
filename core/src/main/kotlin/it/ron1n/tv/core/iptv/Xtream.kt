package it.ron1n.tv.core.iptv

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Base64
import java.util.concurrent.TimeUnit

/** La sorgente IPTV (una sola): server Xtream e credenziali. Mai nei log. */
@Serializable
data class XtreamConfig(
    val url: String,
    val username: String,
    val password: String,
) {
    val baseUrl: String get() = url.trim().trimEnd('/')
    val isValid: Boolean get() = baseUrl.startsWith("http") && username.isNotBlank() && password.isNotBlank()
    override fun toString() = "XtreamConfig(url=<…>)"
}

data class LiveCategory(val id: String, val name: String)

data class LiveChannel(
    val streamId: Long,
    val number: Int?,
    val name: String,
    val logo: String?,
    val categoryIds: List<String>,
    val epgChannelId: String?,
    val catchupDays: Int,
)

data class EpgEntry(val title: String, val startMs: Long, val endMs: Long, val description: String?)

/** Le API Xtream (player_api.php) per la TV in diretta. Film e serie del provider non qui: sono fonti del Play. */
class XtreamClient(
    private val config: XtreamConfig,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    suspend fun liveCategories(): List<LiveCategory> =
        json.decodeFromString<List<CategoryDto>>(api("get_live_categories"))
            .map { LiveCategory(it.categoryId.text(), it.categoryName.orEmpty().trim()) }
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }

    suspend fun liveChannels(): List<LiveChannel> =
        json.decodeFromString<List<StreamDto>>(api("get_live_streams"))
            .filter { it.isAdult.text() != "1" }
            .map { dto ->
                val ids = dto.categoryIds?.map { it.text() }?.filter(String::isNotBlank).orEmpty()
                LiveChannel(
                    streamId = dto.streamId.text().toLongOrNull() ?: 0,
                    number = dto.num.text().toIntOrNull(),
                    name = dto.name.orEmpty().trim(),
                    logo = dto.streamIcon?.takeIf { it.startsWith("http") },
                    categoryIds = ids.ifEmpty { listOfNotNull(dto.categoryId.text().ifBlank { null }) },
                    epgChannelId = dto.epgChannelId?.ifBlank { null },
                    catchupDays = if (dto.tvArchive.text() == "1") dto.tvArchiveDuration.text().toIntOrNull() ?: 0 else 0,
                )
            }
            .filter { it.streamId > 0 && it.name.isNotBlank() }

    /** Ora in onda e dopo, dalla guida del provider (titoli in base64). */
    suspend fun shortEpg(streamId: Long, limit: Int = 4): List<EpgEntry> =
        json.decodeFromString<ShortEpgDto>(api("get_short_epg", "stream_id" to streamId.toString(), "limit" to limit.toString()))
            .listings
            .mapNotNull { e ->
                val start = e.startTimestamp.text().toLongOrNull() ?: return@mapNotNull null
                val end = e.stopTimestamp.text().toLongOrNull() ?: return@mapNotNull null
                EpgEntry(decode64(e.title).ifBlank { return@mapNotNull null }, start * 1000, end * 1000, decode64(e.description).ifBlank { null })
            }

    /** L'indirizzo dello stream: HLS, che riprende meglio dopo un intoppo di rete. */
    fun liveUrl(streamId: Long, extension: String = "m3u8"): String =
        "${config.baseUrl}/live/${config.username}/${config.password}/$streamId.$extension"

    private suspend fun api(action: String, vararg extra: Pair<String, String>): String = withContext(io) {
        val url = "${config.baseUrl}/player_api.php".toHttpUrl().newBuilder()
            .addQueryParameter("username", config.username)
            .addQueryParameter("password", config.password)
            .addQueryParameter("action", action)
            .apply { extra.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()
        http.newCall(Request.Builder().url(url).header("User-Agent", "ron1n-tv").build()).execute().use { r ->
            if (!r.isSuccessful) throw XtreamException(action, r.code)
            r.body?.string().orEmpty()
        }
    }

    private fun decode64(value: String?): String =
        value?.let { runCatching { String(Base64.getMimeDecoder().decode(it), Charsets.UTF_8) }.getOrDefault(it) }?.trim().orEmpty()
}

class XtreamException(val action: String, val statusCode: Int) : Exception("Xtream $action: HTTP $statusCode")

// I server Xtream mandano numeri a volte come stringhe, a volte come numeri: si leggono tutti come testo.
private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

@Serializable
private data class CategoryDto(
    @SerialName("category_id") val categoryId: JsonElement? = null,
    @SerialName("category_name") val categoryName: String? = null,
)

@Serializable
private data class StreamDto(
    val num: JsonElement? = null,
    val name: String? = null,
    @SerialName("stream_id") val streamId: JsonElement? = null,
    @SerialName("stream_icon") val streamIcon: String? = null,
    @SerialName("epg_channel_id") val epgChannelId: String? = null,
    @SerialName("category_id") val categoryId: JsonElement? = null,
    @SerialName("category_ids") val categoryIds: List<JsonElement>? = null,
    @SerialName("is_adult") val isAdult: JsonElement? = null,
    @SerialName("tv_archive") val tvArchive: JsonElement? = null,
    @SerialName("tv_archive_duration") val tvArchiveDuration: JsonElement? = null,
)

@Serializable
private data class ShortEpgDto(@SerialName("epg_listings") val listings: List<EpgDto> = emptyList())

@Serializable
private data class EpgDto(
    val title: String? = null,
    val description: String? = null,
    @SerialName("start_timestamp") val startTimestamp: JsonElement? = null,
    @SerialName("stop_timestamp") val stopTimestamp: JsonElement? = null,
)
