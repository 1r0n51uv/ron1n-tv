package it.ron1n.tv.core.streams

import it.ron1n.tv.core.addons.AddonClient
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Una fonte torrent come la dà IlCorsaroViola (risposta vera, accorciata): diventa una fonte P2P con tracker. */
class TorrentSourcesTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    private val icv = """
        {"name":"IL 🏴‍☠️ 🔮 [🧲] [⏬]\n2160p",
         "title":"🎬 Missione.-.Salvare.il.Natale.(2026).2160p.HDR.10bit.x265.DDP5.1.ITA-ENG-FRE-POR.AllSubs.MTRx.mkv\n💾 3.83 GB\n🗣️ 🇮🇹 🇬🇧 🇫🇷 🇵🇹\n🎞️ HEVC 10bit HLG 3.5Mb/s | 🔊 ITA DD+ 5.1 256k\n🔗 💾 Torrentio 👥 106",
         "infoHash":"4f1225322c363bc7458a0e20ceb1e624fd8a8135",
         "fileIdx":0,
         "sources":["dht:4f1225322c363bc7458a0e20ceb1e624fd8a8135","tracker:udp://tracker.opentrackr.org:1337/announce"],
         "behaviorHints":{"bingeGroup":"icv|p2p|2160p|SDR","notWebReady":true,"videoSize":3834980266,"filename":"Missione.mkv"}}
    """.trimIndent()

    @Test
    fun torrent_di_icv_diventa_fonte_p2p() {
        val stream = json.decodeFromString(AddonStream.serializer(), icv)
        val finder = SourceFinder(AddonClient(), { emptyList() }, { null })
        val s = assertNotNull(finder.toSource(stream, "IlCorsaroViola")).let { finder.toSource(stream, "IlCorsaroViola")!! }
        assertTrue(s.isTorrent)
        assertEquals("4f1225322c363bc7458a0e20ceb1e624fd8a8135", s.infoHash)
        assertEquals(0, s.fileIdx)
        assertEquals(listOf("udp://tracker.opentrackr.org:1337/announce"), s.trackers)
        assertTrue(s.facts.italianAudio)
        assertEquals(2160, s.facts.resolution)
        assertEquals(3834980266L, s.facts.sizeBytes)
        assertTrue(s.detail.contains("👥 106"))
    }
}
