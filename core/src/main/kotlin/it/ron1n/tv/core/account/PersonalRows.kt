package it.ron1n.tv.core.account

import it.ron1n.tv.core.addons.AddonClient
import it.ron1n.tv.core.addons.CINEMETA_URL
import it.ron1n.tv.core.addons.CatalogRow
import it.ron1n.tv.core.addons.MetaDetail
import it.ron1n.tv.core.addons.MetaPreview
import it.ron1n.tv.core.nuvio.LibraryEntry
import it.ron1n.tv.core.nuvio.NuvioAccount
import it.ron1n.tv.core.nuvio.NuvioClient
import it.ron1n.tv.core.nuvio.WatchProgressEntry
import it.ron1n.tv.core.nuvio.parseTimestampMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

const val COMPLETED_THRESHOLD = 0.90f
private const val DAY_MS = 24 * 60 * 60 * 1000L

/**
 * Le righe personali della Home, dall'account Nuvio: Continua a guardare (avanzamenti), Nuovi episodi
 * (ultimi 7 giorni) e In arrivo questa settimana (prossimi 7 giorni) per le serie in libreria. Nomi,
 * copertine ed episodi vengono dai metadati (Cinemeta), come fa Nuvio. Righe vuote: non ci sono.
 */
class PersonalRows(
    private val client: NuvioClient,
    private val account: NuvioAccount,
    private val addons: AddonClient,
    private val metaAddonUrl: String = CINEMETA_URL,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val maxParallel: Int = 4,
    /** Traduzione dei metadati (TMDB in italiano), se configurata. */
    private val translate: suspend (MetaDetail) -> MetaDetail = { it },
) {
    suspend fun load(): List<CatalogRow> = coroutineScope {
        val progressAsync = async { safely { account.withToken { client.watchProgress(it) } }.orEmpty() }
        val libraryAsync = async { safely { account.withToken { client.library(it) } }.orEmpty() }
        val continueEntries = continueWatching(progressAsync.await())
        val library = libraryAsync.await()
        val series = library.filter { isSeries(it.contentType) }.take(40)

        val wanted = (continueEntries.map { it.contentType to it.contentId } + series.map { it.contentType to it.contentId }).distinct()
        val gate = Semaphore(maxParallel)
        val metas = wanted.map { (type, id) ->
            async { gate.withPermit { id to safely { addons.meta(metaAddonUrl, metaType(type), id)?.let { translate(it) } } } }
        }.awaitAll().toMap()
        val byId = library.associateBy { it.contentId }

        val now = nowMs()
        val rows = mutableListOf<CatalogRow>()
        continueEntries.mapNotNull { entry -> continueCard(entry, metas[entry.contentId], byId[entry.contentId]) }
            .takeIf { it.isNotEmpty() }
            ?.let { rows += CatalogRow("me:continue", "Continua a guardare", "Nuvio", it, wide = true) }
        episodeCards(series, metas, from = now - 7 * DAY_MS, to = now, upcoming = false)
            .takeIf { it.isNotEmpty() }
            ?.let { rows += CatalogRow("me:new", "Nuovi episodi", "Nuvio", it) }
        episodeCards(series, metas, from = now, to = now + 7 * DAY_MS, upcoming = true)
            .takeIf { it.isNotEmpty() }
            ?.let { rows += CatalogRow("me:upcoming", "In arrivo questa settimana", "Nuvio", it) }
        rows
    }

    private fun continueCard(entry: WatchProgressEntry, meta: MetaDetail?, saved: LibraryEntry?): MetaPreview? {
        val name = meta?.name?.takeIf { it.isNotBlank() } ?: saved?.name?.takeIf { it.isNotBlank() } ?: return null
        val subtitle = if (entry.season != null && entry.episode != null) "S${entry.season} E${entry.episode}" else null
        val ep = meta?.videos?.firstOrNull { it.season == entry.season && it.episode == entry.episode }
        return MetaPreview(
            id = entry.contentId,
            type = entry.contentType,
            name = name,
            poster = meta?.poster ?: saved?.poster,
            background = ep?.thumbnail ?: meta?.background ?: saved?.background,
            subtitle = subtitle,
            progress = entry.fraction,
            logo = meta?.logo,
            description = ep?.overview ?: ep?.description ?: meta?.description,
            genres = meta?.genres.orEmpty(),
            releaseInfo = meta?.releaseInfo,
            imdbRating = meta?.imdbRating,
            season = entry.season,
            episode = entry.episode,
            resumeMs = entry.position,
            remainingMs = (entry.duration - entry.position).coerceAtLeast(0),
            episodeTitle = ep?.name ?: ep?.title,
        )
    }

    private fun episodeCards(
        series: List<LibraryEntry>,
        metas: Map<String, MetaDetail?>,
        from: Long,
        to: Long,
        upcoming: Boolean,
    ): List<MetaPreview> =
        series.mapNotNull { saved ->
            val meta = metas[saved.contentId] ?: return@mapNotNull null
            val episode = episodeInWindow(meta, from, to, upcoming) ?: return@mapNotNull null
            val at = parseTimestampMs(episode.released) ?: return@mapNotNull null
            val label = buildString {
                if (episode.season != null && episode.episode != null) append("S${episode.season} E${episode.episode}")
                if (upcoming) {
                    if (isNotEmpty()) append(" · ")
                    append(dayLabel(at))
                }
            }
            at to MetaPreview(
                id = saved.contentId,
                type = saved.contentType,
                name = meta.name.ifBlank { saved.name },
                poster = meta.poster ?: saved.poster,
                background = episode.thumbnail ?: meta.background,
                subtitle = label.ifBlank { null },
                logo = meta.logo,
                description = episode.overview ?: episode.description ?: meta.description,
                genres = meta.genres,
                releaseInfo = meta.releaseInfo,
                imdbRating = meta.imdbRating,
                season = episode.season,
                episode = episode.episode,
                episodeTitle = episode.name ?: episode.title,
            )
        }
            .sortedBy { (at, _) -> if (upcoming) at else -at }
            .map { it.second }

    private fun dayLabel(atMs: Long): String {
        val day = Instant.ofEpochMilli(atMs).atZone(zone)
        return day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN) + " " + day.dayOfMonth
    }

    private suspend fun <T> safely(block: suspend () -> T?): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        null
    }
}

