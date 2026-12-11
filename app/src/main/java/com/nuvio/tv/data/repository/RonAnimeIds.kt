package com.nuvio.tv.data.repository

import com.nuvio.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * ron1n-tv: id MyAnimeList ed episodio "assoluto" di un anime senza Simkl (non abbiamo la chiave
 * Simkl), così AniSkip trova intro e sigla finale.
 * Gli id vengono da ARM (arm.haglund.dev); l'episodio assoluto si calcola dalle stagioni TMDB
 * (One Piece S22E5 → episodio 1090 e qualcosa su MyAnimeList).
 */
internal object RonAnimeIds {
    private val arm = ConcurrentHashMap<String, List<JSONObject>>()
    private val seasons = ConcurrentHashMap<Int, List<Pair<Int, Int>>>()

    suspend fun malEpisode(imdbId: String, season: Int, episode: Int): Pair<String, Int>? = withContext(Dispatchers.IO) {
        runCatching {
            val entries = arm.getOrPut(imdbId) {
                val a = JSONArray(get("https://arm.haglund.dev/api/v2/imdb?id=$imdbId") ?: "[]")
                (0 until a.length()).map { a.getJSONObject(it) }.filter { it.has("myanimelist") && !it.isNull("myanimelist") }
            }
            if (entries.isEmpty()) return@runCatching null
            // Una voce MyAnimeList per stagione: episodio com'è.
            entries.firstOrNull { it.optInt("themoviedb-season", -1) == season }?.let {
                return@runCatching it.get("myanimelist").toString() to episode
            }
            if (entries.size != 1) return@runCatching null
            // Una sola voce per tutta la serie: episodio assoluto dalle stagioni TMDB.
            val e = entries[0]
            val mal = e.get("myanimelist").toString()
            val tmdb = e.optInt("themoviedb", -1)
            if (season <= 1 || tmdb <= 0) return@runCatching mal to episode
            val list = seasons.getOrPut(tmdb) {
                val o = JSONObject(get("https://api.themoviedb.org/3/tv/$tmdb?api_key=${BuildConfig.TMDB_API_KEY}") ?: "{}")
                val s = o.optJSONArray("seasons") ?: JSONArray()
                (0 until s.length()).map { s.getJSONObject(it) }.map { it.optInt("season_number") to it.optInt("episode_count") }
            }
            if (list.isEmpty()) return@runCatching null
            val before = list.filter { it.first in 1 until season }.sumOf { it.second }
            // TMDB per alcune serie (One Piece) numera già in assoluto: S22E1089.
            mal to (if (episode > before) episode else before + episode)
        }.getOrNull()
    }

    private val kitsu = ConcurrentHashMap<String, String>()

    /** MyAnimeList dall'id Kitsu (ARM), senza Simkl. */
    suspend fun malFromKitsu(kitsuId: String): String? = withContext(Dispatchers.IO) {
        kitsu[kitsuId] ?: runCatching {
            JSONObject(get("https://arm.haglund.dev/api/v2/ids?source=kitsu&id=$kitsuId") ?: "{}")
                .opt("myanimelist")?.takeIf { it != JSONObject.NULL }?.toString()
        }.getOrNull()?.also { kitsu[kitsuId] = it }
    }

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        return try {
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally { c.disconnect() }
    }
}
