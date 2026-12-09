package it.ron1n.tv.ui.player

/*
 * Il player di Nuvio, portato da ron1n-nuvio (app/src/main/java/com/nuvio/tv/ui/screens/player:
 * PlayerScreen.kt — PlayerControlsOverlay, ControlButton, ProgressBar, SeekOverlay, PlayerClockOverlay,
 * SpeedSelectionDialog, AspectRatioIndicator —, AudioSelectionOverlay.kt, SubtitleSelectionOverlay.kt,
 * PlayerOverlayScaffold.kt, PauseOverlay.kt, PlayerProgressFill.kt, PlayerScrubRates.kt). GPL-3 come Nuvio.
 *
 * Stessa disposizione, misure e colori (tema Bianco di Nuvio); collegato ai nostri dati: ExoPlayer, le
 * tracce di Media3 e PlayTarget. Lasciati fuori: motore mpv, sincronizzazione automatica dei sottotitoli,
 * stile dei sottotitoli, ritardo/amplificazione audio, capitoli, party, segnalazioni.
 */

import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.Text
import it.ron1n.tv.R
import it.ron1n.tv.ui.theme.Inter
import kotlinx.coroutines.delay
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Colori, spazi e testi del player di Nuvio (tema Bianco, il nostro). */
internal object NP {
    val Secondary = Color(0xFFF5F5F5)
    val SecondaryVariant = Color(0xFFE0E0E0)
    val OnSecondary = Color(0xFF111111)
    val TextSecondary = Color(0xFFB3B3B3)
    val TextTertiary = Color(0xFF808080)
    val BackgroundElevated = Color(0xFF1A1A1A)
    val BackgroundCard = Color(0xFF222222)
    val FocusBackground = Color(0xFF303030)
    val FocusRing = Color.White

    val xxs = 2.dp; val xs = 4.dp; val sm = 8.dp; val md = 12.dp; val lg = 16.dp
    val xl = 24.dp; val xxl = 32.dp; val xxxl = 48.dp; val huge = 56.dp
    val radiusSm = 8.dp; val radiusMd = 12.dp; val radiusXl = 20.dp

    val headlineLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 40.sp)
    val headlineMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp)
    val headlineSmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp)
    val titleLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 28.sp)
    val titleMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp)
    val bodyLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp)
    val bodyMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
    val bodySmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val labelLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)
    val labelSmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 14.sp)

    val accentBrush = Brush.horizontalGradient(listOf(Secondary, SecondaryVariant))
}

/** Come PlayerScrubRates di Nuvio: più tieni premuto, più salta. */
internal object PlayerScrubRates {
    fun deltaMsForKeyRepeat(repeatCount: Int, forward: Boolean): Long {
        val count = repeatCount.coerceAtLeast(0)
        val step = when {
            count >= 15 -> 60_000L
            count >= 8 -> 30_000L
            count >= 3 -> 20_000L
            else -> 10_000L
        }
        return if (forward) step else -step
    }
}

internal val PLAYBACK_SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** I formati dello schermo di Nuvio che ExoPlayer sa fare. */
internal enum class AspectMode(val label: String) { ORIGINAL("Adatta (Originale)"), FULL_SCREEN("Taglia"), STRETCH("Allunga") }

internal fun formatTime(millis: Long): String {
    if (millis <= 0) return "0:00"
    val hours = TimeUnit.MILLISECONDS.toHours(millis)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(millis) % 60
    val seconds = TimeUnit.MILLISECONDS.toSeconds(millis) % 60
    return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.US, "%d:%02d", minutes, seconds)
}

/** Una traccia audio o sottotitoli del file, come TrackInfo di Nuvio. */
internal data class TrackInfo(
    val group: Tracks.Group,
    val indexInGroup: Int,
    val index: Int,
    val name: String,
    val language: String?,
    val codec: String?,
    val channelCount: Int?,
    val sampleRate: Int?,
    val isForced: Boolean,
    val isSelected: Boolean,
    /** Sottotitoli: aggiunti da noi dagli addon (non dentro il file). */
    val fromAddon: Boolean,
)

