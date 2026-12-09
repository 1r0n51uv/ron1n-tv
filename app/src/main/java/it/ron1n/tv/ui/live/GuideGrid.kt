package it.ron1n.tv.ui.live

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import it.ron1n.tv.core.iptv.EpgEntry
import it.ron1n.tv.core.iptv.LiveChannel
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DP_PER_MIN = 5.dp
private const val PAST_MIN = 180L
private const val FUTURE_MIN = 360L
private val hm = SimpleDateFormat("HH:mm", Locale.ITALIAN)

/**
 * La guida a griglia, stile TiviMate: canali a sinistra, programmi sull'asse del tempo (3 ore indietro,
 * 6 avanti), una sola barra di scorrimento orizzontale per tutte le righe. OK su ciò che è in onda apre
 * il canale; su un programma passato con ↺ apre il catch-up.
 */
@Composable
fun GuideGrid(
    channels: List<LiveChannel>,
    day: Map<Long, List<EpgEntry>>,
    onNeedDay: (LiveChannel) -> Unit,
    onWatch: (index: Int, catchup: EpgEntry?) -> Unit,
) {
    val now = remember { System.currentTimeMillis() }
    val windowStart = now - PAST_MIN * 60_000
    val windowEnd = now + FUTURE_MIN * 60_000
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(Unit) {
        // Si parte da mezz'ora fa.
        scroll.scrollTo(with(density) { (DP_PER_MIN * (PAST_MIN - 30).toFloat()).roundToPx() })
    }
    Column(Modifier.fillMaxSize()) {
        TimeRuler(windowStart, windowEnd, scroll)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(channels, key = { _, c -> c.streamId }) { index, ch ->
                LaunchedEffect(ch.streamId) { onNeedDay(ch) }
                Row(Modifier.height(56.dp)) {
                    Box(Modifier.width(200.dp).fillMaxHeight().background(Color(0x14FFFFFF), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                        Text(listOfNotNull(ch.number?.toString(), ch.name).joinToString("  "), style = TvType.Caption.copy(color = TvColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(Modifier.padding(start = 6.dp).horizontalScroll(scroll)) {
                        val entries = day[ch.streamId].orEmpty().filter { it.endMs > windowStart && it.startMs < windowEnd }
                        if (entries.isEmpty()) {
                            Cell("Nessuna guida", widthMin = (PAST_MIN + FUTURE_MIN), live = false, archive = false, past = false) { onWatch(index, null) }
                        } else {
                            // Spazio prima del primo programma, per restare allineati all'asse.
                            val lead = ((entries.first().startMs.coerceAtLeast(windowStart) - windowStart) / 60_000)
                            if (lead > 0) Box(Modifier.width(DP_PER_MIN * lead.toFloat()))
                            entries.forEach { e ->
                                val start = e.startMs.coerceAtLeast(windowStart)
                                val end = e.endMs.coerceAtMost(windowEnd)
                                val live = now in e.startMs until e.endMs
                                val past = e.endMs <= now
                                Cell(
                                    hm.format(Date(e.startMs)) + "  " + e.title,
                                    widthMin = ((end - start) / 60_000).coerceAtLeast(6),
                                    live = live,
                                    archive = past && e.hasArchive && ch.catchupDays > 0,
                                    past = past,
                                ) {
                                    when {
                                        live -> onWatch(index, null)
                                        past && e.hasArchive && ch.catchupDays > 0 -> onWatch(index, e)
                                        !past -> onWatch(index, null)
                                    }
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
private fun TimeRuler(start: Long, end: Long, scroll: ScrollState) {
    Row(Modifier.height(30.dp)) {
        Box(Modifier.width(206.dp))
        Row(Modifier.horizontalScroll(scroll, enabled = false)) {
            var t = start - start % (30 * 60_000) + 30 * 60_000
            val first = (t - start) / 60_000
            Box(Modifier.width(DP_PER_MIN * first.toFloat()))
            while (t < end) {
                Box(Modifier.width(DP_PER_MIN * 30f)) { Text(hm.format(Date(t)), style = TvType.Caption) }
                t += 30 * 60_000
            }
        }
    }
}

@Composable
private fun Cell(text: String, widthMin: Long, live: Boolean, archive: Boolean, past: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        Modifier
            .width(DP_PER_MIN * widthMin.toFloat())
            .fillMaxHeight()
            .padding(end = 3.dp)
            .background(
                when {
                    focused -> TvColors.Focus
                    live -> Color(0x33FFFFFF)
                    else -> Color(0x1AFFFFFF)
                },
                RoundedCornerShape(10.dp),
            )
            .border(1.dp, if (live && !focused) Color(0x55FFFFFF) else Color.Transparent, RoundedCornerShape(10.dp))
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyUp && (e.key == Key.DirectionCenter || e.key == Key.Enter)) { onClick(); true } else false
            }
            .focusable(interactionSource = interaction)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val ink = when {
            focused -> TvColors.FocusText
            past && !archive -> TvColors.TextTertiary
            else -> TvColors.Text
        }
        Text((if (archive) "↺ " else "") + text, style = TvType.Caption.copy(color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
