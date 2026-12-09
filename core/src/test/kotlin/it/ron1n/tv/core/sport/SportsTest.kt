package it.ron1n.tv.core.sport

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class SportsTest {
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when {
                request.path!!.startsWith("/ita.1/") -> MockResponse().setBody(
                    """{"events":[
                    {"id":"1","date":"2026-12-12T19:45Z","status":{"type":{"state":"pre"}},"competitions":[{"competitors":[{"homeAway":"home","team":{"displayName":"SSC Napoli","shortDisplayName":"Napoli"}},{"homeAway":"away","team":{"displayName":"Inter"}}]}]},
                    {"id":"2","date":"2026-12-12T17:00Z","status":{"type":{"state":"pre"}},"competitions":[{"competitors":[{"homeAway":"home","team":{"displayName":"Lecce"}},{"homeAway":"away","team":{"displayName":"Torino"}}]}]},
                    {"id":"3","date":"2026-12-07T17:00Z","status":{"type":{"state":"post"}},"competitions":[{"competitors":[{"homeAway":"home","team":{"displayName":"Napoli"}},{"homeAway":"away","team":{"displayName":"Roma"}}]}]}]}""",
                )
                else -> MockResponse().setBody("""{"events":[]}""")
            }
        }
        start()
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `partite delle squadre seguite, niente di finito`() = runTest {
        val client = SportsClient(base = server.url("/").toString())
        val now = Instant.parse("2026-12-08T12:00:00Z").toEpochMilli()
        assertEquals(listOf("Napoli – Inter"), client.upcoming(listOf("Napoli"), now).map { it.title })
        assertEquals(listOf("Lecce – Torino", "Napoli – Inter"), client.upcoming(listOf("Serie A"), now).map { it.title })
        assertEquals(listOf("DAZN", "Sky Sport Calcio", "Sky Sport"), client.upcoming(listOf("napoli"), now).single().league.italianChannels)
    }
}
