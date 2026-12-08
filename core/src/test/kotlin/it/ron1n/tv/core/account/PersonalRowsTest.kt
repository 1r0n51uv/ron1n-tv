package it.ron1n.tv.core.account

import it.ron1n.tv.core.addons.MetaDetail
import it.ron1n.tv.core.addons.MetaVideo
import it.ron1n.tv.core.nuvio.WatchProgressEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class PersonalRowsTest {
    private fun p(id: String, key: String, pos: Long, dur: Long, at: Long, s: Int? = null, e: Int? = null, type: String = "movie") =
        WatchProgressEntry(contentId = id, contentType = type, videoId = key, season = s, episode = e, position = pos, duration = dur, lastWatched = at, progressKey = key)

    @Test
    fun `continua a guardare come in Nuvio`() {
        val rows = continueWatching(
            listOf(
                p("film-a", "film-a", 600, 6000, 10),
                p("film-a", "film-a", 1200, 6000, 20), // più recente, stessa chiave
                p("film-finito", "film-finito", 5500, 6000, 30), // oltre il 90%
                p("film-mai", "film-mai", 0, 6000, 40), // mai iniziato
                p("serie", "serie:1:1", 100, 3000, 50, 1, 1, "series"),
                p("serie", "serie:1:2", 200, 3000, 60, 1, 2, "series"), // episodio più recente
            ),
        )
        assertEquals(listOf("serie" to 2, "film-a" to null), rows.map { it.contentId to it.episode })
        assertEquals(1200L, rows[1].position)
    }

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private val meta = MetaDetail(
        id = "tt1", type = "series", name = "Serie",
        videos = listOf(
            MetaVideo(season = 0, episode = 1, released = "2026-12-07T00:00:00.000Z"), // speciale, ignorato
            MetaVideo(season = 2, episode = 4, released = "2026-12-01T00:00:00.000Z"),
            MetaVideo(season = 2, episode = 5, released = "2026-12-06T00:00:00.000Z"),
            MetaVideo(season = 2, episode = 6, released = "2026-12-12T00:00:00.000Z"),
            MetaVideo(season = 2, episode = 7, released = "2026-12-19T00:00:00.000Z"),
        ),
    )

    @Test
    fun `nuovi episodi e in arrivo nella settimana`() {
        val now = ms("2026-12-08T12:00:00Z")
        val week = 7 * 24 * 3600 * 1000L
        assertEquals(5, episodeInWindow(meta, now - week, now, upcoming = false)?.episode)
        assertEquals(6, episodeInWindow(meta, now, now + week, upcoming = true)?.episode)
        assertNull(episodeInWindow(meta, ms("2027-01-01T00:00:00Z"), ms("2027-01-08T00:00:00Z"), upcoming = true))
    }
}
