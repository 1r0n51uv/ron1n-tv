package it.ron1n.tv.core.iptv

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.Base64

class XtreamTest {
    private val server = MockWebServer().apply { start() }
    private val config get() = XtreamConfig(server.url("/").toString(), "utente", "segreta")

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `categorie e canali, numeri come testo o numeri, niente adulti`() = runTest {
        server.enqueue(MockResponse().setBody("""[{"category_id":"1","category_name":"Italia"},{"category_id":2,"category_name":" Sport "},{"category_id":"3","category_name":""}]"""))
        server.enqueue(MockResponse().setBody("""[
            {"num":1,"name":"Rai 1","stream_id":"101","stream_icon":"http://x/rai1.png","category_id":"1","epg_channel_id":"rai1.it","tv_archive":1,"tv_archive_duration":"7"},
            {"num":"2","name":"Sky Sport","stream_id":102,"stream_icon":"","category_ids":[2,"1"],"tv_archive":0},
            {"num":3,"name":"XXX","stream_id":103,"is_adult":"1","category_id":"1"}]"""))
        val client = XtreamClient(config)

        assertEquals(listOf("Italia", "Sport"), client.liveCategories().map { it.name })
        val channels = client.liveChannels()
        assertEquals(listOf("Rai 1", "Sky Sport"), channels.map { it.name })
        assertEquals(7, channels[0].catchupDays)
        assertEquals(listOf("2", "1"), channels[1].categoryIds)
        assertEquals(null, channels[1].logo)

        val first = server.takeRequest()
        assertEquals("/player_api.php?username=utente&password=segreta&action=get_live_categories", first.path)
    }

    @Test
    fun `guida breve in base64 e indirizzo dello stream`() = runTest {
        val b = { s: String -> Base64.getEncoder().encodeToString(s.toByteArray()) }
        server.enqueue(MockResponse().setBody("""{"epg_listings":[{"title":"${b("Tg1")}","description":"${b("Notizie")}","start_timestamp":"1000","stop_timestamp":2000}]}"""))
        val client = XtreamClient(config)

        val epg = client.shortEpg(101).single()
        assertEquals("Tg1", epg.title)
        assertEquals(1_000_000L, epg.startMs)
        assertEquals("Notizie", epg.description)
        assertEquals(config.baseUrl + "/live/utente/segreta/101.m3u8", client.liveUrl(101))
        assertFalse(config.toString().contains("segreta"))
    }
}
