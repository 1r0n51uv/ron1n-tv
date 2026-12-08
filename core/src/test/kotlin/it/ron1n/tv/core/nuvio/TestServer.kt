package it.ron1n.tv.core.nuvio

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.ConcurrentLinkedQueue

const val ANON_KEY = "anon-test-key"

/** Un finto backend Nuvio: risposte in coda per percorso, richieste registrate. */
class FakeNuvio {
    val server = MockWebServer()
    private val queues = mutableMapOf<String, ConcurrentLinkedQueue<MockResponse>>()
    val requests = ConcurrentLinkedQueue<RecordedRequest>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val path = request.path.orEmpty()
                return queues[path]?.poll() ?: MockResponse().setResponseCode(404).setBody("""{"message":"no fake for $path"}""")
            }
        }
        server.start()
    }

    fun on(path: String, code: Int = 200, body: String) {
        queues.getOrPut(path) { ConcurrentLinkedQueue() }.add(MockResponse().setResponseCode(code).setBody(body))
    }

    fun config() = NuvioConfig(supabaseUrl = server.url("/").toString(), anonKey = ANON_KEY)

    fun client() = NuvioClient(config())

    fun requestsTo(path: String) = requests.filter { it.path == path }

    fun close() = server.shutdown()
}

fun RecordedRequest.jsonBody(): JsonObject = Json.parseToJsonElement(body.readUtf8()).jsonObject

const val TOKENS_JSON = """{"access_token":"at-1","refresh_token":"rt-1","token_type":"bearer","expires_in":3600,"user":{"id":"user-1","email":"me@example.com"}}"""