internal fun tracksOf(tracks: Tracks, type: Int): List<TrackInfo> {
    val out = mutableListOf<TrackInfo>()
    tracks.groups.filter { it.type == type }.forEach { g ->
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            val lang = f.language?.takeUnless { it.isBlank() || it.equals("und", true) }
            // I sottotitoli degli addon li aggiungiamo noi come "Italiano 1", "Italiano 2"…
            val fromAddon = type == C.TRACK_TYPE_TEXT && f.label?.matches(Regex("""Italiano \d+""")) == true
            out += TrackInfo(
                group = g,
                indexInGroup = i,
                index = out.size,
                name = f.label?.takeIf { it.isNotBlank() } ?: lang?.let { languageName(it) } ?: "Traccia ${out.size + 1}",
                language = lang,
                codec = f.sampleMimeType?.let { codecName(it) },
                channelCount = f.channelCount.takeIf { it > 0 },
                sampleRate = f.sampleRate.takeIf { it > 0 },
                isForced = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
                isSelected = g.isTrackSelected(i),
                fromAddon = fromAddon,
            )
        }
    }
    return out
}

internal fun languageName(code: String): String =
    Locale(code).getDisplayLanguage(Locale.ITALIAN).replaceFirstChar { it.uppercase() }.ifBlank { code }

/** Nomi dei codec come li scrive Nuvio, invece dei tipi MIME. */
internal fun codecName(mime: String): String {
    val m = mime.substringAfter('/').uppercase()
    return when {
        m.startsWith("MP4A") -> "AAC"
        m == "AC3" -> "Dolby Digital"
        m == "EAC3" || m == "EAC3-JOC" -> "Dolby Digital+"
        m == "TRUE-HD" -> "TrueHD"
        m.startsWith("VND.DTS") -> "DTS"
        m == "MPEG" -> "MP3"
        m == "X-SUBRIP" -> "SRT"
        m == "VTT" -> "VTT"
        m == "X-SSA" -> "ASS"
        m == "X-QUICKTIME-TX3G" -> "TX3G"
        m == "X-MEDIA3-CUES" -> "SRT"
        else -> m
    }
}

// ---------------------------------------------------------------------------------------------
// Barra dei comandi (PlayerControlsOverlay)
// ---------------------------------------------------------------------------------------------

@Composable
internal fun PlayerControlsOverlay(
    title: String,
    episodeInfo: String?,
    year: String?,
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    isPlaying: Boolean,
    hasNext: Boolean,
    hasSubtitles: Boolean,
    hasAudio: Boolean,
    showMore: Boolean,
    playPauseFocusRequester: FocusRequester,
    progressBarFocusRequester: FocusRequester,
    onPlayPause: () -> Unit,
    onPlayNext: () -> Unit,
    onSeekPreview: (Long) -> Unit,
    onSeekCommit: () -> Unit,
    onShowSubtitles: () -> Unit,
    onShowAudio: () -> Unit,
    onShowSources: () -> Unit,
    onShowSpeed: () -> Unit,
    onToggleAspect: () -> Unit,
    onToggleMore: () -> Unit,
    onResetHideTimer: () -> Unit,
    onHideControls: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        // Video scurito dietro i comandi, per leggere testi e pulsanti (niente sfocatura dal vivo su API 30).
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        Box(
            Modifier.fillMaxWidth().height(150.dp).align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))),
        )
        Box(
            Modifier.fillMaxWidth().height(340.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.92f))),
        )
        Column(
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = NP.xxl, vertical = NP.xl),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(title, style = NP.headlineMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!episodeInfo.isNullOrBlank()) {
                    Text(episodeInfo, style = NP.titleMedium, color = Color.White.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!year.isNullOrBlank()) {
                    Text(year, style = NP.bodyMedium, color = Color.White.copy(alpha = 0.68f))
                }
            }
            Spacer(Modifier.height(NP.md))
            ProgressBar(
                currentPosition = positionMs,
                duration = durationMs,
                bufferedPosition = bufferedMs,
                onSeekPreview = onSeekPreview,
                onSeekCommit = onSeekCommit,
                focusRequester = progressBarFocusRequester,
                downFocusRequester = playPauseFocusRequester,
                onUpKey = onHideControls,
                onFocused = onResetHideTimer,
                onClick = onPlayPause,
            )
            Spacer(Modifier.height(NP.lg))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(NP.xs), verticalAlignment = Alignment.CenterVertically) {
                    ControlButton(
                        icon = if (isPlaying) R.drawable.np_pause else R.drawable.np_play,
                        big = true,
                        contentDescription = if (isPlaying) "Pausa" else "Riproduci",
                        onClick = onPlayPause,
                        focusRequester = playPauseFocusRequester,
                        upFocusRequester = progressBarFocusRequester,
                        onDownKey = onHideControls,
                        onFocused = onResetHideTimer,
                    )
                    if (hasNext) {
                        ControlButton(R.drawable.np_skip_next, contentDescription = "Prossimo episodio", onClick = onPlayNext,
                            upFocusRequester = progressBarFocusRequester, onDownKey = onHideControls, onFocused = onResetHideTimer)
                    }
                    if (hasSubtitles) {
                        ControlButton(R.drawable.np_subtitles, big = true, contentDescription = "Sottotitoli", onClick = onShowSubtitles,
                            upFocusRequester = progressBarFocusRequester, onDownKey = onHideControls, onFocused = onResetHideTimer)
                    }
                    if (hasAudio) {
                        ControlButton(R.drawable.np_audio, big = true, contentDescription = "Audio", onClick = onShowAudio,
                            upFocusRequester = progressBarFocusRequester, onDownKey = onHideControls, onFocused = onResetHideTimer)
                    }
                    ControlButton(R.drawable.np_source, big = true, contentDescription = "Fonti", onClick = onShowSources,
                        upFocusRequester = progressBarFocusRequester, onDownKey = onHideControls, onFocused = onResetHideTimer)
                    AnimatedVisibility(
                        visible = showMore,
                        enter = slideInHorizontally(tween(150)) { it / 2 } + fadeIn(tween(150)),
                        exit = slideOutHorizontally(tween(160)) { it / 2 } + fadeOut(tween(160)),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(NP.xs), verticalAlignment = Alignment.CenterVertically) {
                            ControlButton(R.drawable.np_speed, contentDescription = "Velocità", onClick = onShowSpeed,
                                upFocusRequester = progressBarFocusRequester, onDownKey = onHideControls, onFocused = onResetHideTimer)
                            ControlButton(R.drawable.np_aspect, big = true, contentDescription = "Formato", onClick = onToggleAspect,
                                upFocusRequester = progressBarFocusRequester, onDownKey = onHideControls, onFocused = onResetHideTimer)
                        }
                    }
                    ControlButton(
                        if (showMore) R.drawable.np_arrow_left else R.drawable.np_arrow_right,
                        contentDescription = if (showMore) "Chiudi altre azioni" else "Altre azioni",
                        onClick = onToggleMore,
                        upFocusRequester = progressBarFocusRequester, onDownKey = onHideControls, onFocused = onResetHideTimer,
                    )
                }
                Text("${formatTime(positionMs)} / ${formatTime(durationMs)}", style = NP.bodyMedium, color = Color.White.copy(alpha = 0.9f))
            }
        }
    }
}

