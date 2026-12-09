package it.ron1n.tv.core.tmdb

import it.ron1n.tv.core.addons.CastMember
import it.ron1n.tv.core.addons.MetaDetail
import it.ron1n.tv.core.addons.MetaExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Metadati in italiano da TMDB (chiave gratuita messa dalla pagina del telefono). Si usano sopra quelli
 * degli addon: titolo, trama, generi e nomi e trame degli episodi in italiano, quando TMDB li ha.
 */
class TmdbClient(
    private val apiKey: () -> String?,
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build(),
    private val base: String = "https://api.themoviedb.org/3",
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val cache = mutableMapOf<String, MetaDetail>()

    val enabled: Boolean get() = !apiKey().isNullOrBlank()

    /** Il dettaglio dell'addon, tradotto in italiano dove TMDB lo sa. Senza chiave o senza risultato: com'era. */
    suspend fun italian(meta: MetaDetail): MetaDetail {
        if (!enabled || !meta.id.startsWith("tt")) return meta
        synchronized(cache) { cache[meta.id] }?.let { return it }
        val result = runCatching { translate(meta) }.getOrNull() ?: meta
        synchronized(cache) { cache[meta.id] = result }
        return result
    }

    /** L'id TMDB di un titolo IMDb (per i plugin), quando l'addon non lo dà. */
    suspend fun findId(imdbId: String, series: Boolean): Long? {
        if (!enabled || !imdbId.startsWith("tt")) return null
        return runCatching {
            val found = get<FindDto>("/find/$imdbId", "external_source" to "imdb_id")
            (if (series) found.tvResults else found.movieResults).firstOrNull()?.id
        }.getOrNull()
    }

    private suspend fun translate(meta: MetaDetail): MetaDetail? = coroutineScope {
        val found = get<FindDto>("/find/${meta.id}", "external_source" to "imdb_id")
        val isTv = meta.type == "series"
        val tmdbId = (if (isTv) found.tvResults.firstOrNull()?.id else found.movieResults.firstOrNull()?.id) ?: return@coroutineScope null
        val details = get<DetailsDto>(if (isTv) "/tv/$tmdbId" else "/movie/$tmdbId", "append_to_response" to "credits")
        // Il cast con le foto, come Nuvio, quando l'addon dà solo i nomi.
        val castWithPhotos = details.credits?.cast.orEmpty().take(15).map { c ->
            CastMember(name = c.name, character = c.character?.ifBlank { null }, photo = c.profilePath?.let { "https://image.tmdb.org/t/p/w185$it" })
        }
        val seasons = if (isTv) meta.seasons.filter { it > 0 }.take(30).map { n ->
            async { runCatching { n to get<SeasonDto>("/tv/$tmdbId/season/$n") }.getOrNull() }
        }.mapNotNull { it.await() }.toMap() else emptyMap()
        meta.copy(
            name = (details.title ?: details.name)?.ifBlank { null } ?: meta.name,
            description = details.overview?.ifBlank { null } ?: meta.description,
            genres = details.genres.map { it.name }.ifEmpty { meta.genres },
            appExtras = if (meta.appExtras?.cast.orEmpty().any { it.photo != null } || castWithPhotos.isEmpty()) meta.appExtras
                else (meta.appExtras ?: MetaExtras()).copy(cast = castWithPhotos),
            videos = meta.videos.map { v ->
                val ep = seasons[v.season]?.episodes?.firstOrNull { it.episodeNumber == v.episode } ?: return@map v
                v.copy(
                    name = ep.name?.ifBlank { null }?.takeUnless { it.matches(Regex("""(?i)episodio \d+""")) } ?: v.name,
                    overview = ep.overview?.ifBlank { null } ?: v.overview,
                )
            },
        )
    }

    private suspend inline fun <reified T> get(path: String, vararg extra: Pair<String, String>): T = withContext(Dispatchers.IO) {
        val url = (base + path).toHttpUrl().newBuilder()
            .addQueryParameter("api_key", apiKey().orEmpty())
            .addQueryParameter("language", "it-IT")
            .apply { extra.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "TMDB ${r.code}" }
            json.decodeFromString<T>(r.body?.string().orEmpty())
        }
    }
}

@Serializable
private data class FindDto(
    @SerialName("movie_results") val movieResults: List<IdDto> = emptyList(),
    @SerialName("tv_results") val tvResults: List<IdDto> = emptyList(),
)

@Serializable
private data class IdDto(val id: Long)

@Serializable
private data class GenreDto(val name: String)

@Serializable
private data class DetailsDto(
    val title: String? = null,
    val name: String? = null,
    val overview: String? = null,
    val genres: List<GenreDto> = emptyList(),
    val credits: CreditsDto? = null,
)

@Serializable
private data class CreditsDto(val cast: List<CastDto> = emptyList())

@Serializable
private data class CastDto(
    val name: String = "",
    val character: String? = null,
    @SerialName("profile_path") val profilePath: String? = null,
)

@Serializable
private data class SeasonDto(val episodes: List<EpisodeDto> = emptyList())

@Serializable
private data class EpisodeDto(
    @SerialName("episode_number") val episodeNumber: Int = 0,
    val name: String? = null,
    val overview: String? = null,
)
