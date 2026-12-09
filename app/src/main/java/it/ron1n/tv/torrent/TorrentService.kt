package it.ron1n.tv.torrent

/*
 * Il motore torrent di Nuvio, portato da ron1n-nuvio (core/torrent: TorrentService, TorrentSettings,
 * TorrentEngineConfig, TorrentMagnet, TorrentState, TorrentLoadingProgress). GPL-3 come Nuvio.
 * Stessa logica (un flusso alla volta, generazioni per annullare gli avvii superati, statistiche ogni
 * 250 ms); senza Hilt né DataStore: le impostazioni stanno nelle preferenze dell'app.
 */

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.nuvio.engine.NuvioEngine
import com.nuvio.engine.NuvioEngineConfig
import com.nuvio.engine.NuvioEventType
import com.nuvio.engine.NuvioStorageMode
import com.nuvio.engine.NuvioStream
import com.nuvio.engine.NuvioTorrentProfile
import com.nuvio.engine.NuvioUploadMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "ron1n-torrent"

enum class TorrentProfile(val label: String, val description: String) {
    SOFT("Leggero", "Usa meno connessioni peer per ridurre il consumo della rete."),
    BALANCED("Bilanciato", "Equilibrio consigliato tra velocità di avvio e stabilità della connessione."),
    FAST("Veloce", "Più connessioni peer per partire prima: usa più rete e memoria."),
}

enum class TorrentCacheSize(val bytes: Long, val label: String) {
    MEMORY_ONLY(0L, "Solo memoria"),
    NONE(0L, "Nessuna"),
    GB_2(2L * 1024L * 1024L * 1024L, "2 GB"),
    GB_5(5L * 1024L * 1024L * 1024L, "5 GB"),
    GB_10(10L * 1024L * 1024L * 1024L, "10 GB"),
}

/** Impostazioni del P2P, con i valori predefiniti di Nuvio (P2P spento finché non lo accetti). */
data class TorrentSettingsData(
    val p2pEnabled: Boolean = false,
    val enableUpload: Boolean = true,
    val hideTorrentStats: Boolean = true,
    val torrentProfile: TorrentProfile = TorrentProfile.BALANCED,
    val cacheSize: TorrentCacheSize = TorrentCacheSize.GB_2,
)

class TorrentSettings(context: Context) {
    private val prefs = context.getSharedPreferences("torrent_settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<TorrentSettingsData> = _settings.asStateFlow()

    private fun read() = TorrentSettingsData(
        p2pEnabled = prefs.getBoolean("p2p_enabled", false),
        enableUpload = prefs.getBoolean("enable_upload", true),
        hideTorrentStats = prefs.getBoolean("hide_torrent_stats", true),
        torrentProfile = prefs.getString("torrent_profile", null)?.let { s -> TorrentProfile.entries.firstOrNull { it.name == s } } ?: TorrentProfile.BALANCED,
        cacheSize = prefs.getString("cache_size", null)?.let { s -> TorrentCacheSize.entries.firstOrNull { it.name == s } } ?: TorrentCacheSize.GB_2,
    )

    private fun edit(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        _settings.value = read()
    }

    fun setP2pEnabled(enabled: Boolean) = edit { putBoolean("p2p_enabled", enabled) }
    fun setEnableUpload(enabled: Boolean) = edit { putBoolean("enable_upload", enabled) }
    fun setHideTorrentStats(enabled: Boolean) = edit { putBoolean("hide_torrent_stats", enabled) }
    fun setTorrentProfile(profile: TorrentProfile) = edit { putString("torrent_profile", profile.name) }
    fun setCacheSize(size: TorrentCacheSize) = edit { putString("cache_size", size.name) }
}

sealed class TorrentState {
    data object Idle : TorrentState()
    data class Connecting(val phase: String = "starting_engine", val downloadSpeed: Long = 0L, val peers: Int = 0, val seeds: Int = 0) : TorrentState()
    data class Streaming(
        val localUrl: String,
        val downloadSpeed: Long,
        val uploadSpeed: Long,
        val peers: Int,
        val seeds: Int,
        val bufferProgress: Float,
        val totalProgress: Float,
        val downloadedBytes: Long = 0L,
        val deliveredBytes: Long = 0L,
    ) : TorrentState()
    data class Error(val message: String) : TorrentState()
}

internal val DefaultTorrentTrackers = listOf(
    "udp://zer0day.ch:1337/announce",
    "udp://tracker.publictracker.xyz:6969/announce",
    "udp://tracker.opentrackr.org:1337/announce",
    "udp://open.demonii.com:1337/announce",
    "udp://open.stealth.si:80/announce",
    "http://tracker.renfei.net:8080/announce",
    "udp://udp.tracker.projectk.org:23333/announce",
    "udp://tracker.tryhackx.org:6969/announce",
    "udp://tracker.torrent.eu.org:451/announce",
    "udp://tracker.theoks.net:6969/announce",
    "udp://tracker.startwork.cv:1337/announce",
    "udp://tracker.qu.ax:6969/announce",
    "udp://tracker.plx.im:6969/announce",
    "udp://tracker.nyaa.vc:6969/announce",
    "udp://tracker.iperson.xyz:6969/announce",
    "udp://tracker.gmi.gd:6969/announce",
    "udp://tracker.fnix.net:6969/announce",
    "udp://tracker.flatuslifir.is:6969/announce",
    "udp://tracker.ducks.party:1984/announce",
    "udp://tracker.bluefrog.pw:2710/announce",
)

internal fun canonicalInfoHash(infoHash: String): String {
    val canonical = infoHash.trim().lowercase()
    require((canonical.length == 40 || canonical.length == 64) && canonical.all { it in '0'..'9' || it in 'a'..'f' }) {
        "Torrent info hash must be 40 or 64 hexadecimal characters"
    }
    return canonical
}

internal fun buildMagnetUri(infoHash: String, trackers: List<String>): String {
    val hash = canonicalInfoHash(infoHash)
    val topic = if (hash.length == 40) "urn:btih:$hash" else "urn:btmh:1220$hash"
    return "magnet:?xt=$topic" + trackers.filter(String::isNotBlank).distinct().joinToString("") { "&tr=" + java.net.URLEncoder.encode(it, "UTF-8") }
}

/** Avanzamento del caricamento iniziale (TorrentLoadingProgress di Nuvio): rete, consegna al player, buffer. */
fun torrentInitialLoadingProgress(bufferedAheadMs: Long, downloadedBytes: Long, deliveredBytes: Long): Float {
    fun saturating(value: Long, midpoint: Long): Float { val v = value.coerceAtLeast(0L).toDouble(); return (v / (v + midpoint)).toFloat() }
    val midpoint = 5_242_880L
    val engine = saturating(downloadedBytes, midpoint) * 0.45f + saturating(deliveredBytes, midpoint) * 0.30f
    val player = if (bufferedAheadMs > 0L) 0.75f + (bufferedAheadMs / 10_000f).coerceIn(0f, 1f) * (0.95f - 0.75f) else 0f
    return maxOf(engine, player).coerceIn(0f, 0.95f)
}

class TorrentService(private val context: Context, val settings: TorrentSettings) {
    private val _state = MutableStateFlow<TorrentState>(TorrentState.Idle)
    val state: StateFlow<TorrentState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val startMutex = Mutex()
    private var statsJob: Job? = null
    private var eventsJob: Job? = null
    private var generation = 0L
    @Volatile private var engine: NuvioEngine? = null
    @Volatile private var currentStreamId: String? = null
    @Volatile private var currentTorrentId: String? = null
    private var engineKey: Triple<Boolean, TorrentProfile, TorrentCacheSize>? = null
    private val knownTorrentIds = mutableSetOf<String>()