@Composable
private fun ControlButton(
    icon: Int,
    big: Boolean = false,
    contentDescription: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    onDownKey: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(40.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(if (upFocusRequester != null) Modifier.focusProperties { up = upFocusRequester } else Modifier)
            .onPreviewKeyEvent { keyEvent ->
                val e = keyEvent.nativeKeyEvent
                if (upFocusRequester != null && e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    runCatching { upFocusRequester.requestFocus() }
                    true
                } else if (onDownKey != null && e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    onDownKey()
                    true
                } else {
                    false
                }
            }
            .onFocusChanged { if (it.isFocused) onFocused?.invoke() },
        colors = IconButtonDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        shape = IconButtonDefaults.shape(shape = CircleShape),
    ) {
        Icon(painter = painterResource(icon), contentDescription = contentDescription, modifier = Modifier.size(if (big) 20.dp else 24.dp))
    }
}

@Composable
internal fun ProgressBar(
    currentPosition: Long,
    duration: Long,
    onSeekPreview: (Long) -> Unit,
    onSeekCommit: () -> Unit,
    focusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onUpKey: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    bufferedPosition: Long = 0L,
) {
    val progress = if (duration > 0) (currentPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val bufferedProgress = if (duration > 0 && bufferedPosition > currentPosition) (bufferedPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val animatedProgress by animateFloatAsState(progress, tween(100), label = "progress")
    val animatedBuffered by animateFloatAsState(bufferedProgress, tween(200), label = "buffered")
    var isFocused by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(NP.md)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(if (downFocusRequester != null) Modifier.focusProperties { down = downFocusRequester } else Modifier)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            }
            .focusable(enabled = focusRequester != null)
            .onPreviewKeyEvent { keyEvent ->
                val e = keyEvent.nativeKeyEvent
                if (e.action == KeyEvent.ACTION_UP) {
                    return@onPreviewKeyEvent when (e.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { onSeekCommit(); true }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> onClick != null
                        else -> false
                    }
                }
                if (e.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (e.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (onClick != null) { if (e.repeatCount == 0) onClick(); true } else false
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (downFocusRequester != null) { runCatching { downFocusRequester.requestFocus() }; true } else false
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (onUpKey != null) { onUpKey(); true } else false
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { onSeekPreview(PlayerScrubRates.deltaMsForKeyRepeat(e.repeatCount, forward = false)); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { onSeekPreview(PlayerScrubRates.deltaMsForKeyRepeat(e.repeatCount, forward = true)); true }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isFocused) NP.md else NP.sm)
                .clip(RoundedCornerShape(3.dp))
                .background(if (isFocused) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.3f))
                .drawBehind {
                    val radius = CornerRadius(3.dp.toPx())
                    val buffered = animatedBuffered.coerceIn(0f, 1f)
                    if (buffered > 0f) {
                        drawRoundRect(color = NP.Secondary.copy(alpha = 0.35f), size = Size(size.width * buffered, size.height), cornerRadius = radius)
                    }
                    val played = animatedProgress.coerceIn(0f, 1f)
                    if (played > 0f) {
                        inset(left = 0f, top = 0f, right = size.width * (1f - played), bottom = 0f) {
                            drawRoundRect(brush = NP.accentBrush, cornerRadius = radius)
                        }
                    }
                },
        )
    }
}

