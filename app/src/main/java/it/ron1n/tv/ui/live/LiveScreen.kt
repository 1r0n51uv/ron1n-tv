package it.ron1n.tv.ui.live

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import it.ron1n.tv.core.iptv.EpgEntry
import it.ron1n.tv.core.iptv.LiveCategory
import it.ron1n.tv.core.iptv.LiveChannel
import it.ron1n.tv.graph
import it.ron1n.tv.ui.home.ActivityIndicator
import it.ron1n.tv.ui.home.CalmPlaceholder
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.GlassPanel
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LiveUi(
    val configured: Boolean = true,
    val loading: Boolean = true,
    val error: String? = null,
    val categories: List<LiveCategory> = emptyList(),
    val selected: String? = null,
    val channels: List<LiveChannel> = emptyList(),
    val epg: Map<Long, List<EpgEntry>> = emptyMap(),
    val day: Map<Long, List<EpgEntry>> = emptyMap(),
    val grid: Boolean = false,
)

class LiveViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val _ui = MutableStateFlow(LiveUi(configured = graph.xtream != null))
    val ui = _ui.asStateFlow()
    private var all: List<LiveChannel> = emptyList()
    private var epgJob: Job? = null

    init {
        viewModelScope.launch {
            graph.iptv.collectLatest { reload() }
        }
    }

    private suspend fun reload() {
        val client = graph.xtream
        if (client == null) {
            _ui.value = LiveUi(configured = false, loading = false)
            return
        }
        _ui.value = LiveUi(loading = true)
        runCatching {
            val cats = client.liveCategories()
            all = client.liveChannels()
            // Solo categorie con canali, nell'ordine del provider.
            val used = all.flatMap { it.categoryIds }.toSet()
            cats.filter { it.id in used }
        }.onSuccess { cats ->
            val first = cats.firstOrNull()?.id
            _ui.value = LiveUi(loading = false, categories = cats, selected = first, channels = channelsOf(first))
        }.onFailure { e ->
            android.util.Log.w("ron1n-iptv", "canali non caricati: ${e.javaClass.simpleName}")
            _ui.value = LiveUi(loading = false, error = "Non riesco a raggiungere il provider IPTV.")
        }
    }

    private fun channelsOf(category: String?) =
        all.filter { category in it.categoryIds }.sortedWith(compareBy({ it.number ?: Int.MAX_VALUE }, { it.name }))

    fun select(category: String) {
        if (_ui.value.selected == category) return
        _ui.value = _ui.value.copy(selected = category, channels = channelsOf(category))
    }

    /** La guida del canale a fuoco, dopo un attimo: scorrendo veloce non si fanno richieste inutili. */
    fun focusChannel(channel: LiveChannel) {
        if (_ui.value.epg.containsKey(channel.streamId)) return
        epgJob?.cancel()
        epgJob = viewModelScope.launch {
            delay(350)
            val entries = runCatching { graph.xtream?.shortEpg(channel.streamId) }.getOrNull().orEmpty()
            _ui.value = _ui.value.copy(epg = _ui.value.epg + (channel.streamId to entries))
        }
    }

    fun urlOf(channel: LiveChannel) = graph.xtream?.liveUrl(channel.streamId)

    fun setGrid(on: Boolean) { _ui.value = _ui.value.copy(grid = on) }

    private val dayLoading = mutableSetOf<Long>()
    fun needDay(channel: LiveChannel) {
        if (_ui.value.day.containsKey(channel.streamId) || !dayLoading.add(channel.streamId)) return
        viewModelScope.launch {
            val entries = runCatching { graph.xtream?.dayEpg(channel.streamId) }.getOrNull().orEmpty()
            _ui.value = _ui.value.copy(day = _ui.value.day + (channel.streamId to entries))
        }
    }

    fun catchupUrl(channel: LiveChannel, e: EpgEntry) =
        graph.xtream?.timeshiftUrl(channel.streamId, e.startMs, ((e.endMs - e.startMs) / 60_000).toInt().coerceAtLeast(1))
}

private val hhmm = SimpleDateFormat("HH:mm", Locale.ITALIAN)

fun nowNext(entries: List<EpgEntry>?, now: Long = System.currentTimeMillis()): Pair<EpgEntry?, EpgEntry?> {
    if (entries.isNullOrEmpty()) return null to null
    val current = entries.firstOrNull { now in it.startMs until it.endMs }
    val next = entries.firstOrNull { it.startMs >= (current?.endMs ?: now) }
    return current to next
}