    /** Avvia il torrent e restituisce l'indirizzo locale (http://127.0.0.1…) da dare al player. */
    suspend fun startStream(infoHash: String, fileIdx: Int?, filename: String? = null, trackers: List<String> = emptyList()): String =
        withContext(Dispatchers.IO) { startMutex.withLock { startLocked(infoHash, fileIdx, filename, trackers) } }

    fun stopStream() {
        val (eng, streamId) = detach()
        scope.launch { streamId?.let { runCatching { eng?.stopStream(it) } } }
    }

    private suspend fun startLocked(infoHash: String, fileIdx: Int?, filename: String?, trackers: List<String>): String {
        val started = SystemClock.elapsedRealtime()
        val (oldEngine, oldStream) = detach()
        oldStream?.let { runCatching { oldEngine?.stopStream(it) } }
        val gen = synchronized(lock) { generation += 1; _state.value = TorrentState.Connecting(); generation }
        var startup: Job? = null
        try {
            val eng = ensureEngine()
            val baseline = eng.stats.value.totalPayloadDownloadBytes
            startup = scope.launch {
                while (isActive) {
                    val s = eng.stats.value
                    synchronized(lock) {
                        if (generation == gen && _state.value is TorrentState.Connecting) {
                            _state.value = TorrentState.Connecting(downloadSpeed = s.downloadRateBytesPerSecond, peers = s.connectedPeers, seeds = s.connectedSeeds)
                        }
                    }
                    delay(1_000)
                }
            }
            val hash = canonicalInfoHash(infoHash)
            val torrentId = if (hash in knownTorrentIds) hash
                else eng.addMagnet(buildMagnetUri(hash, (DefaultTorrentTrackers + trackers).distinct())).also { knownTorrentIds += it }
            check(isCurrent(gen)) { "annullato" }
            val stream = eng.prepareStream(torrentId = torrentId, fileIndex = fileIdx, filenameHint = filename)
            val attached = synchronized(lock) {
                if (generation != gen) false else { currentTorrentId = torrentId; currentStreamId = stream.id; true }
            }
            if (!attached) {
                withContext(NonCancellable) { runCatching { eng.stopStream(stream.id) } }
                throw CancellationException("Avvio del torrent annullato")
            }
            synchronized(lock) {
                _state.value = TorrentState.Streaming(stream.url, eng.stats.value.downloadRateBytesPerSecond, eng.stats.value.uploadRateBytesPerSecond,
                    eng.stats.value.connectedPeers, eng.stats.value.connectedSeeds, 0f, 0f)
            }
            pollStats(eng, stream, gen, baseline)
            Log.i(TAG, "flusso pronto in ${SystemClock.elapsedRealtime() - started} ms, file ${stream.fileIndex}, ${stream.fileSize / 1_048_576} MB")
            return stream.url
        } catch (e: CancellationException) {
            synchronized(lock) { if (generation == gen) _state.value = TorrentState.Idle }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "avvio non riuscito: ${e.message}")
            synchronized(lock) { if (generation == gen) _state.value = TorrentState.Error(e.message ?: "Errore sconosciuto") }
            throw e
        } finally {
            startup?.cancel()
        }
    }

