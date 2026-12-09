package it.ron1n.tv.core.sport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Una competizione seguita: id ESPN, nome e su quali canali italiani di solito passa. */
data class League(val espnId: String, val name: String, val italianChannels: List<String>)

val FOLLOWED_LEAGUES = listOf(
    League("ita.1", "Serie A", listOf("DAZN", "Sky Sport Calcio", "Sky Sport")),
    League("uefa.champions", "Champions League", listOf("Sky Sport", "Amazon Prime", "Canale 5")),
    League("ita.coppa_italia", "Coppa Italia", listOf("Canale 5", "Italia 1", "Mediaset")),
    League("uefa.europa", "Europa League", listOf("Sky Sport", "DAZN")),
)

data class Match(
    val id: String,
    val league: League,
    val home: String,
    val away: String,
    val startMs: Long,
    val state: String,
    val score: String?,
) {
    val title get() = "$home – $away"
}

/**
 * La fascia sport della Home: le partite dei prossimi 7 giorni (e quelle in corso) delle squadre
 * seguite, dai dati pubblici ESPN senza chiave, come in ron1n-nuvio. Se tra le "squadre" c'è il nome di
 * una competizione ("Serie A", "Champions") si mostrano tutte le sue partite.
 */
class SportsClient(
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build(),
    private val base: String = "https://site.api.espn.com/apis/site/v2/sports/soccer/",
    private val zone: ZoneId = ZoneId.of("Europe/Rome"),
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    suspend fun upcoming(follow: List<String>, nowMs: Long = System.currentTimeMillis(), days: Long = 7): List<Match> = coroutineScope {
        val fmt = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(zone)
        val range = fmt.format(Instant.ofEpochMilli(nowMs - 3 * 3_600_000)) + "-" + fmt.format(Instant.ofEpochMilli(nowMs + days * 86_400_000))
        FOLLOWED_LEAGUES.map { league ->
            async {
                runCatching { scoreboard(league, range) }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
            .filter { m -> matchesFollowed(m, follow) && m.state != "post" }
            .distinctBy { it.id }
            .sortedBy { it.startMs }
    }

    private suspend fun scoreboard(league: League, range: String): List<Match> = withContext(Dispatchers.IO) {
        val url = "$base${league.espnId}/scoreboard?dates=$range&limit=200"
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return@use emptyList()
            json.decodeFromString<Board>(r.body?.string().orEmpty()).events.mapNotNull { e ->
                val comp = e.competitions.firstOrNull() ?: return@mapNotNull null
                val home = comp.competitors.firstOrNull { it.homeAway == "home" } ?: return@mapNotNull null
                val away = comp.competitors.firstOrNull { it.homeAway == "away" } ?: return@mapNotNull null
                val start = runCatching { Instant.parse(e.date.let { if (it.length == 17) it.dropLast(1) + ":00Z" else it }).toEpochMilli() }.getOrNull() ?: return@mapNotNull null
                val state = e.status?.type?.state ?: "pre"
                Match(
                    id = e.id,
                    league = league,
                    home = home.team.shortDisplayName ?: home.team.displayName,
                    away = away.team.shortDisplayName ?: away.team.displayName,
                    startMs = start,
                    state = state,
                    score = if (state != "pre") "${home.score ?: "0"}-${away.score ?: "0"}" else null,
                )
            }
        }
    }
}

fun matchesFollowed(m: Match, follow: List<String>): Boolean = follow.any { f ->
    val t = f.trim().lowercase()
    t.isNotEmpty() && (m.home.lowercase().contains(t) || m.away.lowercase().contains(t) || m.league.name.lowercase().contains(t))
}

@Serializable
private data class Board(val events: List<Event> = emptyList())

@Serializable
private data class Event(val id: String, val date: String, val status: Status? = null, val competitions: List<Competition> = emptyList())

@Serializable
private data class Status(val type: StatusType? = null)

@Serializable
private data class StatusType(val state: String? = null)

@Serializable
private data class Competition(val competitors: List<Competitor> = emptyList())

@Serializable
private data class Competitor(val homeAway: String = "", val score: String? = null, val team: Team)

@Serializable
private data class Team(val displayName: String = "", val shortDisplayName: String? = null)
