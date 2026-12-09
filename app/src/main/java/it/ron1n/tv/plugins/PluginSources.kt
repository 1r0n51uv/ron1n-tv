package it.ron1n.tv.plugins

import android.util.Log
import it.ron1n.tv.core.nuvio.AccountPlugin
import it.ron1n.tv.core.streams.PlayRequest
import it.ron1n.tv.core.streams.Source
import it.ron1n.tv.core.streams.StreamFactsParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
private data class RepoManifest(val name: String = "", val scrapers: List<ScraperEntry> = emptyList())

@Serializable
private data class ScraperEntry(
    val id: String,
    val name: String = "",
    val filename: String,
    val supportedTypes: List<String> = listOf("movie", "tv"),
    val enabled: Boolean = true,
)

private data class Scraper(val id: String, val name: String, val code: String, val types: Set<String>)

/**
 * I plugin di Nuvio come fonti del Play, come deciso: le raccolte si leggono dall'account, ogni scraper
 * resta acceso come dice la sua raccolta (impostazioni predefinite), nessuna configurazione. Il codice si
 * scarica e si tiene in cache per un giorno; gli scraper girano nel motore QuickJS, pochi alla volta
 * (la TV ha 2 GB), ognuno con un tempo massimo.
 */
class PluginSources(
    private val runtime: PluginRuntime,
    private val cacheDir: File,
    private val accountPlugins: suspend () -> List<AccountPlugin>,
    private val maxParallel: Int = 3,
    private val perScraperTimeoutMs: Long = 25_000,
) {
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
    @Volatile private var scrapers: List<Scraper>? = null
    @Volatile private var loadedAt = 0L

    fun invalidate() {
        scrapers = null
    }

    suspend fun find(req: PlayRequest): List<Source> = coroutineScope {
        val tmdb = req.tmdbId ?: return@coroutineScope emptyList<Source>().also { Log.i(TAG, "niente id TMDB: plugin saltati") }
        val type = if (req.isEpisode || req.type == "series") "tv" else "movie"
        val list = load().filter { type in it.types }
        Log.i(TAG, "${list.size} scraper per $type")
        val gate = Semaphore(maxParallel)
        list.map { s ->
            async(Dispatchers.Default) {
                gate.withPermit {
                    try {
                        val results = withTimeoutOrNull(perScraperTimeoutMs) {
                            runtime.executePlugin(s.code, tmdb, type, req.season, req.episode, s.id)
                        }.orEmpty()
                        Log.i(TAG, "${s.name}: ${results.size} fonti")
                        results.filter { it.url.startsWith("http") }.map { r ->
                            val text = listOfNotNull(r.name, r.title, r.quality, r.size, r.language).joinToString(" ")
                            Source(
                                url = r.url,
                                origin = s.name,
                                label = (r.name ?: s.name).lines().joinToString(" ").trim(),
                                detail = r.title.lines().joinToString(" ").trim(),
                                facts = StreamFactsParser.parse(text),
                                headers = r.headers.orEmpty(),
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Log.w(TAG, "${s.name}: errore ${e.javaClass.simpleName}")
                        emptyList()
                    }
                }
            }
        }.awaitAll().flatten()
    }

    private suspend fun load(): List<Scraper> {
        val now = System.currentTimeMillis()
        scrapers?.takeIf { now - loadedAt < 6 * 3_600_000 }?.let { return it }
        val all = runCatching { accountPlugins() }
            .onFailure { Log.w(TAG, "raccolte non lette: ${it.javaClass.simpleName} ${it.message?.take(120)}") }
            .getOrDefault(emptyList())
        Log.i(TAG, "account: ${all.size} raccolte (${all.count { it.enabled }} attive, tipi ${all.map { it.repoType }.distinct()})")
        val repos = all
            .filter { p -> val t = p.repoType; p.enabled && (t == null || t.contains("js", ignoreCase = true) || t.contains("nuvio", ignoreCase = true)) }
        val loaded = repos.flatMap { repo -> runCatching { loadRepo(repo) }.getOrDefault(emptyList()) }
        Log.i(TAG, "${repos.size} raccolte, ${loaded.size} scraper accesi")
        scrapers = loaded
        loadedAt = now
        return loaded
    }

    private suspend fun loadRepo(repo: AccountPlugin): List<Scraper> = withContext(Dispatchers.IO) {
        val trimmed = repo.url.trim().trimEnd('/')
        if (trimmed.substringAfterLast('/').endsWith(".json") && !trimmed.endsWith("manifest.json")) return@withContext emptyList()
        val manifestUrl = if (trimmed.endsWith("/manifest.json")) trimmed else "$trimmed/manifest.json"
        val base = manifestUrl.substringBeforeLast('/')
        val manifest = json.decodeFromString<RepoManifest>(text(manifestUrl) ?: return@withContext emptyList())
        manifest.scrapers.filter { it.enabled }.mapNotNull { e ->
            val codeUrl = if (e.filename.startsWith("http")) e.filename else "$base/${e.filename}"
            val code = cachedText(codeUrl) ?: return@mapNotNull null
            Scraper("${manifest.name}:${e.id}", e.name.ifBlank { e.id }, code, e.supportedTypes.map { if (it == "series") "tv" else it }.toSet())
        }
    }

    private fun text(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null
        }
    }.getOrNull()

    /** Il codice dello scraper, dalla cache se ha meno di un giorno, altrimenti dalla rete. */
    private fun cachedText(url: String): String? {
        val dir = File(cacheDir, "plugins").apply { mkdirs() }
        val file = File(dir, sha(url) + ".js")
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < 86_400_000) return file.readText()
        val fresh = text(url) ?: return file.takeIf { it.exists() }?.readText()
        file.writeText(fresh)
        return fresh
    }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    private companion object {
        const val TAG = "ron1n-plugin"
    }
}
