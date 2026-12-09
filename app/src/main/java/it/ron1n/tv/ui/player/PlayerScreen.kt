package it.ron1n.tv.ui.player

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import it.ron1n.tv.core.addons.MetaVideo
import it.ron1n.tv.core.nuvio.WatchProgressEntry
import it.ron1n.tv.core.streams.PlayRequest
import it.ron1n.tv.core.streams.Segments
import it.ron1n.tv.core.streams.Source
import it.ron1n.tv.graph
import it.ron1n.tv.torrent.TorrentState
import it.ron1n.tv.torrent.torrentInitialLoadingProgress
import it.ron1n.tv.ui.home.ActivityIndicator
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.GlassPanel
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Cosa riprodurre: il titolo, la posizione da cui riprendere e, per le serie, gli episodi successivi. */
data class PlayTarget(
    val request: PlayRequest,
    val title: String,
    val subtitle: String?,
    val resumeMs: Long = 0,
    val nextEpisodes: List<MetaVideo> = emptyList(),
    /** true: si apre l'elenco delle fonti invece di partire con la migliore. */
    val chooseSource: Boolean = false,
    /** Sfondo e logo del titolo, per il caricamento e il pannello fonti (come Nuvio). */
    val backdrop: String? = null,
    val logo: String? = null,
    /** Per "Stai guardando" in pausa, come Nuvio. */
    val description: String? = null,
    val episodeTitle: String? = null,
)

data class PlayUi(
    val finding: Boolean = true,
    val sources: List<Source> = emptyList(),
    val current: Int = -1,
    val failed: Set<Int> = emptySet(),
    val segments: Segments? = null,
    val italianSubs: List<String> = emptyList(),
    val message: String? = null,
)

class PlayViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val _ui = MutableStateFlow(PlayUi())
    val ui = _ui.asStateFlow()
    private var loadedFor: PlayTarget? = null
    private var contentKey: String = ""

    fun load(target: PlayTarget) {
        if (loadedFor == target) return
        loadedFor = target
        manual = false
        _ui.value = PlayUi()
        val req = target.request
        contentKey = req.id
        viewModelScope.launch {
            val sources = runCatching { graph.sourcesFor(req) }.getOrDefault(emptyList())
            // La fonte scelta a mano l'ultima volta per questo titolo vince; altrimenti la prima dell'ordine
            // (audio italiano, IPTV, risoluzione, dimensione).
            val remembered = graph.rememberedSource(contentKey)
            val start = sources.indexOfFirst { remembered != null && sourceKey(it) == remembered }.takeIf { it >= 0 } ?: 0
            _ui.value = _ui.value.copy(
                finding = false,
                sources = sources,
                current = if (sources.isEmpty() || target.chooseSource) -1 else start,
                message = if (sources.isEmpty()) "Nessuna fonte trovata per questo titolo." else null,
            )
        }
        viewModelScope.launch {
            val seg = graph.introDb.segments(req.id, req.season, req.episode)
            _ui.value = _ui.value.copy(segments = seg)
        }
        viewModelScope.launch {
            val subs = runCatching { graph.subtitlesFor(req) }.getOrDefault(emptyList())
            _ui.value = _ui.value.copy(italianSubs = subs)
        }
    }

    /** Scelta a mano dal pannello fonti: si ricorda per il titolo, Riprendi userà questa. */
    fun choose(index: Int) {
        _ui.value.sources.getOrNull(index)?.let { graph.rememberSource(contentKey, sourceKey(it)) }
        manual = true
        _ui.value = _ui.value.copy(current = index, message = null)
    }

    /** true dopo una scelta dal pannello fonti: se quella fonte non parte si torna al pannello, niente avvio automatico. */
    private var manual = false

    private fun sourceKey(s: Source) = s.origin + "|" + s.label + "|" + s.detail

    /** La fonte non parte: si passa da soli alla successiva (il ripiego automatico). */
    fun failCurrent(): Boolean {
        val s = _ui.value
        val failed = s.failed + s.current
        if (manual) {
            _ui.value = s.copy(failed = failed, current = -1, message = "Questa fonte non è partita: scegline un'altra.")
            return false
        }
        val next = s.sources.indices.firstOrNull { it !in failed }
        _ui.value = s.copy(failed = failed, current = next ?: -1, message = if (next == null) "Nessuna fonte è partita." else "Fonte non riuscita, provo la successiva…")
        return next != null
    }

    fun save(target: PlayTarget, positionMs: Long, durationMs: Long) {
        // Si salva solo se si è guardato davvero (almeno 30 s oltre il punto di partenza): un'apertura
        // per sbaglio non deve spostare Continua a guardare.
        if (durationMs <= 0 || positionMs < target.resumeMs + 30_000) return
        val r = target.request
        graph.saveProgress(
            WatchProgressEntry(
                contentId = r.id,
                contentType = if (r.isEpisode) "series" else r.type,
                videoId = if (r.isEpisode) r.streamId else r.id,
                season = r.season,
                episode = r.episode,
                position = positionMs,
                duration = durationMs,
                lastWatched = System.currentTimeMillis(),
                progressKey = WatchProgressEntry.progressKey(r.id, r.season, r.episode),
            ),
        )
    }
}