/**
 * Continua a guardare, come in Nuvio: l'ultimo avanzamento per chiave; per le serie solo l'episodio più
 * recente; niente di finito (oltre il 90%) né di mai iniziato; il più recente prima.
 */
fun continueWatching(entries: List<WatchProgressEntry>, limit: Int = 20): List<WatchProgressEntry> {
    val latestByKey = entries
        .groupBy { it.progressKey.ifBlank { it.contentId + ":" + it.videoId } }
        .mapValues { (_, list) -> list.maxBy { it.lastWatched } }
        .values
    return latestByKey
        .groupBy { it.contentId }
        .mapValues { (_, list) -> list.maxBy { it.lastWatched } }
        .values
        .filter { it.position > 0 && it.fraction < COMPLETED_THRESHOLD }
        .sortedByDescending { it.lastWatched }
        .take(limit)
}

/** L'episodio uscito (o in uscita) nella finestra; il più recente per i nuovi, il più vicino per gli in arrivo. */
fun episodeInWindow(meta: MetaDetail, from: Long, to: Long, upcoming: Boolean) =
    meta.videos
        .filter { (it.season ?: 0) > 0 }
        .mapNotNull { v -> parseTimestampMs(v.released)?.let { it to v } }
        .filter { (at, _) -> if (upcoming) at > from && at <= to else at in from..to }
        .let { list -> if (upcoming) list.minByOrNull { it.first } else list.maxByOrNull { it.first } }
        ?.second

private fun isSeries(type: String) = type.lowercase() in setOf("series", "tv", "show")

private fun metaType(type: String) = if (isSeries(type)) "series" else "movie"
