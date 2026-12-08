package it.ron1n.tv.core.addons

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCatalogsTest {
    private val server = MockWebServer()
    private val routes = mutableMapOf<String, MockResponse>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                routes[request.path.orEmpty()] ?: MockResponse().setResponseCode(404)
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun on(path: String, body: String, code: Int = 200) {
        routes[path] = MockResponse().setResponseCode(code).setBody(body)
    }

    private fun url(path: String) = server.url(path).toString()

    private val cinemeta = """{"id":"com.linvo.cinemeta","name":"Cinemeta","version":"3","catalogs":[
        {"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre"},{"name":"skip"}]},
        {"type":"movie","id":"year","name":"New","extra":[{"name":"genre","isRequired":true}]},
        {"type":"movie","id":"imdbRating","name":"Featured"},
        {"type":"series","id":"top","name":"Popular"},
        {"type":"movie","id":"search","name":"Search","extraRequired":["search"]}]}"""

    @Test
    fun `righe dai cataloghi aperti, nell'ordine degli addon e del manifest`() = runTest {
        on("/cm/manifest.json", cinemeta)
        on("/cm/catalog/movie/top.json", """{"metas":[{"id":"tt1","type":"movie","name":"Uno","poster":"p1"},{"id":"tt1","type":"movie","name":"Uno"},{"id":"tt2","type":"movie","name":""}]}""")
        on("/cm/catalog/movie/imdbRating.json", """{"metas":[{"id":"tt3","type":"movie","name":"Tre"}]}""")
        on("/cm/catalog/series/top.json", """{"metas":[]}""")
        on("/other/manifest.json", """{"id":"x","name":"Altro","catalogs":[{"type":"movie","id":"hot","name":"Caldi"}]}""")
        on("/other/catalog/movie/hot.json", """{"metas":[{"id":"tt9","type":"movie","name":"Nove","extraField":1}]}""")

        val home = HomeCatalogs(AddonClient())
        val catalogs = home.catalogs(listOf(url("/cm/manifest.json"), url("/other"), url("/broken/manifest.json")))
        assertEquals(listOf("top", "imdbRating", "top", "hot"), catalogs.map { it.catalog.id })

        val rows = home.rows(catalogs)
        assertEquals(listOf("Film popolari", "Film più votati", "Caldi · Film"), rows.map { it.title })
        assertEquals(listOf("tt1"), rows[0].items.map { it.id })
        assertEquals("Altro", rows[2].addonName)
    }

    @Test
    fun `ricerca nei cataloghi che la accettano`() = runTest {
        on("/cm/manifest.json", cinemeta)
        on("/cm/catalog/movie/search/search=il%20padrino.json", """{"metas":[{"id":"tt68646","type":"movie","name":"Il padrino"}]}""")
        val home = HomeCatalogs(AddonClient())
        val catalogs = home.searchCatalogs(listOf(url("/cm/manifest.json")))
        assertEquals(listOf("search"), catalogs.map { it.catalog.id })

        val rows = home.search(catalogs, " il padrino ")
        assertEquals("Film · Cinemeta", rows.single().title)
        assertEquals(listOf("tt68646"), rows.single().items.map { it.id })
        assertTrue(home.search(catalogs, "  ").isEmpty())
    }

    @Test
    fun `la query dell'addon resta sulle chiamate`() = runTest {
        on("/cfg/manifest.json?token=abc", """{"id":"c","name":"C","catalogs":[{"type":"series","id":"s","name":"S"}]}""")
        on("/cfg/catalog/series/s.json?token=abc", """{"metas":[{"id":"a","type":"series","name":"A"}]}""")

        val home = HomeCatalogs(AddonClient())
        val rows = home.rows(home.catalogs(listOf(url("/cfg/manifest.json") + "?token=abc")))
        assertEquals("S · Serie", rows.single().title)
    }

    @Test
    fun `indirizzo base`() {
        assertEquals("https://a.b/x", addonBaseUrl(" https://a.b/x/manifest.json "))
        assertEquals("https://a.b/x", addonBaseUrl("https://a.b/x/"))
        assertEquals("https://a.b/x", addonBaseUrl("https://a.b/x/manifest.json?k=1"))
        assertTrue(AddonCatalog("movie", "top").opensWithoutExtras)
    }
}
