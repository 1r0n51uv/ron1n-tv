package it.ron1n.tv.ui.detail

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import it.ron1n.tv.core.addons.CINEMETA_URL
import it.ron1n.tv.core.addons.MetaDetail
import it.ron1n.tv.core.addons.MetaPreview
import it.ron1n.tv.core.addons.MetaVideo
import it.ron1n.tv.graph
import it.ron1n.tv.ui.home.ActivityIndicator
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DetailUi(val loading: Boolean = true, val meta: MetaDetail? = null)

class DetailViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val _ui = MutableStateFlow(DetailUi())
    val ui = _ui.asStateFlow()
    private var loadedFor: String? = null

    fun load(preview: MetaPreview) {
        val key = preview.type + ":" + preview.id
        if (loadedFor == key) return
        loadedFor = key
        _ui.value = DetailUi()
        viewModelScope.launch {
            val type = if (preview.type.lowercase() in setOf("series", "tv", "show")) "series" else "movie"
            val meta = runCatching { graph.addonClient.meta(CINEMETA_URL, type, preview.id) }.getOrNull()
            _ui.value = DetailUi(loading = false, meta = meta)
        }
    }
}

/**
 * La scheda del titolo: qui sì la copertina grande (non in Home), trama, dati, Riproduci/Riprendi e, per
 * le serie, stagioni ed episodi. Il Play arriva con il blocco fonti: per ora il pulsante lo dice.
 */
@Composable
fun DetailScreen(preview: MetaPreview, onBack: () -> Unit, vm: DetailViewModel = viewModel(key = "detail")) {
    LaunchedEffect(preview.id) { vm.load(preview) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var notice by remember { mutableStateOf<String?>(null) }
    val primary = remember { FocusRequester() }
    BackHandler(onBack = onBack)

    val meta = ui.meta
    val context = LocalContext.current
    Box(
        Modifier
            .fillMaxSize()
            .background(TvColors.Backdrop)
            .focusGroup()
            // Il fuoco non esce dalla scheda verso la Home che sta sotto.
            .focusProperties { onExit = { cancelFocusChange() } },
    ) {
        val art = meta?.background ?: preview.background ?: meta?.poster ?: preview.poster
        if (art != null) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(art).size(960, 540).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Oscura da sinistra e dal basso perché il testo resti leggibile sull'immagine.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF20F0F10), 0.55f to Color(0x990F0F10), 1f to Color(0x000F0F10))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color(0x000F0F10), 1f to Color(0xF20F0F10))))

        LazyColumn(contentPadding = PaddingValues(start = 64.dp, end = 64.dp, top = 72.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(meta?.name?.ifBlank { null } ?: preview.name, style = TvType.LargeTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val facts = listOfNotNull(
                        meta?.releaseInfo,
                        meta?.runtime,
                        meta?.genres?.take(3)?.joinToString(", ")?.ifBlank { null },
                        meta?.imdbRating?.let { "IMDb $it" },
                    )
                    if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), style = TvType.Caption)
                    meta?.description?.let {
                        Text(it, style = TvType.Body.copy(color = TvColors.TextSecondary), maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(8.dp))
                    val resume = preview.progress != null
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        DetailButton(
                            label = if (resume) "Riprendi" + (preview.subtitle?.let { " $it" } ?: "") else "Riproduci",
                            modifier = Modifier.focusRequester(primary),
                            onClick = { notice = "La riproduzione arriva con il blocco fonti e Play." },
                        )
                        if (resume) DetailButton("Dall'inizio", onClick = { notice = "La riproduzione arriva con il blocco fonti e Play." })
                    }
                    notice?.let { Text(it, style = TvType.Caption) }
                    if (ui.loading && meta == null) ActivityIndicator(24.dp)
                }
            }
            if (meta != null && meta.videos.isNotEmpty()) {
                item { Episodes(meta) }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { primary.requestFocus() } }
}

@Composable
private fun DetailButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusCard(modifier.height(52.dp).width(240.dp), corner = 26.dp, onClick = onClick) { focused ->
        Box(
            Modifier.fillMaxSize().background(if (focused) TvColors.Focus else Color.Transparent, RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Stagioni come schede testuali, episodi in riga con la miniatura. */
@Composable
private fun Episodes(meta: MetaDetail) {
    val seasons = meta.seasons
    var season by remember(meta.id) { mutableStateOf(seasons.firstOrNull { it > 0 } ?: seasons.firstOrNull() ?: 1) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(seasons) { s ->
                FocusCard(Modifier.height(40.dp), corner = 20.dp, onClick = { season = s }) { focused ->
                    Box(
                        Modifier
                            .background(
                                when {
                                    focused -> TvColors.Focus
                                    s == season -> TvColors.Separator
                                    else -> Color.Transparent
                                },
                                RoundedCornerShape(20.dp),
                            )
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                    ) {
                        Text(
                            if (s == 0) "Speciali" else "Stagione $s",
                            style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text),
                        )
                    }
                }
            }
        }
        val episodes = meta.videos.filter { it.season == season }.sortedBy { it.episode ?: 0 }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            items(episodes, key = { it.id.ifBlank { "${it.season}:${it.episode}" } }) { ep -> EpisodeCard(ep) }
        }
    }
}

@Composable
private fun EpisodeCard(ep: MetaVideo) {
    val context = LocalContext.current
    Column(Modifier.width(240.dp)) {
        FocusCard(Modifier.size(240.dp, 135.dp), corner = 12.dp, glassFill = ep.thumbnail.isNullOrBlank()) {
            if (!ep.thumbnail.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(ep.thumbnail).size(480, 270).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            "${ep.episode ?: ""}. ${ep.name ?: ep.title ?: "Episodio"}",
            style = TvType.Caption.copy(color = TvColors.Text),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        (ep.overview ?: ep.description)?.let {
            Text(it, style = TvType.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