/** Barra sola mentre si scorre a comandi chiusi (SeekOverlay di Nuvio). */
@Composable
internal fun SeekOverlay(currentPosition: Long, duration: Long, bufferedPosition: Long) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NP.xxl, vertical = NP.xl)) {
        ProgressBar(currentPosition = currentPosition, duration = duration, onSeekPreview = {}, onSeekCommit = {}, bufferedPosition = bufferedPosition)
        Spacer(Modifier.height(NP.md))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text("${formatTime(currentPosition)} / ${formatTime(duration)}", style = NP.bodyMedium, color = Color.White.copy(alpha = 0.9f))
        }
    }
}

/** Ora e "Finisce alle" in alto a destra, con i comandi aperti (PlayerClockOverlay). */
@Composable
internal fun PlayerClockOverlay(currentPosition: Long, duration: Long, playbackSpeed: Float) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val context = LocalContext.current
    val timeFormatter = remember(context) { DateFormat.getTimeFormat(context) }
    LaunchedEffect(Unit) {
        while (true) {
            val current = System.currentTimeMillis()
            nowMs = current
            delay((1_000L - (current % 1_000L)).coerceAtLeast(250L))
        }
    }
    val effectiveSpeed = playbackSpeed.takeIf { it > 0f } ?: 1f
    val remainingMs = kotlin.math.ceil((duration - currentPosition).coerceAtLeast(0L) / effectiveSpeed.toDouble()).toLong()
    val endTimeText = if (duration > 0L) timeFormatter.format(Date(nowMs + remainingMs)) else "--:--"
    Column(modifier = Modifier.padding(NP.xxs), horizontalAlignment = Alignment.End) {
        Text(timeFormatter.format(Date(nowMs)), style = NP.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = Color.White.copy(alpha = 0.96f))
        Text("Finisce alle: $endTimeText", style = NP.bodyMedium.copy(fontSize = 10.sp), color = Color.White.copy(alpha = 0.78f))
    }
}

@Composable
internal fun AspectRatioIndicator(text: String) {
    Row(
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(NP.xl))
            .padding(horizontal = 20.dp, vertical = NP.md),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).background(Color(0xFF3B3B3B), CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.np_aspect), contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(NP.md))
        Text(text, style = NP.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = Color.White)
    }
}

// ---------------------------------------------------------------------------------------------
// Pannelli: impalcatura comune (PlayerOverlayScaffold)
// ---------------------------------------------------------------------------------------------

@Composable
internal fun PlayerOverlayScaffold(
    visible: Boolean,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    topEndContent: (@Composable () -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(250)), exit = fadeOut(tween(200)), modifier = modifier) {
        Box(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val horizontal = Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.88f), Color.Transparent), startX = 0f, endX = size.width)
                        val vertical = Brush.verticalGradient(
                            colorStops = arrayOf(0f to Color.Black.copy(alpha = 0.6f), 0.3f to Color.Black.copy(alpha = 0.4f), 0.6f to Color.Black.copy(alpha = 0.2f), 1f to Color.Transparent),
                        )
                        onDrawBehind {
                            drawRect(brush = horizontal)
                            drawRect(color = Color.Black.copy(alpha = 0.5f))
                            drawRect(brush = vertical)
                        }
                    }
                    .padding(contentPadding),
            ) {
                if (topEndContent != null) Box(Modifier.align(Alignment.TopEnd)) { topEndContent() }
                content()
            }
        }
    }
}

