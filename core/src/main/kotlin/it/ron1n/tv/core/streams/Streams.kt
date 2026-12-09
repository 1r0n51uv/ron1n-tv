package it.ron1n.tv.core.streams

import kotlinx.serialization.Serializable

@Serializable
data class StreamHints(
    val filename: String? = null,
    val bingeGroup: String? = null,
    val notWebReady: Boolean = false,
    val videoSize: Long? = null,
)

/** Una fonte come la danno gli addon in stile Stremio. */
@Serializable
data class AddonStream(
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val infoHash: String? = null,
    val externalUrl: String? = null,
    val behaviorHints: StreamHints? = null,
    /** Torrent: il file da aprire dentro il torrent e le fonti ("tracker:udp://…", "dht:…"). */
    val fileIdx: Int? = null,
    val sources: List<String>? = null,
)

@Serializable
internal data class StreamsResponse(val streams: List<AddonStream> = emptyList())

@Serializable
data class AddonSubtitle(val id: String? = null, val url: String = "", val lang: String = "")

@Serializable
internal data class SubtitlesResponse(val subtitles: List<AddonSubtitle> = emptyList())

/** Una fonte pronta per il player, da un addon o dal VOD del provider IPTV. */
data class Source(
    val url: String,
    val origin: String,
    val label: String,
    val detail: String,
    val facts: StreamFacts,
    val bingeGroup: String? = null,
    /** Intestazioni HTTP che la fonte vuole (alcuni plugin le danno). */
    val headers: Map<String, String> = emptyMap(),
    /** Fonte torrent (P2P): si apre col motore di Nuvio, che dà poi un indirizzo locale al player. */
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val trackers: List<String> = emptyList(),
) {
    val isTorrent: Boolean get() = infoHash != null
}

/** Quello che si capisce di una fonte dal suo testo (nome, titolo, file). */
data class StreamFacts(
    val italianAudio: Boolean,
    val multiAudio: Boolean,
    val resolution: Int,
    val sourceRank: Int,
    val hdr: Boolean,
    val dolbyVision: Boolean,
    val av1: Boolean,
    val sizeBytes: Long?,
    val cam: Boolean,
)

object StreamFactsParser {
    private val ITA = Regex("""(?i)(\bita\b|\bitalian[oa]?\b|\bitaliano\b|🇮🇹|\bita[\s._-]*(eng|en)\b|\b(eng|en)[\s._-]*ita\b|\bita\s*ac3|\bita\s*dd)""")
    private val MULTI = Regex("""(?i)\b(multi|dual[\s._-]*audio|multi[\s._-]*audio)\b""")
    private val RES = listOf(
        2160 to Regex("""(?i)\b(2160p|4k|uhd)\b"""),
        1440 to Regex("""(?i)\b1440p\b"""),
        1080 to Regex("""(?i)\b(1080p|fhd|full\s*hd)\b"""),
        720 to Regex("""(?i)\b(720p|hd)\b"""),
        480 to Regex("""(?i)\b(480p|sd|576p)\b"""),
    )
    private val SOURCES = listOf(
        5 to Regex("""(?i)\bremux\b"""),
        4 to Regex("""(?i)\b(bluray|blu-ray|bdrip|brrip)\b"""),
        3 to Regex("""(?i)\b(web-?dl|webdl)\b"""),
        2 to Regex("""(?i)\b(webrip|web)\b"""),
        1 to Regex("""(?i)\b(hdtv|dvdrip|tvrip)\b"""),
    )
    private val CAM = Regex("""(?i)\b(cam|camrip|hdcam|ts|telesync|tc|telecine)\b""")
    private val HDR = Regex("""(?i)\b(hdr10\+?|hdr)\b""")
    private val DV = Regex("""(?i)\b(dv|dovi|dolby[\s._-]*vision)\b""")
    private val AV1 = Regex("""(?i)\bav1\b""")
    private val SIZE = Regex("""(?i)(\d+(?:[.,]\d+)?)\s*(GB|MB|GiB|MiB)""")

    fun parse(text: String, sizeHint: Long? = null): StreamFacts {
        val resolution = RES.firstOrNull { it.second.containsMatchIn(text) }?.first ?: 0
        return StreamFacts(
            italianAudio = ITA.containsMatchIn(text),
            multiAudio = MULTI.containsMatchIn(text),
            resolution = resolution,
            sourceRank = SOURCES.firstOrNull { it.second.containsMatchIn(text) }?.first ?: 0,
            hdr = HDR.containsMatchIn(text),
            dolbyVision = DV.containsMatchIn(text),
            av1 = AV1.containsMatchIn(text),
            sizeBytes = sizeHint ?: SIZE.find(text)?.let { m ->
                val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let null
                val unit = m.groupValues[2].uppercase()
                (n * if (unit.startsWith("G")) 1_073_741_824.0 else 1_048_576.0).toLong()
            },
            cam = CAM.containsMatchIn(text),
        )
    }
}

/**
 * L'ordine delle fonti, il migliore prima (regola decisa con l'utente): 1) audio italiano; 2) la fonte IPTV;
 * 3) risoluzione più alta; 4) dimensione più grande. Poi: niente registrazioni dal cinema né AV1, provenienza,
 * HDR. La scelta fatta a mano nel pannello fonti si ricorda per il titolo e vince su tutto (nell'app).
 */
object SourceRank {
    fun rank(sources: List<Source>): List<Source> = sources.withIndex().sortedWith(
        compareByDescending<IndexedValue<Source>> { it.value.facts.italianAudio }
            .thenByDescending { it.value.origin == "IPTV" }
            .thenBy { if (it.value.facts.cam) 1 else 0 }
            .thenBy { if (it.value.facts.av1) 1 else 0 }
            .thenByDescending { it.value.facts.resolution }
            .thenByDescending { it.value.facts.sizeBytes ?: -1 }
            .thenByDescending { it.value.facts.sourceRank }
            .thenByDescending { it.value.facts.hdr }
            .thenBy { it.index },
    ).map { it.value }
}
