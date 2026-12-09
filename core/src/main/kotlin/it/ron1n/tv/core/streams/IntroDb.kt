package it.ron1n.tv.core.streams

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Sigla e titoli di coda da IntroDb, come in Nuvio. Senza chiave. */
data class Segments(val introStartMs: Long?, val introEndMs: Long?, val recapEndMs: Long?, val outroStartMs: Long?)

class IntroDbClient(
    private val baseUrl: String = "https://api.introdb.app",
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun segments(imdbId: String, season: Int?, episode: Int?): Segments? = withContext(Dispatchers.IO) {
        if (!imdbId.startsWith("tt")) return@withContext null
        val url = "$baseUrl/segments".toHttpUrl().newBuilder()
            .addQueryParameter("imdb_id", imdbId)
            .apply {
                if (season != null && episode != null) {
                    addQueryParameter("season", season.toString())
                    addQueryParameter("episode", episode.toString())
                } else {
                    addQueryParameter("is_movie", "true")
                }
            }.build()
        runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val dto = json.decodeFromString<SegmentsDto>(r.body?.string().orEmpty())
                Segments(dto.intro?.startMs, dto.intro?.endMs, dto.recap?.endMs, dto.outro?.startMs)
            }
        }.getOrNull()
    }
}

@Serializable
private data class SegmentDto(@SerialName("start_ms") val startMs: Long? = null, @SerialName("end_ms") val endMs: Long? = null)

@Serializable
private data class SegmentsDto(val intro: SegmentDto? = null, val recap: SegmentDto? = null, val outro: SegmentDto? = null)