@Composable
private fun overlayCardColors(selected: Boolean) = CardDefaults.colors(
    containerColor = if (selected) NP.Secondary else Color.Transparent,
    focusedContainerColor = if (selected) NP.Secondary else Color.Transparent,
)

@Composable
private fun overlayCardBorder() = CardDefaults.border(
    border = Border(border = BorderStroke(NP.xxs, Color.Transparent), shape = RoundedCornerShape(NP.radiusMd)),
    focusedBorder = Border(border = BorderStroke(NP.xxs, NP.FocusRing), shape = RoundedCornerShape(NP.radiusMd)),
)

// ---------------------------------------------------------------------------------------------
// Audio (AudioSelectionOverlay)
// ---------------------------------------------------------------------------------------------

@Composable
internal fun AudioSelectionOverlay(visible: Boolean, tracks: List<TrackInfo>, onTrackSelected: (TrackInfo) -> Unit) {
    val tracksFocusRequester = remember { FocusRequester() }
    LaunchedEffect(visible, tracks.size) {
        if (!visible || tracks.isEmpty()) return@LaunchedEffect
        delay(120)
        runCatching { tracksFocusRequester.requestFocus() }
    }
    PlayerOverlayScaffold(visible = visible, contentPadding = PaddingValues(start = 44.dp, end = 44.dp, top = 28.dp, bottom = 64.dp)) {
        Column(modifier = Modifier.width(724.dp).align(Alignment.BottomStart).fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
            Text("Audio", style = NP.headlineMedium, color = Color.White, modifier = Modifier.padding(bottom = NP.sm))
            Column(modifier = Modifier.width(444.dp).padding(bottom = NP.sm)) {
                if (tracks.isEmpty()) {
                    Text("Predefinito (file multimediale)", style = NP.bodyLarge, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(top = NP.sm, bottom = NP.md))
                } else {
                    val selected = tracks.firstOrNull { it.isSelected } ?: tracks.first()
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(top = NP.sm, bottom = NP.sm),
                        modifier = Modifier.heightIn(max = 620.dp).fillMaxWidth(),
                    ) {
                        items(tracks, key = { it.index }) { track ->
                            AudioTrackCard(track, focusRequester = if (track == selected) tracksFocusRequester else null) { onTrackSelected(track) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioTrackCard(track: TrackInfo, focusRequester: FocusRequester?, onClick: () -> Unit) {
    val isSelected = track.isSelected
    val metadata = listOfNotNull(track.codec, track.channelCount?.let { "$it ch" }, track.sampleRate?.let { "${it / 1000} kHz" }).joinToString(" | ")
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
        colors = overlayCardColors(isSelected),
        shape = CardDefaults.shape(RoundedCornerShape(NP.radiusMd)),
        border = overlayCardBorder(),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f),
    ) {
        val primary = if (isSelected) NP.OnSecondary else Color.White
        val secondary = if (isSelected) NP.OnSecondary.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.72f)
        val meta = if (isSelected) NP.OnSecondary.copy(alpha = 0.72f) else NP.TextTertiary
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = NP.md, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(track.name, style = NP.titleMedium, color = primary)
                if (!track.language.isNullOrBlank() && languageName(track.language) != track.name) {
                    Text(languageName(track.language), style = NP.bodySmall, color = secondary)
                }
                if (metadata.isNotBlank()) Text(metadata, style = NP.bodySmall, color = meta)
            }
            if (isSelected) Icon(painterResource(R.drawable.np_check), contentDescription = null, tint = NP.OnSecondary)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sottotitoli (SubtitleSelectionOverlay: colonna Lingue e colonna Sottotitoli)
// ---------------------------------------------------------------------------------------------

private const val OFF_KEY = "__off__"
private const val UNKNOWN_KEY = "__und__"

private fun languageKey(t: TrackInfo): String = t.language?.lowercase()?.let {
    when (it) { "ita" -> "it"; "eng" -> "en"; "fre", "fra" -> "fr"; "ger", "deu" -> "de"; "spa" -> "es"; "por" -> "pt"; "jpn" -> "ja"; else -> it }
} ?: UNKNOWN_KEY

@Composable
internal fun SubtitleSelectionOverlay(visible: Boolean, tracks: List<TrackInfo>, onTrackSelected: (TrackInfo) -> Unit, onDisable: () -> Unit) {
    val selectedTrack = tracks.firstOrNull { it.isSelected }
    // Lingue: "Nessuno" e poi le lingue, l'italiano per primo (come le lingue preferite di Nuvio).
    val languages = remember(tracks) {
        val counts = linkedMapOf<String, Int>()
        tracks.forEach { counts[languageKey(it)] = (counts[languageKey(it)] ?: 0) + 1 }
        listOf(Triple(OFF_KEY, "Nessuno", 0)) + counts.entries
            .sortedWith(compareBy({ if (it.key == "it") 0 else if (it.key == UNKNOWN_KEY) 2 else 1 }, { if (it.key == UNKNOWN_KEY) "" else languageName(it.key) }))
            .map { Triple(it.key, if (it.key == UNKNOWN_KEY) "Sconosciuta" else languageName(it.key), it.value) }
    }
    var selectedLanguage by remember(visible) { mutableStateOf(selectedTrack?.let { languageKey(it) } ?: OFF_KEY) }
    val options = tracks.filter { selectedLanguage != OFF_KEY && languageKey(it) == selectedLanguage }
    val languageRequesters = remember(languages) { languages.associate { it.first to FocusRequester() } }
    val optionRequesters = remember(tracks) { tracks.associate { it.index to FocusRequester() } }

    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        delay(120)
        val target = selectedTrack?.let { optionRequesters[it.index] } ?: languageRequesters[selectedLanguage]
        runCatching { target?.requestFocus() }
    }
    fun focusOptions() {
        val target = (options.firstOrNull { it.isSelected } ?: options.firstOrNull())?.let { optionRequesters[it.index] } ?: return
        runCatching { target.requestFocus() }
    }

    PlayerOverlayScaffold(visible = visible, contentPadding = PaddingValues(start = 52.dp, end = 52.dp, top = 36.dp, bottom = 76.dp)) {
        Column(modifier = Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.Bottom) {
            Text("Sottotitoli", style = NP.headlineMedium, color = Color.White, modifier = Modifier.padding(bottom = NP.md))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                RailColumn(width = 200.dp, title = "Lingue") {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(NP.xs),
                        contentPadding = PaddingValues(top = NP.sm, bottom = NP.sm),
                        modifier = Modifier.heightIn(max = 720.dp),
                    ) {
                        items(languages, key = { it.first }) { (key, label, count) ->
                            SubtitleLanguageCard(
                                label = label,
                                count = count,
                                isSelected = key == selectedLanguage,
                                focusRequester = languageRequesters[key],
                                onMoveRight = if (selectedLanguage != OFF_KEY && options.isNotEmpty()) ({ focusOptions() }) else null,
                                onClick = {
                                    selectedLanguage = key
                                    if (key == OFF_KEY) onDisable()
                                },
                            )
                        }
                    }
                }
                if (selectedLanguage != OFF_KEY) {
                    RailColumn(width = 300.dp, title = "Sottotitoli") {
                        if (options.isEmpty()) {
                            OverlayEmptyCard("Nessun sottotitolo trovato")
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(NP.xs),
                                contentPadding = PaddingValues(top = NP.sm, bottom = NP.sm),
                                modifier = Modifier.heightIn(max = 720.dp),
                            ) {
                                items(options, key = { it.index }) { t ->
                                    SubtitleOptionCard(
                                        track = t,
                                        focusRequester = optionRequesters[t.index],
                                        onMoveLeft = { runCatching { languageRequesters[selectedLanguage]?.requestFocus() } },
                                        onClick = { onTrackSelected(t) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RailColumn(width: androidx.compose.ui.unit.Dp, title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.width(width), verticalArrangement = Arrangement.spacedBy(NP.sm)) {
        Text(title, style = NP.labelLarge, color = NP.TextTertiary)
        content()
    }
}

@Composable
private fun SubtitleLanguageCard(label: String, count: Int, isSelected: Boolean, focusRequester: FocusRequester?, onMoveRight: (() -> Unit)?, onClick: () -> Unit) {
    val textColor = if (isSelected) NP.OnSecondary else Color.White
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) return@onPreviewKeyEvent false
                val moveRight = onMoveRight ?: return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.action) {
                    KeyEvent.ACTION_DOWN -> { moveRight(); true }
                    KeyEvent.ACTION_UP -> true
                    else -> false
                }
            },
        colors = overlayCardColors(isSelected),
        shape = CardDefaults.shape(RoundedCornerShape(NP.radiusMd)),
        border = overlayCardBorder(),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = NP.bodyLarge, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (count > 0) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .background(if (isSelected) Color.White.copy(alpha = 0.18f) else NP.Secondary.copy(alpha = 0.85f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("$count", style = NP.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = if (isSelected) NP.OnSecondary else NP.OnSecondary)
                }
            }
        }
    }
}

@Composable
private fun SubtitleOptionCard(track: TrackInfo, focusRequester: FocusRequester?, onMoveLeft: () -> Unit, onClick: () -> Unit) {
    val selected = track.isSelected
    val titleColor = if (selected) NP.OnSecondary else Color.White
    val metaColor = if (selected) NP.OnSecondary.copy(alpha = 0.72f) else NP.TextTertiary
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.keyCode != KeyEvent.KEYCODE_DPAD_LEFT) return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.action) {
                    KeyEvent.ACTION_DOWN -> { onMoveLeft(); true }
                    KeyEvent.ACTION_UP -> true
                    else -> false
                }
            },
        colors = overlayCardColors(selected),
        shape = CardDefaults.shape(RoundedCornerShape(NP.radiusMd)),
        border = overlayCardBorder(),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = NP.md, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(if (track.fromAddon) "Addon" else "Integrati", selected)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(track.name, style = NP.bodyLarge, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    track.codec?.let { Chip(it, selected) }
                }
                if (track.isForced) Text("Forzati", style = NP.bodySmall, color = metaColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (selected) Icon(painterResource(R.drawable.np_check), contentDescription = null, tint = NP.OnSecondary)
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean) {
    Box(
        modifier = Modifier
            .background(if (selected) NP.OnSecondary.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(999.dp))
            .padding(horizontal = NP.sm, vertical = 3.dp),
    ) {
        Text(label, style = NP.labelSmall, color = if (selected) NP.OnSecondary.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.78f), maxLines = 1, softWrap = false)
    }
}

@Composable
private fun OverlayEmptyCard(text: String) {
    Box(
        Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(NP.radiusMd)).padding(horizontal = NP.md, vertical = NP.md),
    ) {
        Text(text, style = NP.bodyMedium, color = NP.TextSecondary)
    }
}

// ---------------------------------------------------------------------------------------------
// Velocità (SpeedSelectionDialog)
// ---------------------------------------------------------------------------------------------

@Composable
internal fun SpeedSelectionDialog(currentSpeed: Float, onSpeedSelected: (Float) -> Unit) {
    val selectedIndex = remember(currentSpeed) { PLAYBACK_SPEEDS.indices.minByOrNull { kotlin.math.abs(PLAYBACK_SPEEDS[it] - currentSpeed) } ?: 0 }
    val requesters = remember { PLAYBACK_SPEEDS.map { FocusRequester() } }
    LaunchedEffect(selectedIndex) { delay(50); runCatching { requesters[selectedIndex].requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Box(Modifier.width(300.dp).clip(RoundedCornerShape(NP.radiusXl)).background(NP.BackgroundElevated)) {
            Column(Modifier.padding(NP.xl)) {
                Text("Velocità di riproduzione", style = NP.headlineSmall, color = Color.White, modifier = Modifier.padding(bottom = NP.lg))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(NP.sm), contentPadding = PaddingValues(top = NP.xs), modifier = Modifier.heightIn(max = 520.dp)) {
                    itemsIndexed(PLAYBACK_SPEEDS) { index, speed ->
                        val isSelected = speed == currentSpeed
                        Card(
                            onClick = { onSpeedSelected(speed) },
                            modifier = Modifier.fillMaxWidth().focusRequester(requesters[index]),
                            colors = CardDefaults.colors(
                                containerColor = if (isSelected) NP.Secondary.copy(alpha = 0.2f) else NP.BackgroundCard,
                                focusedContainerColor = NP.FocusBackground,
                            ),
                            shape = CardDefaults.shape(RoundedCornerShape(NP.radiusSm)),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = NP.lg, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(if (speed == 1f) "Normale" else "${speed}x", style = NP.bodyLarge, color = Color.White)
                                if (isSelected) Icon(painterResource(R.drawable.np_check), contentDescription = "Selezionata", tint = NP.Secondary, modifier = Modifier.size(NP.xl))
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// In pausa (PauseOverlay): "Stai guardando", logo, anno ed episodio, trama.
// ---------------------------------------------------------------------------------------------

@Composable
internal fun PauseOverlay(visible: Boolean, title: String, logo: String?, episodeTitle: String?, season: Int?, episode: Int?, year: String?, description: String?) {
    PlayerOverlayScaffold(
        visible = visible,
        contentPadding = PaddingValues(start = NP.huge, end = NP.huge, top = 40.dp, bottom = 120.dp),
        topEndContent = { PauseOverlayClock() },
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
            Text("Stai guardando", style = NP.bodyLarge, color = NP.TextTertiary)
            Spacer(Modifier.height(NP.md))
            var logoFailed by remember(logo) { mutableStateOf(false) }
            if (!logo.isNullOrBlank() && !logoFailed) {
                coil3.compose.AsyncImage(
                    model = coil3.request.ImageRequest.Builder(LocalContext.current).data(logo).build(),
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier.height(96.dp),
                    onError = { logoFailed = true },
                )
            } else {
                Text(title, style = NP.headlineLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (!year.isNullOrBlank()) {
                val ep = if (season != null && episode != null) " • S$season E$episode" else ""
                Text("$year$ep", style = NP.bodyLarge, color = NP.TextSecondary, modifier = Modifier.padding(top = NP.sm))
            }
            if (!episodeTitle.isNullOrBlank()) {
                Text(episodeTitle, style = NP.titleLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = NP.md))
            }
            if (!description.isNullOrBlank()) {
                Text(description, style = NP.bodyLarge, color = NP.TextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = NP.lg))
            }
        }
    }
}

@Composable
private fun PauseOverlayClock() {
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val context = LocalContext.current
    val formatter = remember(context) { DateFormat.getTimeFormat(context) }
    LaunchedEffect(Unit) {
        while (true) {
            val current = System.currentTimeMillis()
            nowMillis = current
            delay((60_000L - (current % 60_000L)).coerceAtLeast(1_000L))
        }
    }
    Text(formatter.format(Date(nowMillis)), style = NP.headlineSmall.copy(fontWeight = FontWeight.Normal, fontSize = 34.sp), color = Color.White.copy(alpha = 0.95f))
}

// ---------------------------------------------------------------------------------------------
// Consenso al P2P (come Nuvio, la prima volta che si apre una fonte torrent)
// ---------------------------------------------------------------------------------------------

@Composable
internal fun P2pConsentDialog(onEnable: () -> Unit, onCancel: () -> Unit) {
    val enable = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); runCatching { enable.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(560.dp).clip(RoundedCornerShape(NP.radiusXl)).background(NP.BackgroundElevated).padding(NP.xl),
            verticalArrangement = Arrangement.spacedBy(NP.lg),
        ) {
            Text("Streaming P2P", style = NP.headlineSmall, color = Color.White)
            Text(
                "Questo flusso utilizza la tecnologia peer-to-peer (P2P). Abilitando il P2P, riconosci e accetti che:\n\n" +
                    "• Il tuo indirizzo IP sarà visibile agli altri peer nella rete\n" +
                    "• Sei l'unico responsabile per i contenuti a cui accedi\n" +
                    "• Confermi di avere il diritto legale di trasmettere questo contenuto nella tua giurisdizione\n" +
                    "• ron1n-tv non ospita, distribuisce o controlla alcun contenuto P2P\n\n" +
                    "L'utilizzo di questa funzione è interamente a tuo rischio. Il P2P può essere disabilitato in qualsiasi momento nelle Impostazioni.",
                style = NP.bodyMedium,
                color = NP.TextSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(NP.md), modifier = Modifier.align(Alignment.End)) {
                DialogButton("Annulla", primary = false, onClick = onCancel)
                DialogButton("Abilita P2P", primary = true, onClick = onEnable, modifier = Modifier.focusRequester(enable))
            }
        }
    }
}

@Composable
private fun DialogButton(text: String, primary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.tv.material3.Button(
        onClick = onClick,
        modifier = modifier,
        colors = androidx.tv.material3.ButtonDefaults.colors(
            containerColor = if (primary) NP.Secondary else NP.BackgroundCard,
            contentColor = if (primary) NP.OnSecondary else NP.TextSecondary,
            focusedContainerColor = if (primary) NP.SecondaryVariant else NP.FocusBackground,
            focusedContentColor = if (primary) NP.OnSecondary else Color.White,
        ),
        border = androidx.tv.material3.ButtonDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(NP.xxs, if (primary) NP.SecondaryVariant else NP.FocusRing),
                shape = RoundedCornerShape(NP.radiusMd),
            ),
        ),
        shape = androidx.tv.material3.ButtonDefaults.shape(RoundedCornerShape(NP.radiusMd)),
        scale = androidx.tv.material3.ButtonDefaults.scale(focusedScale = 1f),
    ) {
        Text(text, style = NP.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
