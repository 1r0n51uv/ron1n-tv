package it.ron1n.tv

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import it.ron1n.tv.core.nuvio.DeviceRegistration
import it.ron1n.tv.core.nuvio.NuvioAccount
import it.ron1n.tv.core.nuvio.NuvioClient
import it.ron1n.tv.core.nuvio.NuvioConfig
import it.ron1n.tv.core.nuvio.NuvioSession
import it.ron1n.tv.core.nuvio.QrLogin
import it.ron1n.tv.core.nuvio.SessionStore
import it.ron1n.tv.core.nuvio.deviceClientMetadata
import it.ron1n.tv.core.nuvio.generateInstallationId
import it.ron1n.tv.core.nuvio.isValidInstallationId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.serialization.json.Json
import it.ron1n.tv.core.iptv.XtreamClient
import it.ron1n.tv.core.iptv.XtreamConfig
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.crossfade
import okio.Path.Companion.toOkioPath
import it.ron1n.tv.core.addons.AddonClient
import it.ron1n.tv.core.addons.CINEMETA_URL
import it.ron1n.tv.core.addons.HomeCatalogs

/** Le poche dipendenze dell'app, create a mano: niente Hilt. */
class RonTvApp : Application(), SingletonImageLoader.Factory {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }

    /** Copertine: cache in memoria contenuta (2 GB di RAM) e cache su disco per le riaperture. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("posters").toOkioPath()).maxSizeBytes(150L * 1024 * 1024).build() }
            .crossfade(true)
            .build()
}

private const val DEFAULT_EXTRA_ADDONS = "https://icv.stremio-italia.eu/manifest.json"

class AppGraph(private val context: Context) {
    private val prefs = context.getSharedPreferences("ron1n_tv", Context.MODE_PRIVATE)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Server Nuvio (indirizzo e chiave pubblica): dalla pagina di configurazione, mai nell'APK. */
    val nuvioConfig = kotlinx.coroutines.flow.MutableStateFlow(
        NuvioConfig(supabaseUrl = prefs.getString(KEY_NUVIO_URL, "").orEmpty(), anonKey = prefs.getString(KEY_NUVIO_KEY, "").orEmpty()),
    )
    val config: NuvioConfig get() = nuvioConfig.value

    fun saveNuvio(url: String, key: String) {
        prefs.edit().putString(KEY_NUVIO_URL, url.trim()).putString(KEY_NUVIO_KEY, key.trim()).apply()
        nuvioConfig.value = NuvioConfig(supabaseUrl = url.trim(), anonKey = key.trim())
    }

    val client = NuvioClient({ nuvioConfig.value })
    val account = NuvioAccount(client, PrefsSessionStore(prefs))
    val qrLogin = QrLogin(client)
    val addonClient = AddonClient()
    val homeCatalogs = HomeCatalogs(addonClient)
    val personalRows by lazy { it.ron1n.tv.core.account.PersonalRows(client, account, addonClient, translate = { tmdb.italian(it) }) }
    val pluginSources by lazy {
        it.ron1n.tv.plugins.PluginSources(
            runtime = it.ron1n.tv.plugins.PluginRuntime { tmdbKey.value },
            cacheDir = context.cacheDir,
            accountPlugins = {
                val fromAccount = runCatching {
                    account.withToken { token ->
                        val owner = runCatching { client.syncOwner(token) }.getOrNull() ?: account.session.value?.userId
                        if (owner == null) emptyList() else client.accountPlugins(token, owner)
                    }.orEmpty()
                }.getOrDefault(emptyList())
                fromAccount + extraPluginRepos.value.map { url -> it.ron1n.tv.core.nuvio.AccountPlugin(url = url) }
            },
        )
    }
    val sourceFinder = it.ron1n.tv.core.streams.SourceFinder(
        addonClient, { (homeAddonUrls() + extraAddonUrls.value).distinct() }, { xtream },
        vodIndexFile = context.filesDir.resolve("vod-index-v2.tsv"),
        log = { android.util.Log.i("ron1n-fonti", it) },
        extraSources = { req -> if (account.session.value != null) pluginSources.find(req) else emptyList() },
    )
    val introDb = it.ron1n.tv.core.streams.IntroDbClient()
    /** Motore torrent di Nuvio (P2P), creato al primo torrent. */
    val torrentSettings by lazy { it.ron1n.tv.torrent.TorrentSettings(context) }
    val torrents by lazy { it.ron1n.tv.torrent.TorrentService(context, torrentSettings) }

    /** Fonti già cercate (15 minuti): la scheda le cerca all'apertura e il player le riusa. */
    private val sourceCache = java.util.concurrent.ConcurrentHashMap<it.ron1n.tv.core.streams.PlayRequest, Pair<Long, List<it.ron1n.tv.core.streams.Source>>>()

    suspend fun sourcesFor(req: it.ron1n.tv.core.streams.PlayRequest, fresh: Boolean = false): List<it.ron1n.tv.core.streams.Source> {
        val now = System.currentTimeMillis()
        // Con lo streaming P2P spento le fonti torrent non si mostrano (si attiva in Impostazioni → Streaming P2P).
        fun visible(list: List<it.ron1n.tv.core.streams.Source>) =
            if (torrentSettings.settings.value.p2pEnabled) list else list.filterNot { it.isTorrent }
        if (!fresh) sourceCache[req]?.takeIf { now - it.first < 15 * 60_000 }?.let { return visible(it.second) }
        val found = sourceFinder.find(req)
        sourceCache[req] = now to found
        return visible(found)
    }
    val sports = it.ron1n.tv.core.sport.SportsClient()
    val updates = it.ron1n.tv.core.update.UpdateChecker()
    val availableUpdate = kotlinx.coroutines.flow.MutableStateFlow<it.ron1n.tv.core.update.Release?>(null)

    /** Indice del catalogo film del provider: si ricostruisce in sottofondo una volta al giorno. */
    fun refreshVodIndex() {
        val client = xtream ?: return
        val file = context.filesDir.resolve("vod-index-v2.tsv")
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < 24 * 3_600_000) return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { it.ron1n.tv.core.streams.VodIndex.build(client, file) }
                .onSuccess { android.util.Log.i("ron1n-fonti", "indice film IPTV pronto") }
                .onFailure { android.util.Log.w("ron1n-fonti", "indice film IPTV non costruito: ${it.javaClass.simpleName}") }
        }
    }

    fun checkUpdates() {
        scope.launch { availableUpdate.value = runCatching { updates.newerThan(BuildConfig.VERSION_NAME) }.getOrNull() }
    }

    /** Scarica l'APK della release e chiede a Fire OS di installarlo (conferma di sistema). */
    suspend fun installUpdate(release: it.ron1n.tv.core.update.Release) {
        val file = updates.download(release, context.cacheDir.resolve("updates/ron1n-tv.apk"))
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "it.ron1n.tv.updates", file)
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** URL dei sottotitoli italiani dagli addon dell'account che li offrono. */
    suspend fun subtitlesFor(req: it.ron1n.tv.core.streams.PlayRequest): List<String> = kotlinx.coroutines.coroutineScope {
        homeAddonUrls().map { url ->
            async {
                runCatching {
                    val m = addonClient.manifest(url)
                    if (!m.serves("subtitles", req.streamType, req.streamId)) emptyList()
                    else addonClient.subtitles(url, req.streamType, req.streamId)
                        .filter { it.lang.lowercase() in setOf("ita", "it", "italian", "italiano") && it.url.startsWith("http") }
                        .map { it.url }
                }.getOrDefault(emptyList())
            }
        }.map { it.await() }.flatten().distinct()
    }

    suspend fun forgetProgress(key: String): Boolean = runCatching {
        account.withToken { client.forgetWatchProgress(it, listOf(key), installationId()) } != null
    }.getOrDefault(false)

    /** Salva l'avanzamento sull'account (in silenzio se non c'è login o la rete manca). */
    fun saveProgress(entry: it.ron1n.tv.core.nuvio.WatchProgressEntry) {
        if (!config.isConfigured || account.session.value == null) return
        scope.launch {
            runCatching { account.withToken { client.pushWatchProgress(it, entry, installationId()) } }
        }
    }

    /**
     * Gli addon da cui prendere le righe della Home: quelli attivi dell'account, nell'ordine dell'app Nuvio;
     * senza login (o se l'account non risponde) Cinemeta, pubblico.
     */
    suspend fun homeAddonUrls(): List<String> {
        if (!config.isConfigured || account.session.value == null) return listOf(CINEMETA_URL)
        val urls = runCatching {
            account.withToken { token ->
                val owner = runCatching { client.syncOwner(token) }.getOrNull() ?: account.session.value?.userId
                if (owner == null) emptyList() else client.accountAddons(token, owner).filter { it.enabled }.map { it.url }
            }
        }.getOrNull().orEmpty()
        return urls.ifEmpty { listOf(CINEMETA_URL) }
    }

    private val metadata = deviceClientMetadata(
        configuredName = runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull(),
        manufacturer = Build.MANUFACTURER.orEmpty(),
        model = Build.MODEL.orEmpty(),
        osRelease = Build.VERSION.RELEASE.orEmpty(),
        sdkInt = Build.VERSION.SDK_INT,
    )
    val deviceName: String = metadata.deviceName

    val registration = DeviceRegistration(
        account = account,
        client = client,
        installationId = ::installationId,
        clientVersion = BuildConfig.VERSION_NAME,
        metadata = { metadata },
    )

    /** Registra la TV quando l'app torna in primo piano (al massimo ogni 15 minuti). */
    fun registerInForeground(force: Boolean = false) {
        if (!config.isConfigured) return
        scope.launch { registration.registerIfSignedIn(force) }
    }

    private val iptvJson = Json { ignoreUnknownKeys = true }

    /** La sorgente IPTV (una sola), dalla pagina di configurazione che si apre dal telefono. */
    val iptv = kotlinx.coroutines.flow.MutableStateFlow(
        prefs.getString(KEY_IPTV, null)?.let { runCatching { iptvJson.decodeFromString<XtreamConfig>(it) }.getOrNull() },
    )
    private var xtreamFor: XtreamConfig? = null
    private var xtreamClient: XtreamClient? = null

    val xtream: XtreamClient?
        @Synchronized get() {
            val config = iptv.value ?: return null
            if (config != xtreamFor) {
                xtreamFor = config
                xtreamClient = XtreamClient(config)
            }
            return xtreamClient
        }

    fun saveIptv(config: XtreamConfig) {
        prefs.edit().putString(KEY_IPTV, iptvJson.encodeToString(XtreamConfig.serializer(), config)).apply()
        iptv.value = config
    }

    /** Chiave TMDB gratuita, dalla pagina del telefono: metadati in italiano. */
    val tmdbKey = kotlinx.coroutines.flow.MutableStateFlow(prefs.getString(KEY_TMDB, null))
    fun saveTmdbKey(key: String?) {
        prefs.edit().putString(KEY_TMDB, key?.trim()?.ifBlank { null }).apply()
        tmdbKey.value = key?.trim()?.ifBlank { null }
    }
    val tmdb = it.ron1n.tv.core.tmdb.TmdbClient({ tmdbKey.value })

    /** Squadre seguite per la fascia sport (nomi separati da virgola). */
    val teams = kotlinx.coroutines.flow.MutableStateFlow(prefs.getString(KEY_TEAMS, null) ?: "Napoli")
    fun saveTeams(value: String) {
        val v = value.split(",").map { it.trim() }.filter { it.isNotBlank() }.joinToString(", ").ifBlank { "Napoli" }
        prefs.edit().putString(KEY_TEAMS, v).apply()
        teams.value = v
    }

    /** Dove eri: scheda, titolo aperto, punto del player. Per riaprire lì all'avvio. */
    var lastPlace: String?
        get() = prefs.getString(KEY_LAST_PLACE, null)
        set(value) { prefs.edit().putString(KEY_LAST_PLACE, value).apply() }

    /** Raccolte di plugin aggiunte dalla pagina del telefono (oltre a quelle dell'account). */
    val extraPluginRepos = kotlinx.coroutines.flow.MutableStateFlow(
        prefs.getString(KEY_PLUGIN_REPOS, "").orEmpty().lines().map { it.trim() }.filter { it.startsWith("http") },
    )
    fun savePluginRepos(text: String) {
        val list = text.split('\n', ',', ' ').map { it.trim() }.filter { it.startsWith("http") }.distinct()
        prefs.edit().putString(KEY_PLUGIN_REPOS, list.joinToString("\n")).apply()
        extraPluginRepos.value = list
        pluginSources.invalidate()
    }

    /** Addon di fonti solo su questa TV (pagina del telefono), non sull'account Nuvio: per provarli. */
    // Di serie: IlCorsaroViola (fonti torrent italiane), deciso dall'utente il 2026-12-09. Si cambia dal telefono.
    val extraAddonUrls = kotlinx.coroutines.flow.MutableStateFlow(
        (prefs.getString("extra_addons", null) ?: DEFAULT_EXTRA_ADDONS).lines().map { it.trim() }.filter { it.startsWith("http") },
    )
    fun saveExtraAddons(text: String) {
        val list = text.split('\n', ',', ' ').map { it.trim() }.filter { it.startsWith("http") }.distinct()
        prefs.edit().putString("extra_addons", list.joinToString("\n")).apply()
        extraAddonUrls.value = list
        sourceCache.clear()
    }

    fun rememberedSource(contentId: String): String? = prefs.getString("src:$contentId", null)
    fun rememberSource(contentId: String, key: String) { prefs.edit().putString("src:$contentId", key).apply() }

    val configServer by lazy { it.ron1n.tv.server.ConfigServer(this) }
    val deviceIp: String? get() = it.ron1n.tv.server.deviceIpAddress()

    private fun installationId(): String {
        prefs.getString(KEY_INSTALLATION_ID, null)?.takeIf(::isValidInstallationId)?.let { return it }
        return generateInstallationId().also { prefs.edit().putString(KEY_INSTALLATION_ID, it).apply() }
    }

    private companion object {
        const val KEY_INSTALLATION_ID = "installation_id"
        const val KEY_IPTV = "iptv_source"
        const val KEY_NUVIO_URL = "nuvio_url"
        const val KEY_NUVIO_KEY = "nuvio_key"
        const val KEY_TMDB = "tmdb_key"
        const val KEY_TEAMS = "sport_teams"
        const val KEY_PLUGIN_REPOS = "plugin_repos"
        const val KEY_LAST_PLACE = "last_place"
    }
}

/** La sessione Nuvio in SharedPreferences dell'app (sandbox privata, un solo profilo). */
private class PrefsSessionStore(private val prefs: android.content.SharedPreferences) : SessionStore {
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): NuvioSession? =
        prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString<NuvioSession>(it) }.getOrNull() }

    override fun save(session: NuvioSession?) {
        // commit, non apply: i refresh token di Supabase valgono una volta sola; se l'app si chiude prima
        // che il nuovo sia scritto, al riavvio quello vecchio è già bruciato e l'account si scollega.
        prefs.edit().apply {
            if (session == null) remove(KEY) else putString(KEY, json.encodeToString(NuvioSession.serializer(), session))
        }.commit()
    }

    private companion object {
        const val KEY = "nuvio_session"
    }
}

val Context.graph: AppGraph get() = (applicationContext as RonTvApp).graph
