package it.ron1n.tv.core.streams

import it.ron1n.tv.core.addons.AddonClient
import it.ron1n.tv.core.addons.AddonManifest
import it.ron1n.tv.core.addons.addonBaseUrl
import it.ron1n.tv.core.iptv.SeriesItem
import it.ron1n.tv.core.iptv.VodItem
import it.ron1n.tv.core.iptv.XtreamClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer

/** Cosa si vuole vedere: un film, o un episodio di una serie. */
data class PlayRequest(
    val type: String,
    val id: String,
    val name: String,
    val year: Int?,
    val season: Int? = null,
    val episode: Int? = null,
    /** L'id TMDB, che i plugin di Nuvio vogliono (da Cinemeta o da TMDB). */
    val tmdbId: String? = null,
) {
    val isEpisode get() = season != null && episode != null
    /** L'id che gli addon vogliono: per gli episodi "tt…:stagione:episodio". */
    val streamId get() = if (isEpisode) "$id:$season:$episode" else id
    val streamType get() = if (isEpisode || type == "series") "series" else "movie"
}

/**
 * Raccoglie le fonti per un titolo: gli addon dell'account che offrono "stream" (solo link diretti:
 * niente torrent, fuori dal perimetro) e il VOD del provider IPTV, abbinato per titolo e anno.
 * Ogni addon ha un tempo massimo: chi non risponde non blocca gli altri.
 */
class SourceFinder(
    private val addons: AddonClient,
    private val addonUrls: suspend () -> List<String>,
    private val xtream: () -> XtreamClient?,
    private val addonTimeoutMs: Long = 12_000,
    /** Altre fonti (i plugin di Nuvio, che vivono nell'app). */
    private val extraSources: suspend (PlayRequest) -> List<Source> = { emptyList() },
    /** Diario senza indirizzi né credenziali: solo nomi e conteggi. */
    private val log: (String) -> Unit = {},
) {
    private val manifests = mutableMapOf<String, AddonManifest?>()
    private val manifestLock = Mutex()
    private var vod: List<VodItem>? = null
    private var series: List<SeriesItem>? = null
    private val vodLock = Mutex()

    suspend fun find(req: PlayRequest): List<Source> = coroutineScope {
        val urls = addonUrls()
        val fromAddons = urls.map { url ->
            async {
                safely {
                    val manifest = manifest(url) ?: return@safely emptyList<Source>().also { log("addon senza manifest") }
                    if (!manifest.serves("stream", req.streamType, req.streamId)) return@safely emptyList<Source>().also { log("${manifest.name}: niente stream per ${req.streamType}") }
                    val raw = withTimeoutOrNull(addonTimeoutMs) { addons.streams(url, req.streamType, req.streamId) }.orEmpty()
                    raw.mapNotNull { toSource(it, manifest.name) }
                        .also { log("${manifest.name}: ${raw.size} fonti, ${it.size} dirette (torrent esclusi)") }
                }.orEmpty()
            }
        }
        val fromIptv = async { safely { iptvSources(req) }.orEmpty() }
        val fromPlugins = async { safely { extraSources(req) }.orEmpty() }
        SourceRank.rank(fromAddons.awaitAll().flatten() + fromIptv.await() + fromPlugins.await())
    }

    private suspend fun manifest(url: String): AddonManifest? = manifestLock.withLock {
        val key = addonBaseUrl(url)
        if (!manifests.containsKey(key)) manifests[key] = safely { addons.manifest(url) }
        manifests[key]
    }

    private fun toSource(s: AddonStream, addonName: String): Source? {
        val url = s.url?.takeIf { it.startsWith("http") } ?: return null
        val text = listOfNotNull(s.name, s.title, s.description, s.behaviorHints?.filename).joinToString(" ")
        val label = s.name?.lines()?.joinToString(" ")?.trim()?.ifBlank { null } ?: addonName
        val detail = (s.title ?: s.description ?: s.behaviorHints?.filename).orEmpty().trim()
        return Source(url, addonName, label, detail, StreamFactsParser.parse(text, s.behaviorHints?.videoSize), s.behaviorHints?.bingeGroup)
    }

    private suspend fun iptvSources(req: PlayRequest): List<Source> {
        val client = xtream() ?: return emptyList<Source>().also { log("IPTV non configurato") }
        val wanted = normalizeTitle(req.name)
        if (wanted.isBlank()) return emptyList()
        return if (!req.isEpisode) {
            val items = vodLock.withLock { vod ?: client.vodStreams().also { vod = it } }
            items.filter { titleMatches(it.name, wanted, it.year, req.year) }.take(3).also { log("IPTV film: ${items.size} in catalogo, ${it.size} abbinati a \"$wanted\"") }.map { item ->
                Source(client.movieUrl(item), "IPTV", "On Demand", item.name, StreamFactsParser.parse(item.name + " ita"))
            }
        } else {
            val shows = vodLock.withLock { series ?: client.series().also { series = it } }
            val show = shows.firstOrNull { titleMatches(it.name, wanted, it.year, req.year) } ?: return emptyList<Source>().also { log("IPTV serie: nessun abbinamento a \"$wanted\" su ${shows.size}") }
            client.seriesEpisodes(show.seriesId)
                .filter { it.season == req.season && it.episode == req.episode }
                .map { ep -> Source(client.episodeUrl(ep), "IPTV", "On Demand", "${show.name} · S${ep.season}E${ep.episode}", StreamFactsParser.parse(show.name + " ita")) }
        }
    }

    private suspend fun <T> safely(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}

/** Il titolo ridotto all'osso per confrontarlo: minuscole, senza accenti, prefissi del provider e anno. */
fun normalizeTitle(raw: String): String {
    var t = raw.lowercase()
    t = t.replace(Regex("""^\s*(\[[^]]*]|\|[^|]*\||[a-z]{2,3}\s*[:|-])\s*"""), "") // "IT: ", "[ITA] ", "|IT| "
    t = t.replace(Regex("""\((19|20)\d{2}\)|\b(19|20)\d{2}\s*$"""), "")
    t = Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("""\p{Mn}+"""), "")
    t = t.replace("&", " e ").replace(Regex("""[^a-z0-9]+"""), " ").trim()
    return t
}

private val YEAR = Regex("""(19|20)\d{2}""")

fun titleMatches(candidate: String, wanted: String, candidateYear: Int?, wantedYear: Int?): Boolean {
    if (normalizeTitle(candidate) != wanted) return false
    val year = candidateYear ?: YEAR.findAll(candidate).lastOrNull()?.value?.toIntOrNull()
    return wantedYear == null || year == null || kotlin.math.abs(year - wantedYear) <= 1
}