fun EpgEntry.label() = hhmm.format(Date(startMs)) + "  " + title

/** TV in diretta: categorie a sinistra, canali a destra con ciò che è in onda. OK apre il canale. */
@Composable
fun LiveScreen(entry: FocusRequester, onPlay: (List<LiveChannel>, Int) -> Unit, onCatchup: (List<LiveChannel>, Int, String) -> Unit = { l, i, _ -> onPlay(l, i) }, vm: LiveViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    when {
        !ui.configured -> CalmPlaceholder("Nessuna sorgente IPTV: configurala dal telefono in Impostazioni.")
        ui.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ActivityIndicator() }
        ui.error != null -> CalmPlaceholder(ui.error!!)
        else -> Row(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            GlassPanel(Modifier.width(260.dp).fillMaxHeight(), corner = 24.dp) {
                LazyColumn(contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(ui.categories, key = { _, c -> c.id }) { i, cat ->
                        ListRow(
                            selected = cat.id == ui.selected,
                            modifier = (if (i == 0) Modifier.focusRequester(entry) else Modifier)
                                .onFocusChanged { if (it.isFocused) vm.select(cat.id) },
                        ) { focused ->
                            Text(cat.name, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Elenco o guida a griglia.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ListRow(selected = !ui.grid, modifier = Modifier.width(120.dp), onClick = { vm.setGrid(false) }) { f ->
                        Text("Canali", style = TvType.Tab.copy(color = if (f) TvColors.FocusText else TvColors.Text))
                    }
                    ListRow(selected = ui.grid, modifier = Modifier.width(120.dp), onClick = { vm.setGrid(true) }) { f ->
                        Text("Guida", style = TvType.Tab.copy(color = if (f) TvColors.FocusText else TvColors.Text))
                    }
                }
                if (ui.grid) {
                    GuideGrid(
                        channels = ui.channels,
                        day = ui.day,
                        onNeedDay = vm::needDay,
                        onWatch = { index, e ->
                            val ch = ui.channels[index]
                            val url = e?.let { vm.catchupUrl(ch, it) }
                            if (url != null) onCatchup(ui.channels, index, url) else onPlay(ui.channels, index)
                        },
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(ui.channels, key = { _, c -> c.streamId }) { index, ch ->
                            ChannelRow(ch, ui.epg[ch.streamId], onFocus = { vm.focusChannel(ch) }, onClick = { onPlay(ui.channels, index) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListRow(selected: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable (Boolean) -> Unit) {
    FocusCard(modifier.fillMaxWidth().height(44.dp), corner = 12.dp, glassFill = false, onClick = onClick) { focused ->
        Box(
            Modifier.fillMaxSize().background(
                when {
                    focused -> TvColors.Focus
                    selected -> TvColors.Separator
                    else -> Color.Transparent
                },
                RoundedCornerShape(12.dp),
            ).padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) { content(focused) }
    }
}

@Composable
private fun ChannelRow(channel: LiveChannel, epg: List<EpgEntry>?, onFocus: () -> Unit, onClick: () -> Unit) {
    val context = LocalContext.current
    val (now, next) = nowNext(epg)
    FocusCard(
        Modifier.fillMaxWidth().height(64.dp).onFocusChanged { if (it.isFocused) onFocus() },
        corner = 14.dp,
        onClick = onClick,
    ) { focused ->
        Row(
            Modifier.fillMaxSize().background(if (focused) TvColors.Focus else Color.Transparent, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val ink = if (focused) TvColors.FocusText else TvColors.Text
            Text((channel.number ?: "").toString(), style = TvType.Caption.copy(color = if (focused) TvColors.FocusText else TvColors.TextSecondary, fontFeatureSettings = "tnum"), modifier = Modifier.width(40.dp))
            Box(Modifier.size(64.dp, 40.dp), contentAlignment = Alignment.Center) {
                if (channel.logo != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(channel.logo).size(128, 80).build(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(channel.name, style = TvType.Tab.copy(color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = listOfNotNull(now?.title, next?.let { "poi " + it.label() }).joinToString("   ·   ")
                if (line.isNotBlank()) {
                    Text(line, style = TvType.Caption.copy(color = if (focused) Color(0x99000000) else TvColors.TextSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (channel.catchupDays > 0) Text("↺ ${channel.catchupDays} g", style = TvType.Caption.copy(color = if (focused) Color(0x99000000) else TvColors.TextTertiary))
        }
    }
}
