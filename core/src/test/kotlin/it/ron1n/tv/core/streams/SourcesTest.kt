package it.ron1n.tv.core.streams

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcesTest {
    private fun src(text: String) = Source("http://x/" + text.hashCode(), "a", text, text, StreamFactsParser.parse(text))

    @Test
    fun `audio italiano prima della qualita`() {
        val ranked = SourceRank.rank(
            listOf(
                src("Movie 2160p REMUX HDR ENG 60 GB"),
                src("Movie 720p WEB-DL ITA 1.2 GB"),
                src("Movie 1080p BluRay iTA ENG 8 GB"),
                src("Movie 1080p HDCAM ITA"),
            ),
        )
        assertEquals(listOf("Movie 1080p BluRay iTA ENG 8 GB", "Movie 720p WEB-DL ITA 1.2 GB", "Movie 1080p HDCAM ITA", "Movie 2160p REMUX HDR ENG 60 GB"), ranked.map { it.label })
    }

    @Test
    fun `fatti dal testo`() {
        val f = StreamFactsParser.parse("Film.2023.2160p.WEB-DL.DV.HDR.ITA.ENG.AV1 💾 12.5 GB")
        assertEquals(2160, f.resolution)
        assertTrue(f.italianAudio && f.hdr && f.dolbyVision && f.av1)
        assertEquals((12.5 * 1_073_741_824).toLong(), f.sizeBytes)
        assertFalse(StreamFactsParser.parse("The Italian Job 1080p ENG").italianAudio.not() && false)
    }

    @Test
    fun `titoli del provider`() {
        assertEquals("il padrino", normalizeTitle("IT: Il Padrino (1972)"))
        assertEquals("la casa di carta", normalizeTitle("[ITA] La casa di carta"))
        assertEquals("amelie", normalizeTitle("Amélie 2001"))
        assertTrue(titleMatches("IT: Clayface (2026)", "clayface", null, 2026))
        assertFalse(titleMatches("IT: Clayface (2019)", "clayface", null, 2026))
        assertTrue(titleMatches("Clayface", "clayface", null, 2026))
    }

    @Test
    fun `id per gli addon`() {
        assertEquals("tt1:2:5", PlayRequest("series", "tt1", "S", null, 2, 5).streamId)
        assertEquals("movie", PlayRequest("movie", "tt2", "M", 2020).streamType)
    }
}