    private fun isCurrent(gen: Long) = synchronized(lock) { generation == gen }

    private fun detach(): Pair<NuvioEngine?, String?> = synchronized(lock) {
        generation += 1
        val out = engine to currentStreamId
        currentStreamId = null
        currentTorrentId = null
        statsJob?.cancel(); statsJob = null
        _state.value = TorrentState.Idle
        out
    }

    private fun pollStats(eng: NuvioEngine, stream: NuvioStream, gen: Long, baseline: Long) {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive && isCurrent(gen)) {
                val route = runCatching { eng.currentStreamStats(stream.id) }.getOrNull()
                val s = eng.stats.value
                synchronized(lock) {
                    val cur = _state.value as? TorrentState.Streaming
                    if (generation == gen && cur != null) {
                        _state.value = cur.copy(
                            downloadSpeed = s.downloadRateBytesPerSecond,
                            uploadSpeed = s.uploadRateBytesPerSecond,
                            peers = s.connectedPeers,
                            seeds = s.connectedSeeds,
                            bufferProgress = route?.bufferProgress ?: cur.bufferProgress,
                            totalProgress = route?.fileProgress ?: cur.totalProgress,
                            downloadedBytes = (s.totalPayloadDownloadBytes - baseline).coerceAtLeast(0L),
                            deliveredBytes = route?.deliveredBytes ?: cur.deliveredBytes,
                        )
                    }
                }
                delay(250)
            }
        }
    }

    private suspend fun ensureEngine(): NuvioEngine {
        val s = settings.settings.value
        val key = Triple(s.enableUpload, s.torrentProfile, s.cacheSize)
        engine?.takeIf { engineKey == key }?.let { return it }
        engine?.let { old -> eventsJob?.cancel(); engine = null; knownTorrentIds.clear(); runCatching { old.shutdown() } }
        val stateDir = File(context.noBackupFilesDir, "nuvio-engine/state").apply { mkdirs() }
        val cacheDir = File(context.cacheDir, "nuvio-engine").apply { mkdirs() }
        val am = context.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        // Come Nuvio: un ottavo della RAM per i pezzi in memoria, tra 128 e 512 MB (sulla TV da 2 GB: 128 MB se Fire OS la dice "low RAM").
        val memoryBytes = if (am?.isLowRamDevice != false) 128L shl 20 else (mem.totalMem / 8).coerceIn(128L shl 20, 512L shl 20)
        val config = NuvioEngineConfig(
            dataDirectory = stateDir,
            cacheDirectory = cacheDir,
            diskCacheCapacityBytes = s.cacheSize.bytes,
            storageMode = if (s.cacheSize == TorrentCacheSize.MEMORY_ONLY) NuvioStorageMode.Memory else NuvioStorageMode.Disk,
            memoryStorageCapacityBytes = memoryBytes,
            torrentProfile = when (s.torrentProfile) {
                TorrentProfile.SOFT -> NuvioTorrentProfile.Soft
                TorrentProfile.BALANCED -> NuvioTorrentProfile.Balanced
                TorrentProfile.FAST -> NuvioTorrentProfile.Fast
            },
            uploadMode = if (s.enableUpload) NuvioUploadMode.Unlimited else NuvioUploadMode.Disabled,
            streamInactivityTimeoutMilliseconds = 0,
        )
        return NuvioEngine.create(config).also { created ->
            engine = created
            engineKey = key
            Log.i(TAG, "motore Nuvio ${NuvioEngine.version} (${NuvioEngine.protocolBackendVersion}), memoria ${memoryBytes shr 20} MB, cache ${s.cacheSize.label}")
            eventsJob = scope.launch {
                created.events.collect { ev ->
                    if (engine !== created) return@collect
                    val stops = (ev.type == NuvioEventType.TorrentError && ev.torrentId != null && ev.torrentId == currentTorrentId) ||
                        (ev.type == NuvioEventType.StreamStopped && ev.requestId == 0L && ev.streamId != null && ev.streamId == currentStreamId)
                    if (stops) synchronized(lock) {
                        generation += 1
                        statsJob?.cancel(); statsJob = null
                        _state.value = TorrentState.Error(ev.message?.trim()?.ifBlank { null } ?: "Errore sconosciuto")
                    }
                }
            }
        }
    }
}
