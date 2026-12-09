package it.ron1n.tv.core.addons

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Legge manifest e cataloghi degli addon (sola lettura, come previsto dal perimetro). */
class AddonClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    suspend fun manifest(addonUrl: String): AddonManifest =
        json.decodeFromString(get(addonBaseUrl(addonUrl) + "/manifest.json" + addonQuery(addonUrl)))

    suspend fun catalog(addonUrl: String, type: String, catalogId: String): List<MetaPreview> {
        val path = "/catalog/${encodePath(type)}/${encodePath(catalogId)}.json"
        return json.decodeFromString<CatalogResponse>(get(addonBaseUrl(addonUrl) + path + addonQuery(addonUrl))).metas
    }

    /** Cerca in un catalogo che accetta la ricerca (extra "search"). */
    suspend fun search(addonUrl: String, type: String, catalogId: String, query: String): List<MetaPreview> {
        val path = "/catalog/${encodePath(type)}/${encodePath(catalogId)}/search=${encodePath(query.trim())}.json"
        return json.decodeFromString<CatalogResponse>(get(addonBaseUrl(addonUrl) + path + addonQuery(addonUrl))).metas
    }

    /** Le fonti di un titolo (per un episodio l'id è "tt…:stagione:episodio"). */
    suspend fun streams(addonUrl: String, type: String, id: String): List<it.ron1n.tv.core.streams.AddonStream> {
        val path = "/stream/${encodePath(type)}/${encodePath(id)}.json"
        return json.decodeFromString<it.ron1n.tv.core.streams.StreamsResponse>(get(addonBaseUrl(addonUrl) + path + addonQuery(addonUrl))).streams
    }

    /** Sottotitoli dagli addon che li offrono. */
    suspend fun subtitles(addonUrl: String, type: String, id: String): List<it.ron1n.tv.core.streams.AddonSubtitle> {
        val path = "/subtitles/${encodePath(type)}/${encodePath(id)}.json"
        return json.decodeFromString<it.ron1n.tv.core.streams.SubtitlesResponse>(get(addonBaseUrl(addonUrl) + path + addonQuery(addonUrl))).subtitles
    }

    /** I dettagli di un titolo (episodi compresi); null se l'addon non lo conosce. */
    suspend fun meta(addonUrl: String, type: String, id: String): MetaDetail? {
        val path = "/meta/${encodePath(type)}/${encodePath(id)}.json"
        return json.decodeFromString<MetaResponse>(get(addonBaseUrl(addonUrl) + path + addonQuery(addonUrl))).meta
    }

    private suspend fun get(url: String): String = withContext(io) {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw AddonException(url.substringBefore('?'), response.code)
            text
        }
    }

    private fun encodePath(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

class AddonException(val url: String, val statusCode: Int) : Exception("Addon $url: HTTP $statusCode")

/** L'indirizzo base dell'addon, senza /manifest.json né query (come canonicalizeUrl di Nuvio). */
fun addonBaseUrl(url: String): String {
    val path = url.trim().substringBefore('?').trimEnd('/')
    return if (path.endsWith("/manifest.json", ignoreCase = true)) path.dropLast("/manifest.json".length).trimEnd('/') else path
}

private fun addonQuery(url: String): String = url.trim().substringAfter('?', "").let { if (it.isBlank()) "" else "?$it" }

const val CINEMETA_URL = "https://v3-cinemeta.strem.io/manifest.json"