/**
 * Il player: parte da solo con la fonte migliore (audio italiano prima della qualità) e, se non va,
 * passa alla successiva. Sinistra/Destra spostano di 10 s, OK mette in pausa, Su apre le fonti, Indietro
 * esce salvando il punto. Sottotitoli italiani solo se l'audio non è italiano. Salta sigla quando IntroDb
 * lo sa; a fine episodio parte il prossimo con un conto alla rovescia.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(target: PlayTarget, onClose: (positionMs: Long) -> Unit, onNext: (PlayTarget) -> Unit, onPosition: (Long) -> Unit = {}, vm: PlayViewModel = viewModel(key = "play")) {
    val context = LocalContext.current
    LaunchedEffect(target) { vm.load(target) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var showSources by remember { mutableStateOf(target.chooseSource) }
    var nextCountdown by remember { mutableStateOf<Int?>(null) }
    // "Indietro per restare": una volta annullato, il prossimo episodio non riparte da solo per questo.
    var nextDismissed by remember { mutableStateOf(false) }
    var resumeApplied by remember { mutableStateOf(false) }
    // Il caricamento col logo resta finché non si vede il primo fotogramma.
    var firstFrame by remember { mutableStateOf(false) }
    // Barra dei comandi (come Nuvio: pausa, salti, audio, sottotitoli, fonti) e menu delle tracce.
    var controls by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Int?>(null) } // C.TRACK_TYPE_AUDIO o C.TRACK_TYPE_TEXT
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var autoSubsApplied by remember { mutableStateOf(false) }
    val graph = context.graph
    val torrentSettings by graph.torrentSettings.settings.collectAsStateWithLifecycle()
    val p2pEnabled = torrentSettings.p2pEnabled
    var p2pConsent by remember { mutableStateOf(false) }
    var torrentActive by remember { mutableStateOf(false) }
    val torrentState by graph.torrents.state.collectAsStateWithLifecycle()

    val player = remember {
        ExoPlayer.Builder(context)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 50_000, 2_500, 5_000).build())
            .build().apply {
                playWhenReady = true
                // Audio italiano se c'è; i sottotitoli si decidono quando si conoscono le tracce.
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setPreferredAudioLanguages("it", "ita")
                    .setPreferredTextLanguages("it", "ita")
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
    }

    fun close() {
        vm.save(target, player.currentPosition, player.duration.takeIf { it > 0 } ?: 0)
        onClose(player.currentPosition)
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                resumeApplied = false
                firstFrame = false
                vm.failCurrent()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onRenderedFirstFrame() { firstFrame = true }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED && target.nextEpisodes.isNotEmpty()) nextCountdown = 0
            }
            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
                val tracks = newTracks
                // Una volta per fonte, poi decide chi guarda dal menu Sottotitoli.
                if (autoSubsApplied || tracks.groups.isEmpty()) return
                autoSubsApplied = true
                // Regola del perimetro: sottotitoli in italiano solo se l'audio non è italiano.
                val audio = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                val audioLang = audio?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } }
                val italianAudio = audioLang?.lowercase()?.startsWith("it") == true
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, italianAudio)
                    .build()
            }
        }
        player.addListener(listener)
        onDispose {
            vm.save(target, player.currentPosition, player.duration.takeIf { it > 0 } ?: 0)
            player.removeListener(listener)
            player.release()
            if (torrentActive) graph.torrents.stopStream()
        }
    }

    // Cambia fonte: nuovo MediaItem con i sottotitoli italiani degli addon (se ce ne sono).
    val currentSource = ui.sources.getOrNull(ui.current)
    LaunchedEffect(currentSource?.url, ui.italianSubs, p2pEnabled) {
        val src = currentSource ?: return@LaunchedEffect
        autoSubsApplied = false
        val keep = player.currentPosition.takeIf { resumeApplied && it > 0 } ?: target.resumeMs
        // Torrent: serve il consenso al P2P (come Nuvio), poi il motore dà un indirizzo locale per il player.
        val playUrl = if (src.isTorrent) {
            if (!p2pEnabled) { p2pConsent = true; return@LaunchedEffect }
            torrentActive = true
            val local = runCatching { graph.torrents.startStream(src.infoHash!!, src.fileIdx, null, src.trackers) }.getOrNull()
            if (local == null) {
                torrentActive = false
                vm.failCurrent()
                return@LaunchedEffect
            }
            local
        } else {
            if (torrentActive) { graph.torrents.stopStream(); torrentActive = false }
            src.url
        }
        val subs = ui.italianSubs.take(3).mapIndexed { i, url ->
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(url))
                .setMimeType(if (url.contains(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                .setLanguage("it").setLabel("Italiano ${i + 1}")
                .build()
        }
        val item = MediaItem.Builder().setUri(playUrl).setSubtitleConfigurations(subs).build()
        if (src.headers.isEmpty()) {
            player.setMediaItem(item, keep)
        } else {
            // Alcune fonti dei plugin vogliono intestazioni (Referer, User-Agent…).
            val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(src.headers)
            val factory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, http))
            player.setMediaSource(factory.createMediaSource(item), keep)
        }
        player.prepare()
        resumeApplied = true
    }

    // Tempo e salvataggio periodico (ogni 30 s) sull'account.
    LaunchedEffect(Unit) {
        var tick = 0
        while (true) {
            position = player.currentPosition
            duration = player.duration.takeIf { it > 0 } ?: 0
            if (++tick % 60 == 0 && playing) {
                vm.save(target, position, duration)
                onPosition(position)
            }
            // Prossimo episodio quando partono i titoli di coda (o a 30 s dalla fine).
            val outro = ui.segments?.outroStartMs
            if (nextCountdown == null && !nextDismissed && target.nextEpisodes.isNotEmpty() && duration > 0 &&
                position >= (outro ?: (duration - 30_000))
            ) nextCountdown = 5
            delay(500)
        }
    }
    LaunchedEffect(nextCountdown) {
        val n = nextCountdown ?: return@LaunchedEffect
        if (n <= 0) {
            vm.save(target, duration, duration)
            val ep = target.nextEpisodes.first()
            onNext(
                target.copy(
                    request = target.request.copy(season = ep.season, episode = ep.episode),
                    subtitle = "S${ep.season} E${ep.episode}" + (ep.name ?: ep.title)?.let { " · $it" }.orEmpty(),
                    episodeTitle = ep.name ?: ep.title,
                    description = ep.overview ?: target.description,
                    resumeMs = 0,
                    nextEpisodes = target.nextEpisodes.drop(1),
                    chooseSource = false,
                ),
            )
            return@LaunchedEffect
        }
        delay(1000)
        if (nextCountdown == n) nextCountdown = n - 1
    }
    // --- Interfaccia del player di Nuvio (vedi NuvioPlayerUi.kt) ---
    val playPauseFocus = remember { FocusRequester() }
    val sourcesEntry = remember { FocusRequester() }
    var rootFocused by remember { mutableStateOf(false) }
    val progressFocus = remember { FocusRequester() }
    var hideStamp by remember { mutableLongStateOf(0L) }
    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    var showSeekOverlay by remember { mutableStateOf(false) }
    var seekStamp by remember { mutableLongStateOf(0L) }
    var showMore by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1f) }
    var aspect by remember { mutableStateOf(AspectMode.ORIGINAL) }
    var aspectText by remember { mutableStateOf<String?>(null) }
    var pauseOverlay by remember { mutableStateOf(false) }
    var userPaused by remember { mutableStateOf(false) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    val audioTracks = remember(tracks) { tracksOf(tracks, C.TRACK_TYPE_AUDIO) }
    val textTracks = remember(tracks) { tracksOf(tracks, C.TRACK_TYPE_TEXT) }
    val shownPosition = pendingSeek ?: position

    fun showControls() { controls = true; hideStamp++ }
    fun hideControls() { controls = false; showMore = false; runCatching { focus.requestFocus() } }
    fun playPause() {
        if (player.isPlaying) { userPaused = true; player.pause() } else { userPaused = false; player.play() }
        hideStamp++
    }
    fun previewSeek(delta: Long) {
        val max = duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        pendingSeek = ((pendingSeek ?: player.currentPosition) + delta).coerceIn(0L, max)
        if (controls) hideStamp++ else { showSeekOverlay = true; seekStamp++ }
    }
    fun commitSeek() {
        pendingSeek?.let { player.seekTo(it); position = it }
        pendingSeek = null
        if (!controls) seekStamp++
    }
    fun closeMenu() {
        menu = null
        hideStamp++
        runCatching { playPauseFocus.requestFocus() }
    }

    // Come Nuvio: i comandi spariscono dopo 3 s se il video va e nessun pannello è aperto.
    LaunchedEffect(hideStamp, playing, menu) {
        if (!controls) return@LaunchedEffect
        delay(3000)
        if (playing && menu == null && !showSources) hideControls()
    }
    LaunchedEffect(seekStamp) {
        if (!showSeekOverlay) return@LaunchedEffect
        delay(1500)
        if (pendingSeek == null) showSeekOverlay = false
    }
    // In pausa da 5 s (messa da te): "Stai guardando".
    LaunchedEffect(playing, userPaused, firstFrame) {
        pauseOverlay = false
        if (playing || !userPaused || !firstFrame) return@LaunchedEffect
        delay(5000)
        if (!player.isPlaying && menu == null && !showSources) { controls = false; pauseOverlay = true }
    }
    LaunchedEffect(aspectText) {
        if (aspectText == null) return@LaunchedEffect
        delay(1500)
        aspectText = null
    }
    LaunchedEffect(controls, menu) { if (controls && menu == null) { delay(80); runCatching { playPauseFocus.requestFocus() } } }
    LaunchedEffect(showSources) { if (!showSources) runCatching { focus.requestFocus() } }

    fun onBack() {
        when {
            p2pConsent -> { p2pConsent = false; vm.failCurrent() }
            menu != null -> closeMenu()
            pauseOverlay -> pauseOverlay = false
            controls -> hideControls()
            showSources && ui.current >= 0 -> showSources = false
            nextCountdown != null && nextCountdown!! > 0 -> { nextCountdown = null; nextDismissed = true }
            else -> close()
        }
    }
    BackHandler { onBack() }

    // Pannello fonti a schermo (aperto da te, o perché nessuna fonte è partita da sola).
    val choosing = showSources || (!ui.finding && ui.current < 0 && ui.sources.isNotEmpty())
    LaunchedEffect(choosing, rootFocused) {
        if (choosing && rootFocused) { delay(100); runCatching { sourcesEntry.requestFocus() } }
    }
    val introEnd = ui.segments?.introEndMs
    val inIntro = currentSource != null && duration > 0 && position > 0 && introEnd != null && position in ((ui.segments?.introStartMs ?: 0) until introEnd - 1500)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .onFocusChanged { rootFocused = it.isFocused }
            // Indietro gestito qui, prima che Compose lo usi per spostare il fuoco fuori dai gruppi.
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Back && e.type == KeyEventType.KeyUp) { onBack(); true }
                else e.key == Key.Back
            }
            .onKeyEvent { e ->
                // Pannello fonti aperto ma fuoco rimasto sul player (succedeva): le frecce lo portano sulla prima fonte.
                if (choosing && rootFocused && !p2pConsent && menu == null) {
                    val nav = e.key == Key.DirectionUp || e.key == Key.DirectionDown || e.key == Key.DirectionLeft ||
                        e.key == Key.DirectionRight || e.key == Key.DirectionCenter || e.key == Key.Enter
                    if (nav && e.type == KeyEventType.KeyDown) { runCatching { sourcesEntry.requestFocus() }; return@onKeyEvent true }
                    return@onKeyEvent nav
                }
                // Con il pannello fonti aperto le frecce sono sue: il player non le tocca (era il blocco).
                if (choosing) return@onKeyEvent false
                if (menu != null || p2pConsent) return@onKeyEvent false
                val native = e.nativeKeyEvent
                // In pausa con "Stai guardando": OK riprende, ogni altro tasto lo chiude.
                if (pauseOverlay) {
                    if (native.action == android.view.KeyEvent.ACTION_DOWN) {
                        when (e.key) {
                            Key.DirectionCenter, Key.Enter, Key.MediaPlayPause, Key.MediaPlay -> { userPaused = false; player.play() }
                            else -> {}
                        }
                        pauseOverlay = false
                    }
                    return@onKeyEvent true
                }
                if (native.action == android.view.KeyEvent.ACTION_UP) {
                    if (!controls && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) { commitSeek(); return@onKeyEvent true }
                    return@onKeyEvent false
                }
                if (native.action != android.view.KeyEvent.ACTION_DOWN) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (controls) false else {
                            when {
                                nextCountdown != null -> nextCountdown = 0
                                inIntro -> player.seekTo(introEnd!!)
                                else -> playPause()
                            }
                            true
                        }
                    }
                    Key.DirectionLeft, Key.DirectionRight -> {
                        if (controls) false else { previewSeek(PlayerScrubRates.deltaMsForKeyRepeat(native.repeatCount, forward = e.key == Key.DirectionRight)); true }
                    }
                    Key.DirectionUp -> {
                        if (!controls) { if (firstFrame) showControls() } else runCatching { progressFocus.requestFocus() }
                        true
                    }
                    Key.DirectionDown -> { if (!controls) { if (firstFrame) showControls(); true } else false }
                    Key.MediaPlayPause -> { playPause(); true }
                    Key.MediaPlay -> { userPaused = false; player.play(); true }
                    Key.MediaPause -> { userPaused = true; player.pause(); true }
                    Key.MediaStop -> { close(); true }
                    Key.MediaFastForward -> { player.seekTo(player.currentPosition + PlayerScrubRates.deltaMsForKeyRepeat(native.repeatCount, true)); true }
                    Key.MediaRewind -> { player.seekTo((player.currentPosition + PlayerScrubRates.deltaMsForKeyRepeat(native.repeatCount, false)).coerceAtLeast(0)); true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    useController = false
                    // Lo schermo resta acceso mentre guardi (niente salvaschermo di Fire OS).
                    keepScreenOn = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    this.player = player
                    isFocusable = false
                    playerView = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (!firstFrame && !choosing && !p2pConsent) {
            val torrentStatus = if (!torrentActive) null else when (val t = torrentState) {
                is TorrentState.Connecting -> if (t.peers > 0) "Connessione ai peer in corso… ${t.seeds} seed · ${t.peers} peer" else "Avvio motore P2P in corso…"
                is TorrentState.Streaming -> {
                    val pct = (torrentInitialLoadingProgress((player.bufferedPosition - player.currentPosition).coerceAtLeast(0), t.downloadedBytes, t.deliveredBytes) * 100).toInt()
                    if (torrentSettings.hideTorrentStats) "Caricamento $pct%" else "Caricamento $pct% · ${t.seeds} seed · ${t.peers} peer · ${t.downloadSpeed / 1024} KB/s"
                }
                is TorrentState.Error -> "Errore torrent: ${t.message}"
                TorrentState.Idle -> "Avvio motore P2P in corso…"
            }
            val torrentProgress = (torrentState as? TorrentState.Streaming)?.let {
                torrentInitialLoadingProgress((player.bufferedPosition - player.currentPosition).coerceAtLeast(0), it.downloadedBytes, it.deliveredBytes)
            }
            LoadingOverlay(target, torrentStatus, if (torrentActive) torrentProgress ?: 0f else null)
        } else if (buffering && currentSource != null && !choosing && !controls) {
            Box(Modifier.align(Alignment.Center)) { ActivityIndicator(44.dp) }
        }

        val panelOpen = menu != null || choosing || pauseOverlay
        // Ora e fine prevista in alto a destra, con i comandi.
        AnimatedVisibility(
            visible = firstFrame && controls && !panelOpen,
            enter = fadeIn(tween(150)), exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 28.dp, top = NP.xl),
        ) { PlayerClockOverlay(shownPosition, duration, speed) }

        AnimatedVisibility(visible = firstFrame && controls && menu == null && !choosing && !pauseOverlay, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
            val ep = target.request.takeIf { it.isEpisode }
            PlayerControlsOverlay(
                title = target.title,
                episodeInfo = ep?.let { r -> "S${r.season} E${r.episode}" + target.episodeTitle?.let { " • $it" }.orEmpty() },
                year = target.request.year?.toString(),
                positionMs = shownPosition,
                durationMs = duration,
                bufferedMs = player.bufferedPosition,
                isPlaying = playing || (buffering && !userPaused),
                hasNext = target.nextEpisodes.isNotEmpty(),
                hasSubtitles = textTracks.isNotEmpty(),
                hasAudio = audioTracks.isNotEmpty(),
                showMore = showMore,
                playPauseFocusRequester = playPauseFocus,
                progressBarFocusRequester = progressFocus,
                onPlayPause = { playPause() },
                onPlayNext = { nextCountdown = 0 },
                onSeekPreview = { previewSeek(it) },
                onSeekCommit = { commitSeek() },
                onShowSubtitles = { menu = C.TRACK_TYPE_TEXT },
                onShowAudio = { menu = C.TRACK_TYPE_AUDIO },
                onShowSources = { player.pause(); controls = false; showSources = true },
                onShowSpeed = { menu = MENU_SPEED },
                onToggleAspect = {
                    aspect = AspectMode.entries[(aspect.ordinal + 1) % AspectMode.entries.size]
                    playerView?.resizeMode = when (aspect) {
                        AspectMode.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        AspectMode.FULL_SCREEN -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        AspectMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    }
                    aspectText = aspect.label
                    hideStamp++
                },
                onToggleMore = { showMore = !showMore; hideStamp++ },
                onResetHideTimer = { hideStamp++ },
                onHideControls = { hideControls() },
            )
        }

        // A comandi chiusi, Sinistra/Destra mostrano solo la barra.
        AnimatedVisibility(
            visible = firstFrame && showSeekOverlay && !controls && !panelOpen,
            enter = fadeIn(tween(150)), exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))) {
                SeekOverlay(shownPosition, duration, player.bufferedPosition)
            }
        }

        aspectText?.let { t ->
            Box(Modifier.align(Alignment.TopCenter).padding(top = 40.dp)) { AspectRatioIndicator(t) }
        }

        AudioSelectionOverlay(
            visible = menu == C.TRACK_TYPE_AUDIO,
            tracks = audioTracks,
            onTrackSelected = { t ->
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.indexInGroup))
                    .build()
                closeMenu()
            },
        )
        SubtitleSelectionOverlay(
            visible = menu == C.TRACK_TYPE_TEXT,
            tracks = textTracks,
            onTrackSelected = { t ->
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.indexInGroup))
                    .build()
                closeMenu()
            },
            onDisable = {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
                closeMenu()
            },
        )
        if (menu == MENU_SPEED) {
            SpeedSelectionDialog(currentSpeed = speed, onSpeedSelected = {
                speed = it
                player.setPlaybackSpeed(it)
                closeMenu()
            })
        }
        PauseOverlay(
            visible = pauseOverlay && !choosing,
            title = target.title,
            logo = target.logo,
            episodeTitle = target.episodeTitle,
            season = target.request.season,
            episode = target.request.episode,
            year = target.request.year?.toString(),
            description = target.description,
        )

        if (inIntro && nextCountdown == null && firstFrame && !controls) {
            GlassPanel(Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = 120.dp), corner = 24.dp) {
                Text("OK  Salta sigla", style = TvType.Tab, modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
            }
        }
        nextCountdown?.takeIf { it > 0 && firstFrame }?.let { n ->
            val ep = target.nextEpisodes.first()
            GlassPanel(Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = 190.dp).width(420.dp), corner = 24.dp) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Prossimo episodio tra $n s", style = TvType.Caption)
                    Text("S${ep.season} E${ep.episode}" + (ep.name ?: ep.title)?.let { " · $it" }.orEmpty(), style = TvType.Tab, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("OK per partire subito · Indietro per restare", style = TvType.Caption.copy(color = TvColors.TextTertiary))
                }
            }
        }
        ui.message?.let { m ->
            GlassPanel(Modifier.align(Alignment.TopCenter).padding(top = 48.dp), corner = 20.dp) {
                Text(m, style = TvType.Body, modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
            }
        }
        if (p2pConsent) {
            P2pConsentDialog(
                onEnable = { graph.torrentSettings.setP2pEnabled(true); p2pConsent = false },
                onCancel = { p2pConsent = false; vm.failCurrent() },
            )
        }
        if (choosing) {
            // Le fonti non stanno sopra il video: come in Nuvio, sopra lo sfondo del titolo, a video in pausa.
            SourcesScreen(target, ui, positionMs = if (resumeApplied) position else target.resumeMs, first = sourcesEntry, onPick = {
                if (it == ui.current) player.play() else { firstFrame = false; vm.choose(it) }
                showSources = false
            })
        }
    }
    // Il fuoco va al player solo se non si apre direttamente sul pannello fonti (lì lo prende la prima fonte).
    LaunchedEffect(Unit) { if (!target.chooseSource) runCatching { focus.requestFocus() } }
}

private const val MENU_SPEED = -100

/** Il caricamento come Nuvio: sfondo del titolo scurito e, al centro, il logo che pulsa lento. */
@Composable
private fun LoadingOverlay(target: PlayTarget, torrentStatus: String? = null, torrentProgress: Float? = null) {
    val context = LocalContext.current
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "logo")
    val scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            tween(2000, easing = androidx.compose.animation.core.LinearEasing),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "scale",
    )
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        target.backdrop?.let {
            coil3.compose.AsyncImage(
                model = coil3.request.ImageRequest.Builder(context).data(it).size(960, 540).build(),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x4D000000), 0.35f to Color(0x99000000), 0.7f to Color(0xCC000000), 1f to Color(0xE6000000))))
        Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
            if (!target.logo.isNullOrBlank()) {
                coil3.compose.AsyncImage(
                    model = coil3.request.ImageRequest.Builder(context).data(target.logo).size(640, 360).build(),
                    contentDescription = target.title,
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier.width(320.dp).height(180.dp),
                )
            } else {
                Text(target.title, style = TvType.LargeTitle)
            }
        }
        // Torrent (come Nuvio): percentuale di caricamento e stato del motore P2P sotto il logo.
        if (torrentStatus != null) {
            Column(
                Modifier.align(Alignment.Center).padding(top = 260.dp).width(360.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                torrentProgress?.let { p ->
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Color(0x33FFFFFF), RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(4.dp).background(Color.White, RoundedCornerShape(2.dp)))
                    }
                }
                Text(torrentStatus, style = TvType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Le fonti come in Nuvio: sopra lo sfondo del titolo (il video è in pausa o non è ancora partito), a sinistra
 * logo ed episodio, a destra il pannello di vetro con "Riprendi da", i filtri per fonte e l'elenco.
 */
@Composable
internal fun SourcesScreen(target: PlayTarget, ui: PlayUi, positionMs: Long, first: FocusRequester = remember { FocusRequester() }, onPick: (Int) -> Unit) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf<String?>(null) }
    val origins = remember(ui.sources) { ui.sources.map { it.origin }.distinct() }
    val shown = ui.sources.withIndex().filter { filter == null || it.value.origin == filter }
    var panelHasFocus by remember { mutableStateOf(false) }
    val selectedFilter = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(TvColors.Backdrop)) {
        target.backdrop?.let {
            coil3.compose.AsyncImage(
                model = coil3.request.ImageRequest.Builder(context).data(it).size(960, 540).build(),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xE60F0F10), 0.4f to Color(0x990F0F10), 1f to Color(0xB30F0F10))))
        Row(Modifier.fillMaxSize().padding(40.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(Modifier.width(360.dp).fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                if (!target.logo.isNullOrBlank()) {
                    coil3.compose.AsyncImage(
                        model = coil3.request.ImageRequest.Builder(context).data(target.logo).size(640, 300).build(),
                        contentDescription = target.title,
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        modifier = Modifier.width(300.dp).height(140.dp),
                    )
                } else {
                    Text(target.title, style = TvType.LargeTitle, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                target.subtitle?.let {
                    Spacer(Modifier.height(16.dp))
                    Text(it, style = TvType.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            GlassPanel(Modifier.fillMaxSize().onFocusChanged { panelHasFocus = it.hasFocus }, corner = 28.dp) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (positionMs > 0) {
                        Box(Modifier.background(Color(0x33FFFFFF), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text("Riprendi da ${fmt(positionMs)}", style = TvType.Tab)
                        }
                    }
                    // Filtri per fonte: Tutto, poi ogni addon, plugin o IPTV.
                    // Su dalle fonti entra sul filtro scelto (non sul più vicino), poi Destra/Sinistra tra i filtri.
                    androidx.compose.foundation.lazy.LazyRow(
                        modifier = Modifier.offset(x = (-8).dp).focusRestorer(selectedFilter),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items((listOf<String?>(null) + origins).size) { i ->
                            val o = (listOf<String?>(null) + origins)[i]
                            FocusCard(Modifier.height(36.dp).then(if (filter == o) Modifier.focusRequester(selectedFilter) else Modifier), corner = 18.dp, glassFill = false, onClick = { filter = o }) { focused ->
                                Box(
                                    Modifier.fillMaxSize().background(
                                        when {
                                            focused -> TvColors.Focus
                                            filter == o -> Color(0x40FFFFFF)
                                            else -> Color.Transparent
                                        },
                                        RoundedCornerShape(18.dp),
                                    ).padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(o ?: "Tutto", style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text))
                                }
                            }
                        }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp)) {
                        itemsIndexed(shown, key = { _, it -> it.index }) { pos, (i, s) ->
                            SourceCard(
                                source = s,
                                isCurrent = i == ui.current,
                                failed = i in ui.failed,
                                modifier = if (pos == 0) Modifier.focusRequester(first) else Modifier,
                                onClick = { onPick(i) },
                            )
                        }
                    }
                }
            }
        }
    }
    // Fuoco sulla prima fonte appena la lista c'è (le righe arrivano dopo il primo disegno): si riprova finché
    // il fuoco non è davvero dentro il pannello.
    val hasRows = shown.isNotEmpty()
    LaunchedEffect(hasRows) {
        if (!hasRows) return@LaunchedEffect
        repeat(40) {
            if (panelHasFocus) return@LaunchedEffect
            runCatching { first.requestFocus() }
            kotlinx.coroutines.delay(75)
        }
    }
}

/**
 * Una fonte come la scheda di Nuvio (StreamItem): nome della fonte, descrizione completa dell'addon (file,
 * dimensione, seed, lingue…), poi le etichette ricavate dal testo; a destra l'addon. A fuoco: bordo bianco.
 */
@Composable
private fun SourceCard(source: Source, isCurrent: Boolean, failed: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val badges = remember(source) { sourceBadges(source) }
    androidx.tv.material3.Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().then(modifier),
        colors = androidx.tv.material3.CardDefaults.colors(containerColor = Color(0xD91A1A1A), focusedContainerColor = Color(0xF21A1A1A)),
        shape = androidx.tv.material3.CardDefaults.shape(RoundedCornerShape(12.dp)),
        border = androidx.tv.material3.CardDefaults.border(
            border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(1.dp, if (isCurrent) Color(0xA6FFFFFF) else Color.Transparent), shape = RoundedCornerShape(12.dp)),
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(12.dp)),
        ),
        scale = androidx.tv.material3.CardDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(source.label, style = NP.titleMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (isCurrent) SourceChip("In riproduzione", strong = true)
                    if (failed) SourceChip("Non riuscita", strong = true)
                }
                if (source.detail.isNotBlank() && source.detail != source.label) {
                    Text(source.detail, style = NP.bodySmall, color = NP.TextSecondary, maxLines = 6, overflow = TextOverflow.Ellipsis)
                }
                if (badges.isNotEmpty()) {
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 2.dp)) {
                        badges.forEach { SourceChip(it) }
                    }
                }
            }
            Text(source.origin, style = NP.bodySmall, color = NP.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(140.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

@Composable
private fun SourceChip(text: String, strong: Boolean = false) {
    Box(Modifier.background(if (strong) Color(0x33FFFFFF) else Color(0x1AFFFFFF), RoundedCornerShape(999.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, style = NP.labelSmall.copy(fontSize = 11.sp), color = Color.White.copy(alpha = 0.85f), maxLines = 1)
    }
}

/** Tutto quello che si capisce di una fonte dal suo testo, come le etichette di Nuvio. */
private fun sourceBadges(s: Source): List<String> {
    val text = s.label + " " + s.detail
    val f = s.facts
    val out = mutableListOf<String>()
    if (s.isTorrent) out += "Torrent P2P"
    if (Regex("""(?i)(\[(RD|AD|TB|PM)\+\]|⚡|\bcached\b|in cache)""").containsMatchIn(text)) out += "In cache"
    if (f.resolution > 0) out += if (f.resolution >= 2160) "4K" else "${f.resolution}p"
    if (f.dolbyVision) out += "Dolby Vision"
    if (f.hdr) out += Regex("""(?i)hdr10\+""").find(text)?.let { "HDR10+" } ?: "HDR"
    Regex("""(?i)\b(remux|blu-?ray|web-?dl|webrip|hdtv|dvdrip)\b""").find(text)?.let { out += it.value.uppercase().replace("BLURAY", "BluRay") }
    when {
        Regex("""(?i)\b(hevc|x265|h\.?265)\b""").containsMatchIn(text) -> out += "HEVC"
        Regex("""(?i)\b(x264|h\.?264|avc)\b""").containsMatchIn(text) -> out += "H.264"
        f.av1 -> out += "AV1"
    }
    Regex("""(?i)\b(10[\s-]?bit)\b""").find(text)?.let { out += "10 bit" }
    val audio = listOfNotNull(
        "Atmos".takeIf { Regex("""(?i)atmos""").containsMatchIn(text) },
        when {
            Regex("""(?i)true-?hd""").containsMatchIn(text) -> "TrueHD"
            Regex("""(?i)dts-?hd|dts-?x""").containsMatchIn(text) -> "DTS-HD"
            Regex("""(?i)\bdts\b""").containsMatchIn(text) -> "DTS"
            Regex("""(?i)\b(ddp|dd\+|e-?ac-?3)""").containsMatchIn(text) -> "Dolby Digital+"
            Regex("""(?i)\b(dd|ac-?3)\b""").containsMatchIn(text) -> "Dolby Digital"
            Regex("""(?i)\baac\b""").containsMatchIn(text) -> "AAC"
            else -> null
        },
        Regex("""\b([257]\.[01])\b""").find(text)?.value,
    )
    if (audio.isNotEmpty()) out += audio.joinToString(" ")
    Regex("""(?i)(\d+(?:[.,]\d+)?)\s*Mb(?:/s|ps)""").find(text)?.let { out += "${it.groupValues[1].replace('.', ',')} Mb/s" }
    // Lingue dal testo (ITA-ENG…) o dalle bandiere degli addon (🗣️ 🇮🇹 🇬🇧), solo quelle dell'audio prima dei sottotitoli.
    val flags = mapOf("🇮🇹" to "ITA", "🇬🇧" to "ENG", "🇺🇸" to "ENG", "🇫🇷" to "FRE", "🇩🇪" to "GER", "🇪🇸" to "SPA", "🇵🇹" to "POR", "🇯🇵" to "JPN")
    val audioPart = text.substringBefore("💬")
    val langs = (Regex("""(?i)\b(ita|eng|fre|fra|ger|deu|spa|esp|por|jpn|multi)\b""").findAll(audioPart).map { it.value.uppercase() } +
        flags.filterKeys { audioPart.contains(it) }.values).distinct().toList()
    if (langs.isNotEmpty()) out += langs.joinToString(" · ") else if (f.italianAudio) out += "ITA"
    f.sizeBytes?.let { out += "%.1f GB".format(it / 1_073_741_824.0) }
    Regex("""(?i)(?:👤|👥|seed(?:s|ers)?[:\s]+)\s*(\d+)""").find(text)?.let { out += "${it.groupValues[1]} seed" }
    return out.distinct()
}


/** Le tracce audio o i sottotitoli del video, come nel player di Nuvio; si sceglie con OK. */
@OptIn(UnstableApi::class)


private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

