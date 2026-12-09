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

data class EpgEntry(val title: String, val startMs: Long, val endMs: Long, val description: String?, val hasArchive: Boolean = false)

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

    /** I film del provider (solo per usarli come fonte al Play). */
    suspend fun vodStreams(): List<VodItem> = vodMatching { true }

    /**
     * I film del provider che passano il filtro, letti a pezzi dalla rete: il catalogo può avere 90.000
     * titoli (36 MB) e tenerlo tutto in memoria sulla TV (2 GB) non va.
     */
    suspend fun vodMatching(keep: (VodItem) -> Boolean): List<VodItem> = withContext(io) {
        val url = apiUrl("get_vod_streams")
        http.newCall(Request.Builder().url(url).header("User-Agent", "ron1n-tv").build()).execute().use { r ->
            if (!r.isSuccessful) throw XtreamException("get_vod_streams", r.code)
            val body = r.body ?: return@use emptyList()
            val out = mutableListOf<VodItem>()
            // JsonReader: si leggono solo nome, id, estensione e anno; il resto si salta senza costruire oggetti.
            com.google.gson.stream.JsonReader(body.charStream()).use { reader ->
                reader.isLenient = true
                reader.beginArray()
                while (reader.hasNext()) {
                    var id: Long? = null
                    var name = ""
                    var ext = "mp4"
                    var year: Int? = null
                    var category: String? = null
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "stream_id" -> id = readScalar(reader)?.toLongOrNull()
                            "name" -> name = readScalar(reader).orEmpty().trim()
                            "container_extension" -> ext = readScalar(reader)?.ifBlank { null } ?: "mp4"
                            "year" -> year = readScalar(reader)?.toIntOrNull()
                            "category_id" -> category = readScalar(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    val item = VodItem(id ?: continue, name, ext, year, null, category)
                    if (keep(item)) out += item
                }
                reader.endArray()
            }
            out
        }
    }

    private fun readScalar(reader: com.google.gson.stream.JsonReader): String? = when (reader.peek()) {
        com.google.gson.stream.JsonToken.NULL -> { reader.nextNull(); null }
        com.google.gson.stream.JsonToken.STRING, com.google.gson.stream.JsonToken.NUMBER -> reader.nextString()
        com.google.gson.stream.JsonToken.BOOLEAN -> reader.nextBoolean().toString()
        else -> { reader.skipValue(); null }
    }

    suspend fun vodInfo(streamId: Long): VodInfo? = runCatching {
        val root = json.parseToJsonElement(api("get_vod_info", "vod_id" to streamId.toString())) as? kotlinx.serialization.json.JsonObject
        val info = root?.get("info") as? kotlinx.serialization.json.JsonObject ?: return@runCatching null
        VodInfo(info["duration_secs"].text().toLongOrNull(), info["bitrate"].text().toLongOrNull())
    }.getOrNull()

    /** Le categorie dei film (id → nome): il nome dice spesso la qualità ("4K", "FHD"). */
    suspend fun vodCategories(): Map<String, String> =
        json.decodeFromString<List<CategoryDto>>(api("get_vod_categories"))
            .associate { it.categoryId.text() to it.categoryName.orEmpty().trim() }

    /** Le serie del provider (solo come fonte al Play). */
    suspend fun series(): List<SeriesItem> =
        json.decodeFromString<List<SeriesDto>>(api("get_series"))
            .mapNotNull { d ->
                val id = d.seriesId.text().toLongOrNull() ?: return@mapNotNull null
                SeriesItem(id, d.name.orEmpty().trim(), d.year.text().toIntOrNull() ?: d.releaseDate?.take(4)?.toIntOrNull(), d.tmdb.text().ifBlank { null })
            }

    /** Gli episodi di una serie del provider. */
    suspend fun seriesEpisodes(seriesId: Long): List<VodEpisode> {
        val body = json.parseToJsonElement(api("get_series_info", "series_id" to seriesId.toString()))
        val episodes = (body as? kotlinx.serialization.json.JsonObject)?.get("episodes") ?: return emptyList()
        val lists: List<JsonElement> = when (episodes) {
            is kotlinx.serialization.json.JsonObject -> episodes.values.toList()
            is kotlinx.serialization.json.JsonArray -> episodes.toList()
            else -> emptyList()
        }
        return lists.flatMap { (it as? kotlinx.serialization.json.JsonArray)?.toList().orEmpty() }
            .mapNotNull { runCatching { json.decodeFromJsonElement(EpisodeDto.serializer(), it) }.getOrNull() }
            .mapNotNull { e ->
                VodEpisode(
                    id = e.id.text().toLongOrNull() ?: return@mapNotNull null,
                    season = e.season.text().toIntOrNull() ?: return@mapNotNull null,
                    episode = e.episodeNum.text().toIntOrNull() ?: return@mapNotNull null,
                    title = e.title.orEmpty(),
                    extension = e.containerExtension?.ifBlank { null } ?: "mp4",
                )
            }
    }

    fun movieUrl(item: VodItem) = "${config.baseUrl}/movie/${config.username}/${config.password}/${item.streamId}.${item.extension}"
    fun episodeUrl(ep: VodEpisode) = "${config.baseUrl}/series/${config.username}/${config.password}/${ep.id}.${ep.extension}"

    /** La guida del giorno di un canale, passato compreso (per il catch-up). */
    suspend fun dayEpg(streamId: Long): List<EpgEntry> =
        json.decodeFromString<ShortEpgDto>(api("get_simple_data_table", "stream_id" to streamId.toString()))
            .listings
            .mapNotNull { e ->
                val start = e.startTimestamp.text().toLongOrNull() ?: return@mapNotNull null
                val end = e.stopTimestamp.text().toLongOrNull() ?: return@mapNotNull null
                EpgEntry(decode64(e.title).ifBlank { return@mapNotNull null }, start * 1000, end * 1000, decode64(e.description).ifBlank { null }, e.hasArchive.text() == "1")
            }
            .sortedBy { it.startMs }

    /** Il catch-up: un programma passato, dal suo inizio, per la sua durata. */
    fun timeshiftUrl(streamId: Long, startMs: Long, durationMin: Int, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
        val start = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm").withZone(zone).format(java.time.Instant.ofEpochMilli(startMs))
        return "${config.baseUrl}/timeshift/${config.username}/${config.password}/$durationMin/$start/$streamId.ts"
    }

    /** L'indirizzo dello stream in MPEG-TS: il provider non serve HLS valido (niente #EXTM3U). */
    fun liveUrl(streamId: Long, extension: String = "ts"): String =
        "${config.baseUrl}/live/${config.username}/${config.password}/$streamId.$extension"

    private fun apiUrl(action: String, vararg extra: Pair<String, String>) =
        "${config.baseUrl}/player_api.php".toHttpUrl().newBuilder()
            .addQueryParameter("username", config.username)
            .addQueryParameter("password", config.password)
            .addQueryParameter("action", action)
            .apply { extra.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()

    private suspend fun api(action: String, vararg extra: Pair<String, String>): String = withContext(io) {
        val url = apiUrl(action, *extra)
        http.newCall(Request.Builder().url(url).header("User-Agent", "ron1n-tv").build()).execute().use { r ->
            if (!r.isSuccessful) throw XtreamException(action, r.code)
            r.body?.string().orEmpty()
        }
    }

    private fun decode64(value: String?): String =
        value?.let { runCatching { String(Base64.getMimeDecoder().decode(it), Charsets.UTF_8) }.getOrDefault(it) }?.trim().orEmpty()
}

data class VodItem(val streamId: Long, val name: String, val extension: String, val year: Int?, val tmdb: String?, val categoryId: String? = null)

/** Dati di un film del provider: durata e bitrate (per stimare il peso). */
data class VodInfo(val durationSecs: Long?, val bitrateKbps: Long?)
data class SeriesItem(val seriesId: Long, val name: String, val year: Int?, val tmdb: String?)
data class VodEpisode(val id: Long, val season: Int, val episode: Int, val title: String, val extension: String)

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
    @SerialName("has_archive") val hasArchive: JsonElement? = null,
)

@Serializable
private data class VodDto(
    val name: String? = null,
    @SerialName("stream_id") val streamId: JsonElement? = null,
    @SerialName("container_extension") val containerExtension: String? = null,
    val year: JsonElement? = null,
    val tmdb: JsonElement? = null,
)

@Serializable
private data class SeriesDto(
    val name: String? = null,
    @SerialName("series_id") val seriesId: JsonElement? = null,
    val year: JsonElement? = null,
    @SerialName("releaseDate") val releaseDate: String? = null,
    val tmdb: JsonElement? = null,
)

@Serializable
private data class EpisodeDto(
    val id: JsonElement? = null,
    val season: JsonElement? = null,
    @SerialName("episode_num") val episodeNum: JsonElement? = null,
    val title: String? = null,
    @SerialName("container_extension") val containerExtension: String? = null,
)
