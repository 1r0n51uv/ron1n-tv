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
import androidx.compose.ui.focus.focusRequester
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
        _ui.value = _ui.value.copy(current = index, message = null)
    }

    private fun sourceKey(s: Source) = s.origin + "|" + s.label + "|" + s.detail

    /** La fonte non parte: si passa da soli alla successiva (il ripiego automatico). */
    fun failCurrent(): Boolean {
        val s = _ui.value
        val failed = s.failed + s.current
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
    var showOsd by remember { mutableStateOf(true) }
    var osdStamp by remember { mutableLongStateOf(0L) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var showSources by remember { mutableStateOf(target.chooseSource) }
    var nextCountdown by remember { mutableStateOf<Int?>(null) }
    var resumeApplied by remember { mutableStateOf(false) }
    // Il caricamento col logo resta finché non si vede il primo fotogramma.
    var firstFrame by remember { mutableStateOf(false) }
    // Barra dei comandi (come Nuvio: pausa, salti, audio, sottotitoli, fonti) e menu delle tracce.
    var controls by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Int?>(null) } // C.TRACK_TYPE_AUDIO o C.TRACK_TYPE_TEXT
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var autoSubsApplied by remember { mutableStateOf(false) }
    val firstControl = remember { FocusRequester() }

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
        }
    }

    // Cambia fonte: nuovo MediaItem con i sottotitoli italiani degli addon (se ce ne sono).
    val currentSource = ui.sources.getOrNull(ui.current)
    LaunchedEffect(currentSource?.url, ui.italianSubs) {
        val src = currentSource ?: return@LaunchedEffect
        autoSubsApplied = false
        val keep = player.currentPosition.takeIf { resumeApplied && it > 0 } ?: target.resumeMs
        val subs = ui.italianSubs.take(3).mapIndexed { i, url ->
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(url))
                .setMimeType(if (url.contains(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                .setLanguage("it").setLabel("Italiano ${i + 1}")
                .build()
        }
        val item = MediaItem.Builder().setUri(src.url).setSubtitleConfigurations(subs).build()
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
            if (nextCountdown == null && target.nextEpisodes.isNotEmpty() && duration > 0 &&
                position >= (outro ?: (duration - 30_000))
            ) nextCountdown = 10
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
    LaunchedEffect(osdStamp, playing) {
        showOsd = true
        if (playing) {
            delay(4000)
            showOsd = false
        }
    }
    LaunchedEffect(showSources) { if (!showSources) runCatching { focus.requestFocus() } }

    fun onBack() {
        when {
            menu != null -> { menu = null; runCatching { firstControl.requestFocus() } }
            controls -> { controls = false; runCatching { focus.requestFocus() } }
            showSources && ui.current >= 0 -> showSources = false
            nextCountdown != null && nextCountdown!! > 0 -> nextCountdown = null
            else -> close()
        }
    }
    BackHandler { onBack() }

    val introEnd = ui.segments?.introEndMs
    val inIntro = currentSource != null && duration > 0 && position > 0 && introEnd != null && position in ((ui.segments?.introStartMs ?: 0) until introEnd - 1500)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            // Indietro gestito qui, prima che Compose lo usi per spostare il fuoco fuori dai gruppi.
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Back && e.type == KeyEventType.KeyUp) { onBack(); true }
                else e.key == Key.Back
            }
            .onKeyEvent { e ->
                if (showSources || controls || menu != null || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                osdStamp++
                when (e.key) {
                    Key.DirectionLeft, Key.MediaRewind -> { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)); true }
                    Key.DirectionRight, Key.MediaFastForward -> { player.seekTo(player.currentPosition + 10_000); true }
                    Key.DirectionCenter, Key.Enter, Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        when {
                            nextCountdown != null -> nextCountdown = 0
                            inIntro -> player.seekTo(introEnd!!)
                            player.isPlaying -> player.pause()
                            else -> player.play()
                        }
                        true
                    }
                    Key.DirectionUp -> { player.pause(); showSources = true; true }
                    // Giù: la barra dei comandi.
                    Key.DirectionDown -> { if (firstFrame) { controls = true }; true }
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
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        val choosing = showSources || (!ui.finding && ui.current < 0 && ui.sources.isNotEmpty())
        if (!firstFrame && !choosing) {
            LoadingOverlay(target)
        } else if (buffering && currentSource != null && !choosing) {
            Box(Modifier.align(Alignment.Center)) { ActivityIndicator(44.dp) }
        }

        // Riquadro in basso: titolo, fonte, barra del tempo.
        AnimatedVisibility(visible = firstFrame && !choosing && (showOsd || !playing || controls), enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xCC000000))).padding(horizontal = 64.dp, vertical = 40.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(target.title, style = TvType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    listOfNotNull(target.subtitle, currentSource?.let { it.origin + " · " + it.label.take(60) }).joinToString("   ·   ").takeIf { it.isNotBlank() }?.let {
                        Text(it, style = TvType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TimeBar(position, duration)
                    Row(Modifier.fillMaxWidth()) {
                        Text(fmt(position), style = TvType.Caption.copy(fontFeatureSettings = "tnum"))
                        Spacer(Modifier.weight(1f))
                        Text(if (duration > 0) "-" + fmt(duration - position) else "", style = TvType.Caption.copy(fontFeatureSettings = "tnum"))
                    }
                    // I comandi, come la barra del player di Nuvio.
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        ControlButton(if (playing) "❚❚ Pausa" else "▶ Riproduci", Modifier.focusRequester(firstControl)) { if (player.isPlaying) player.pause() else player.play() }
                        ControlButton("−10 s") { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) }
                        ControlButton("+30 s") { player.seekTo(player.currentPosition + 30_000) }
                        ControlButton("Audio") { menu = C.TRACK_TYPE_AUDIO }
                        ControlButton("Sottotitoli") { menu = C.TRACK_TYPE_TEXT }
                        ControlButton("Fonti") { player.pause(); controls = false; showSources = true }
                        if (target.nextEpisodes.isNotEmpty()) ControlButton("Prossimo ▶") { nextCountdown = 0 }
                    }
                    if (!controls) Text("OK pausa · ◀ ▶ 10 s · Giù: comandi · Su: fonti · Indietro esce", style = TvType.Caption.copy(color = TvColors.TextTertiary))
                }
            }
        }

        LaunchedEffect(controls) { if (controls) { kotlinx.coroutines.delay(50); runCatching { firstControl.requestFocus() } } }
        menu?.let { type ->
            TrackMenu(type, tracks, player, onClose = { menu = null; runCatching { firstControl.requestFocus() } }, modifier = Modifier.align(Alignment.CenterEnd))
        }

        if (inIntro && nextCountdown == null && firstFrame) {
            GlassPanel(Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = 190.dp), corner = 24.dp) {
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
        if (choosing) {
            // Le fonti non stanno sopra il video: come in Nuvio, sopra lo sfondo del titolo, a video in pausa.
            SourcesScreen(target, ui, positionMs = if (resumeApplied) position else target.resumeMs, onPick = {
                if (it == ui.current) player.play() else { firstFrame = false; vm.choose(it) }
                showSources = false
            })
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** Il caricamento come Nuvio: sfondo del titolo scurito e, al centro, il logo che pulsa lento. */
@Composable
private fun LoadingOverlay(target: PlayTarget) {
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
    }
}

/**
 * Le fonti come in Nuvio: sopra lo sfondo del titolo (il video è in pausa o non è ancora partito), a sinistra
 * logo ed episodio, a destra il pannello di vetro con "Riprendi da", i filtri per fonte e l'elenco.
 */
@Composable
private fun SourcesScreen(target: PlayTarget, ui: PlayUi, positionMs: Long, onPick: (Int) -> Unit) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf<String?>(null) }
    val origins = remember(ui.sources) { ui.sources.map { it.origin }.distinct() }
    val shown = ui.sources.withIndex().filter { filter == null || it.value.origin == filter }
    val first = remember { FocusRequester() }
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
            GlassPanel(Modifier.fillMaxSize(), corner = 28.dp) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (positionMs > 0) {
                        Box(Modifier.background(Color(0x33FFFFFF), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text("Riprendi da ${fmt(positionMs)}", style = TvType.Tab)
                        }
                    }
                    // Filtri per fonte: Tutto, poi ogni addon, plugin o IPTV.
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items((listOf<String?>(null) + origins).size) { i ->
                            val o = (listOf<String?>(null) + origins)[i]
                            FocusCard(Modifier.height(44.dp), corner = 22.dp, glassFill = false, onClick = { filter = o }) { focused ->
                                Box(
                                    Modifier.fillMaxSize().background(
                                        when {
                                            focused -> TvColors.Focus
                                            filter == o -> Color(0x40FFFFFF)
                                            else -> Color.Transparent
                                        },
                                        RoundedCornerShape(22.dp),
                                    ).padding(horizontal = 18.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(o ?: "Tutto", style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text))
                                }
                            }
                        }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(shown, key = { _, it -> it.index }) { pos, (i, s) ->
                            FocusCard(
                                Modifier.fillMaxWidth().height(104.dp).then(if (pos == 0) Modifier.focusRequester(first) else Modifier),
                                corner = 16.dp,
                                onClick = { onPick(i) },
                            ) { focused ->
                                Row(
                                    Modifier.fillMaxSize().background(if (focused) TvColors.Focus else Color.Transparent, RoundedCornerShape(16.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val ink = if (focused) TvColors.FocusText else TvColors.Text
                                    val soft = if (focused) Color(0x99000000) else TvColors.TextSecondary
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(s.label, style = TvType.Tab.copy(color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(s.detail, style = TvType.Caption.copy(color = soft), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        val tags = listOfNotNull(
                                            "ITA".takeIf { s.facts.italianAudio },
                                            s.facts.resolution.takeIf { it > 0 }?.let { "${it}p" },
                                            "HDR".takeIf { s.facts.hdr },
                                            "DV".takeIf { s.facts.dolbyVision },
                                            s.facts.sizeBytes?.let { "%.1f GB".format(it / 1_073_741_824.0) },
                                            "in uso".takeIf { i == ui.current },
                                            "non riuscita".takeIf { i in ui.failed },
                                        )
                                        if (tags.isNotEmpty()) Text(tags.joinToString("  ·  "), style = TvType.Caption.copy(color = soft))
                                    }
                                    Text(s.origin, style = TvType.Caption.copy(color = soft), modifier = Modifier.padding(start = 12.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    // Fuoco sulla prima fonte appena la lista c'è (le righe arrivano dopo il primo disegno).
    val hasRows = shown.isNotEmpty()
    LaunchedEffect(hasRows) {
        if (!hasRows) return@LaunchedEffect
        repeat(20) {
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
            kotlinx.coroutines.delay(50)
        }
    }
}

@Composable
private fun ControlButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // Larghezza sul testo: dentro una riga un FocusCard senza larghezza si prenderebbe tutto lo spazio.
    FocusCard(modifier.height(48.dp).width((label.length * 11 + 48).dp), corner = 24.dp, glassFill = true, onClick = onClick) { focused ->
        Box(
            Modifier.fillMaxSize().background(if (focused) TvColors.Focus else Color.Transparent, RoundedCornerShape(24.dp)).padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text))
        }
    }
}

/** Le tracce audio o i sottotitoli del video, come nel player di Nuvio; si sceglie con OK. */
@OptIn(UnstableApi::class)
@Composable
private fun TrackMenu(type: Int, tracks: Tracks, player: ExoPlayer, onClose: () -> Unit, modifier: Modifier = Modifier) {
    data class Option(val label: String, val group: Tracks.Group?, val index: Int, val selected: Boolean)
    val options = buildList {
        if (type == C.TRACK_TYPE_TEXT) {
            val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            add(Option("Disattivati", null, -1, off))
        }
        tracks.groups.filter { it.type == type }.forEach { g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val lang = f.language?.takeUnless { it.equals("und", true) || it.isBlank() }?.let { java.util.Locale(it).getDisplayLanguage(java.util.Locale.ITALIAN).replaceFirstChar { c -> c.uppercase() } }
                val extra = listOfNotNull(
                    f.label?.takeIf { it != lang },
                    f.sampleMimeType?.substringAfter('/')?.uppercase()?.let { codecName(it) }?.takeIf { type == C.TRACK_TYPE_AUDIO },
                    f.channelCount.takeIf { it > 0 && type == C.TRACK_TYPE_AUDIO }?.let { if (it >= 6) "5.1" else if (it == 2) "Stereo" else "$it ch" },
                ).joinToString(" · ")
                add(Option(listOfNotNull(lang ?: "Traccia ${i + 1}", extra.ifBlank { null }).joinToString(" · "), g, i, g.isTrackSelected(i)))
            }
        }
    }
    val first = remember { FocusRequester() }
    GlassPanel(modifier.padding(end = 48.dp).width(460.dp), corner = 28.dp) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (type == C.TRACK_TYPE_AUDIO) "Audio" else "Sottotitoli", style = TvType.Title)
            if (options.isEmpty()) Text("Nessuna traccia disponibile.", style = TvType.Body.copy(color = TvColors.TextSecondary))
            options.forEachIndexed { n, o ->
                FocusCard(
                    Modifier.fillMaxWidth().height(52.dp).then(if (n == 0) Modifier.focusRequester(first) else Modifier),
                    corner = 14.dp,
                    glassFill = false,
                    onClick = {
                        val b = player.trackSelectionParameters.buildUpon()
                        if (o.group == null) {
                            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        } else {
                            b.setTrackTypeDisabled(type, false)
                                .setOverrideForType(androidx.media3.common.TrackSelectionOverride(o.group.mediaTrackGroup, o.index))
                        }
                        player.trackSelectionParameters = b.build()
                        onClose()
                    },
                ) { focused ->
                    Row(
                        Modifier.fillMaxSize().background(if (focused) TvColors.Focus else Color.Transparent, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (o.selected) "✓" else "", style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text), modifier = Modifier.width(28.dp))
                        Text(o.label, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun TimeBar(position: Long, duration: Long) {
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(Color(0x40FFFFFF), cornerRadius = r)
        if (duration > 0) drawRoundRect(Color.White, size = size.copy(width = size.width * (position.toFloat() / duration).coerceIn(0f, 1f)), cornerRadius = r)
    }
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Nomi dei codec come li scrive Nuvio, invece dei tipi MIME. */
private fun codecName(mime: String): String = when {
    mime.startsWith("MP4A") -> "AAC"
    mime == "AC3" -> "Dolby Digital"
    mime == "EAC3" || mime == "EAC3-JOC" -> "Dolby Digital+"
    mime == "TRUE-HD" -> "TrueHD"
    mime.startsWith("VND.DTS") -> "DTS"
    mime == "MPEG" -> "MP3"
    else -> mime
}
