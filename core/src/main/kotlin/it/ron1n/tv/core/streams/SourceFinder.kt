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
    /** Indice dei film del provider su disco (titolo normalizzato → id), se c'è: evita di rileggere 36 MB. */
    private val vodIndexFile: java.io.File? = null,
    /** Altre fonti (i plugin di Nuvio, che vivono nell'app). */
    private val extraSources: suspend (PlayRequest) -> List<Source> = { emptyList() },
    /** Diario senza indirizzi né credenziali: solo nomi e conteggi. */
    private val log: (String) -> Unit = {},
) {
    private val manifests = mutableMapOf<String, AddonManifest?>()
    private val manifestLock = Mutex()
    private val vodCache = java.util.concurrent.ConcurrentHashMap<String, List<VodItem>>()
    @Volatile private var vodCategories: Map<String, String>? = null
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
                        .also { list -> log("${manifest.name}: ${raw.size} fonti, ${list.count { !it.isTorrent }} dirette, ${list.count { it.isTorrent }} torrent") }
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

    internal fun toSource(s: AddonStream, addonName: String): Source? {
        val text = listOfNotNull(s.name, s.title, s.description, s.behaviorHints?.filename).joinToString(" ")
        val label = s.name?.lines()?.joinToString(" ")?.trim()?.ifBlank { null } ?: addonName
        val detail = (s.title ?: s.description ?: s.behaviorHints?.filename).orEmpty().trim()
        val facts = StreamFactsParser.parse(text, s.behaviorHints?.videoSize)
        s.url?.takeIf { it.startsWith("http") }?.let { url ->
            return Source(url, addonName, label, detail, facts, s.behaviorHints?.bingeGroup)
        }
        // Torrent (come Nuvio): si riproduce in P2P col motore dell'app.
        val hash = s.infoHash?.trim()?.lowercase()?.takeIf { h -> (h.length == 40 || h.length == 64) && h.all { it in '0'..'9' || it in 'a'..'f' } }
            ?: return null
        return Source(
            url = "torrent:$hash",
            origin = addonName,
            label = label,
            detail = detail,
            facts = facts,
            bingeGroup = s.behaviorHints?.bingeGroup,
            infoHash = hash,
            fileIdx = s.fileIdx,
            trackers = s.sources.orEmpty().filter { it.startsWith("tracker:") }.map { it.removePrefix("tracker:") },
        )
    }

    private suspend fun iptvSources(req: PlayRequest): List<Source> {
        val client = xtream() ?: return emptyList<Source>().also { log("IPTV non configurato") }
        val wanted = normalizeTitle(req.name)
        if (wanted.isBlank()) return emptyList()
        return if (!req.isEpisode) {
            // Il catalogo film non si tiene in memoria: c'è un indice su disco (costruito in sottofondo); senza,
            // si legge a pezzi tenendo solo i titoli giusti, con un filtro veloce prima della normalizzazione.
            val items = vodCache[wanted]
                ?: vodIndexFile?.takeIf { it.exists() }?.let { VodIndex.search(it, wanted, req.year) }
                ?: run {
                    val key = wanted.split(' ').maxByOrNull { it.length }.orEmpty()
                    client.vodMatching { it.name.contains(key, ignoreCase = true) && titleMatches(it.name, wanted, it.year, req.year) }
                }.also { vodCache[wanted] = it }
            val categories = vodCategories ?: runCatching { client.vodCategories() }.getOrDefault(emptyMap()).also { vodCategories = it }
            coroutineScope {
                items.take(4).also { log("IPTV film: ${it.size} abbinati a \"$wanted\"") }.map { item ->
                    async {
                        // Come Nuvio: categoria (qualità), durata, bitrate e peso stimato, contenitore.
                        val info = client.vodInfo(item.streamId)
                        val category = item.categoryId?.let { categories[it] }.orEmpty()
                        val size = if (info?.bitrateKbps != null && info.durationSecs != null) info.bitrateKbps * 1000 / 8 * info.durationSecs else null
                        val facts = StreamFactsParser.parse("${item.name} $category ita", size)
                        val detail = listOfNotNull(
                            item.name,
                            info?.durationSecs?.let { "%dh %02dm".format(it / 3600, it / 60 % 60) },
                            info?.bitrateKbps?.let { "%.1f Mbps".format(it / 1000.0) },
                            item.extension.uppercase(),
                        ).joinToString(" · ")
                        Source(client.movieUrl(item), "IPTV", "On Demand" + (if (category.isNotBlank()) " · $category" else ""), detail, facts)
                    }
                }.map { it.await() }
                    // Lo stesso film in più categorie del provider è lo stesso file: una riga sola.
                    .distinctBy { it.detail }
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
    } catch (e: Throwable) {
        log("errore: ${e.javaClass.simpleName}")
        null
    }
}

/** Il titolo ridotto all'osso per confrontarlo: minuscole, senza accenti, prefissi del provider e anno. */
fun normalizeTitle(raw: String): String {
    var t = raw.lowercase()
    t = t.replace(Regex("""^\s*(\[[^]]*]|\|[^|]*\||[a-z]{2,3}\s*[:|-])\s*"""), "") // "IT: ", "[ITA] ", "|IT| "
    t = t.replace(Regex("""\((19|20)\d{2}\)|\b(19|20)\d{2}\s*$"""), "")
    if (t.any { it.code > 127 }) t = Normalizer.normalize(t, Normalizer.Form.NFD).replace(MARKS, "")
    t = t.replace("&", " e ").replace(Regex("""[^a-z0-9]+"""), " ").trim()
    return t
}

private val YEAR = Regex("""(19|20)\d{2}""")
private val MARKS = Regex("""\p{Mn}+""")

fun titleMatches(candidate: String, wanted: String, candidateYear: Int?, wantedYear: Int?): Boolean {
    if (normalizeTitle(candidate) != wanted) return false
    val year = candidateYear ?: YEAR.findAll(candidate).lastOrNull()?.value?.toIntOrNull()
    return wantedYear == null || year == null || kotlin.math.abs(year - wantedYear) <= 1
}

/**
 * Indice compatto del catalogo film del provider: una riga per film, "titolo normalizzato\tanno\tid\testensione\tnome".
 * Si costruisce una volta (in sottofondo, il catalogo è grande) e poi la ricerca è una lettura veloce del file.
 */
object VodIndex {
    suspend fun build(client: XtreamClient, file: java.io.File) {
        val tmp = java.io.File(file.parentFile, file.name + ".tmp")
        tmp.bufferedWriter().use { out ->
            client.vodMatching { item ->
                val n = normalizeTitle(item.name)
                val y = item.year ?: YEAR.findAll(item.name).lastOrNull()?.value?.toIntOrNull()
                out.write("$n\t${y ?: ""}\t${item.streamId}\t${item.extension}\t${item.name.replace('\t', ' ').replace('\n', ' ')}\t${item.categoryId.orEmpty()}\n")
                false
            }
        }
        tmp.renameTo(file)
    }

    fun search(file: java.io.File, wanted: String, wantedYear: Int?): List<VodItem> =
        file.bufferedReader().useLines { lines ->
            lines.filter { it.startsWith(wanted + "\t") }
                .mapNotNull { line ->
                    val p = line.split('\t')
                    if (p.size < 5 || p[0] != wanted) return@mapNotNull null
                    val year = p[1].toIntOrNull()
                    if (wantedYear != null && year != null && kotlin.math.abs(year - wantedYear) > 1) return@mapNotNull null
                    VodItem(p[2].toLongOrNull() ?: return@mapNotNull null, p[4], p[3], year, null, p.getOrNull(5)?.ifBlank { null })
                }
                .take(5)
                .toList()
        }
}
