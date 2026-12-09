package it.ron1n.tv.ui.live

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import it.ron1n.tv.core.iptv.LiveChannel
import it.ron1n.tv.core.iptv.EpgEntry
import it.ron1n.tv.ui.theme.FocusCard
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import it.ron1n.tv.ui.theme.GlassPanel
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType
import kotlinx.coroutines.delay

/**
 * Il canale a schermo intero. Su e Giù cambiano canale nella categoria, OK o un cambio mostrano per qualche
 * secondo il riquadro con nome e programma, Indietro chiude. Un solo stream alla volta (il provider ne
 * concede uno).
 */
@OptIn(UnstableApi::class)
@Composable
fun LivePlayer(channels: List<LiveChannel>, startIndex: Int, onClose: () -> Unit, catchupUrl: String? = null, vm: LiveViewModel = viewModel()) {
    val context = LocalContext.current
    var index by remember { mutableIntStateOf(startIndex) }
    var bannerStamp by remember { mutableIntStateOf(0) }
    var showBanner by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var showList by remember { mutableStateOf(false) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val channel = channels[index]
    val player = remember { ExoPlayer.Builder(context).build().apply { playWhenReady = true } }
    val focus = remember { FocusRequester() }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "Il canale non parte (${e.errorCodeName})."
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) error = null
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(index) {
        error = null
        // Il catch-up vale solo per il canale da cui si parte; cambiando canale si torna alla diretta.
        (if (index == startIndex && catchupUrl != null) catchupUrl else vm.urlOf(channel))?.let { url ->
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
        }
        vm.focusChannel(channel)
    }
    LaunchedEffect(bannerStamp, index) {
        showBanner = true
        delay(4000)
        showBanner = false
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BackHandler { if (showList) showList = false else onClose() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .onKeyEvent { e ->
                if (showList || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionUp, Key.ChannelUp -> { index = (index - 1 + channels.size) % channels.size; true }
                    Key.DirectionDown, Key.ChannelDown -> { index = (index + 1) % channels.size; true }
                    // Sinistra: la guida in sovrimpressione con i canali della categoria.
                    Key.DirectionLeft -> { showList = true; true }
                    Key.DirectionCenter, Key.Enter, Key.DirectionRight -> { bannerStamp++; true }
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
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    this.player = player
                    isFocusable = false
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (showList) {
            ChannelOverlay(channels, index, ui.epg, onFocus = { vm.focusChannel(it) }, onPick = { index = it; showList = false; runCatching { focus.requestFocus() } })
        }
        AnimatedVisibility(
            visible = (showBanner || error != null) && !showList,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp),
        ) {
            val (now, next) = nowNext(ui.epg[channel.streamId])
            GlassPanel(Modifier.width(820.dp), corner = 24.dp) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "), style = TvType.Title)
                    now?.let { Text("Ora  " + it.label(), style = TvType.Body) }
                    next?.let { Text("Dopo  " + it.label(), style = TvType.Body.copy(color = TvColors.TextSecondary)) }
                    error?.let { Text(it, style = TvType.Body.copy(color = TvColors.TextSecondary)) }
                    Text("Su e Giù per cambiare canale · Indietro per uscire", style = TvType.Caption)
                }
            }
        }
    }
}

/** La guida in sovrimpressione: i canali della categoria a sinistra, con ciò che è in onda. */
@Composable
private fun ChannelOverlay(
    channels: List<LiveChannel>,
    current: Int,
    epg: Map<Long, List<EpgEntry>>,
    onFocus: (LiveChannel) -> Unit,
    onPick: (Int) -> Unit,
) {
    val first = remember { FocusRequester() }
    val state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (current - 3).coerceAtLeast(0))
    GlassPanel(Modifier.padding(start = 32.dp, top = 32.dp, bottom = 32.dp).width(520.dp).fillMaxSize(), corner = 24.dp) {
        LazyColumn(state = state, contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(channels, key = { _, c -> c.streamId }) { i, ch ->
                val (now, _) = nowNext(epg[ch.streamId])
                FocusCard(
                    Modifier.fillMaxSize().height(58.dp)
                        .then(if (i == current) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { f -> if (f.isFocused) onFocus(ch) },
                    corner = 12.dp,
                    glassFill = false,
                    onClick = { onPick(i) },
                ) { focused ->
                    Column(
                        Modifier.fillMaxSize().background(if (focused) TvColors.Focus else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text), maxLines = 1)
                        now?.let { Text(it.title, style = TvType.Caption.copy(color = if (focused) Color(0x99000000) else TvColors.TextSecondary), maxLines = 1) }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}
