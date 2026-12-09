package it.ron1n.tv.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import it.ron1n.tv.ui.TabBarSpace
import it.ron1n.tv.graph
import it.ron1n.tv.core.addons.MetaDetail
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import it.ron1n.tv.ui.theme.RetryImage
import coil3.request.ImageRequest
import it.ron1n.tv.core.addons.CatalogRow
import it.ron1n.tv.core.addons.MetaPreview
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType

private val PosterWidth = 132.dp
private val PosterHeight = 198.dp

/**
 * La Home con la disposizione di Nuvio: in alto l'anteprima del titolo a fuoco (logo, dati, trama,
 * immagine che sfuma a destra), sotto le righe. Continua a guardare a card orizzontali, i cataloghi a
 * locandine. Le righe vuote non si mostrano.
 */
@Composable
fun HomeScreen(
    listState: LazyListState,
    entry: FocusRequester,
    onOpen: (MetaPreview, FocusRequester) -> Unit,
    onMatch: (it.ron1n.tv.core.sport.Match) -> Unit = {},
    /** "movie" o "series": la scheda Film o Serie, con i soli cataloghi di quel tipo. */
    only: String? = null,
    vm: HomeViewModel = viewModel(),
) {
    val all by vm.ui.collectAsStateWithLifecycle()
    val ui = if (only == null) all else all.copy(
        catalogRows = all.catalogRows.drop(all.personalCount).filter { "|$only|" in it.key },
        personalCount = 0,
        matches = emptyList(),
    )

    if (ui.catalogRows.isEmpty()) {
        if (ui.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ActivityIndicator() }
        } else {
            CalmPlaceholder("Nessun catalogo raggiungibile ora. Riprovo alla prossima apertura.")
        }
        return
    }

    var focused by remember { mutableStateOf<MetaPreview?>(null) }
    var hero by remember { mutableStateOf(ui.catalogRows.first().items.first()) }
    // L'anteprima segue il fuoco con un attimo di ritardo: scorrendo veloce non carica ogni immagine.
    val graph = LocalContext.current.graph
    LaunchedEffect(focused) {
        val f = focused ?: return@LaunchedEffect
        delay(220)
        hero = f
    }
    // Trama e generi in italiano da TMDB, se c'è la chiave (gli addon li danno spesso in inglese),
    // anche per il primo titolo mostrato.
    LaunchedEffect(hero.id, hero.season) {
        val f = hero
        if (graph.tmdb.enabled && f.season == null) {
            val tr = graph.tmdb.italian(MetaDetail(f.id, if (f.type == "series") "series" else "movie", f.name, description = f.description, genres = f.genres))
            if (hero === f) hero = f.copy(name = tr.name, description = tr.description, genres = tr.genres)
        }
    }

    Box(Modifier.fillMaxSize()) {
        HeroBackdrop(hero)
        Column(Modifier.fillMaxSize()) {
            HeroText(hero, Modifier.padding(start = 56.dp, top = TabBarSpace, bottom = 14.dp).height(220.dp))
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 4.dp, bottom = 300.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // Righe personali, poi la fascia sport, poi i cataloghi.
                itemsIndexed(ui.catalogRows.take(ui.personalCount), key = { _, row -> row.key }) { index, row ->
                    PosterRow(row, if (index == 0) entry else null, onOpen, onFocus = { focused = it })
                }
                if (ui.matches.isNotEmpty()) {
                    item(key = "sport") { SportRow(ui.matches, if (ui.personalCount == 0) entry else null, onMatch) }
                }
                itemsIndexed(ui.catalogRows.drop(ui.personalCount), key = { _, row -> row.key }) { index, row ->
                    PosterRow(row, if (index == 0 && ui.personalCount == 0 && ui.matches.isEmpty()) entry else null, onOpen, onFocus = { focused = it })
                }
            }
        }
    }
}

/** L'immagine del titolo a fuoco, in alto a destra, che sfuma verso il testo e verso le righe. */
@Composable
private fun HeroBackdrop(meta: MetaPreview) {
    val context = LocalContext.current
    val art = meta.background ?: return
    // Come Nuvio: l'immagine del titolo sta dietro tutta la pagina e sfuma nel nero a sinistra e in basso.
    Box(Modifier.fillMaxSize()) {
        Crossfade(art, animationSpec = tween(350), label = "hero") { url ->
            RetryImage(
                model = ImageRequest.Builder(context).data(url).size(960, 540).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF2000000), 0.4f to Color(0xB3000000), 0.7f to Color(0x33000000), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 0.62f to Color(0xB3000000), 1f to Color(0xF2000000))))
    }
}

@Composable
internal fun HeroText(meta: MetaPreview, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier.width(620.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
        if (!meta.logo.isNullOrBlank()) {
            RetryImage(
                model = ImageRequest.Builder(context).data(meta.logo).size(640, 200).build(),
                contentDescription = meta.name,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                modifier = Modifier.height(76.dp).width(320.dp),
            )
        } else {
            Text(meta.name, style = TvType.LargeTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val episode = if (meta.season != null && meta.episode != null) "S${meta.season} E${meta.episode}" + (meta.episodeTitle?.let { " · $it" } ?: "") else null
        val line1 = listOfNotNull(
            episode ?: if (meta.type == "movie") "Film" else "Serie",
            meta.genres.take(2).joinToString(" • ").ifBlank { null },
            meta.runtime,
            meta.releaseInfo,
        )
        Text(line1.joinToString("  •  "), style = TvType.Body.copy(color = TvColors.TextSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            meta.remainingMs?.takeIf { it > 0 }?.let { Text(remaining(it).uppercase(), style = TvType.Tab) }
            meta.imdbRating?.takeIf { it.isNotBlank() }?.let { ImdbBadge(it) }
        }
        meta.description?.let {
            Text(it, style = TvType.Body, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun ImdbBadge(rating: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.background(Color(0xFFF5C518), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
            Text("IMDb", style = TvType.Caption.copy(color = Color.Black, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
        }
        Text(rating, style = TvType.Tab)
    }
}

internal fun remaining(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(1)
    return if (m >= 60) "${m / 60}h ${m % 60}m rimanenti" else "${m}m rimanenti"
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PosterRow(
    row: CatalogRow,
    entry: FocusRequester? = null,
    onOpen: (MetaPreview, FocusRequester) -> Unit,
    onFocus: (MetaPreview) -> Unit = {},
) {
    // Entrando in una riga il fuoco va sulla prima card (non su quella che sta sotto la scheda di
    // provenienza); tornandoci, sull'ultima che avevi lasciato.
    val own = remember { FocusRequester() }
    val first = entry ?: own
    Column {
        Text(row.title, style = TvType.Headline, modifier = Modifier.padding(start = 56.dp, bottom = 12.dp))
        LazyRow(
            modifier = Modifier.focusRestorer(first),
            contentPadding = PaddingValues(horizontal = 56.dp),
            horizontalArrangement = Arrangement.spacedBy(if (row.wide) 22.dp else 18.dp),
        ) {
            itemsIndexed(row.items, key = { _, it -> it.type + ":" + it.id + ":" + (it.season ?: "") + ":" + (it.episode ?: "") }) { index, meta ->
                val m = if (index == 0) Modifier.focusRequester(first) else Modifier
                if (row.wide) WideCard(meta, m, onOpen, onFocus) else PosterCard(meta, m, onOpen, onFocus)
            }
        }
    }
}

/** Continua a guardare come in Nuvio: immagine orizzontale, tempo rimanente, S/E, titolo, episodio, barretta. */
@Composable
private fun WideCard(meta: MetaPreview, modifier: Modifier, onOpen: (MetaPreview, FocusRequester) -> Unit, onFocus: (MetaPreview) -> Unit) {
    val context = LocalContext.current
    val self = remember { FocusRequester() }
    FocusCard(
        modifier.focusRequester(self).size(240.dp, 135.dp).onFocusChanged { if (it.isFocused) onFocus(meta) },
        corner = 14.dp,
        glassFill = meta.background.isNullOrBlank(),
        onClick = { onOpen(meta, self) },
    ) {
        (meta.background ?: meta.poster)?.let { art ->
            RetryImage(
                model = ImageRequest.Builder(context).data(art).size(480, 270).build(),
                contentDescription = meta.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xD9000000))))
        meta.remainingMs?.takeIf { it > 0 }?.let {
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0x99000000), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text(remaining(it), style = TvType.Caption.copy(color = TvColors.Text))
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            meta.subtitle?.let { Text(it, style = TvType.Caption.copy(color = TvColors.Text)) }
            Text(meta.name, style = TvType.Tab, maxLines = 1, overflow = TextOverflow.Ellipsis)
            meta.episodeTitle?.let { Text(it, style = TvType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        meta.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter)) }
    }
}

@Composable
private fun PosterCard(meta: MetaPreview, modifier: Modifier = Modifier, onOpen: (MetaPreview, FocusRequester) -> Unit, onFocus: (MetaPreview) -> Unit = {}) {
    val context = LocalContext.current
    val self = remember { FocusRequester() }
    Column(Modifier.width(PosterWidth)) {
        FocusCard(
            modifier.focusRequester(self).size(PosterWidth, PosterHeight).onFocusChanged { if (it.isFocused) onFocus(meta) },
            corner = 12.dp,
            glassFill = true,
            onClick = { onOpen(meta, self) },
        ) {
            // Il titolo sta sotto l'immagine: se la locandina non arriva, la card non resta vuota.
            Text(meta.name, style = TvType.Body.copy(textAlign = TextAlign.Center), modifier = Modifier.padding(12.dp))
            if (!meta.poster.isNullOrBlank()) {
                RetryImage(
                    model = ImageRequest.Builder(context).data(meta.poster).size(264, 396).build(),
                    contentDescription = meta.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                meta.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter)) }
            }
        }
        meta.subtitle?.let {
            Text(it, style = TvType.Caption.copy(color = TvColors.TextTertiary), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
fun CalmPlaceholder(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, style = TvType.Body.copy(color = TvColors.TextSecondary))
    }
}

/** L'indicatore di attività di tvOS: otto raggi che girano sfumando. */
@Composable
fun ActivityIndicator(size: androidx.compose.ui.unit.Dp = 36.dp) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val step by transition.animateFloat(
        initialValue = 0f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 800, easing = LinearEasing)),
        label = "step",
    )
    Canvas(Modifier.size(size)) {
        val lead = step.toInt()
        val c = center
        val outer = this.size.minDimension / 2
        val inner = outer * 0.45f
        val stroke = outer * 0.2f
        for (i in 0 until 8) {
            val angle = Math.toRadians(i * 45.0 - 90.0)
            val cos = kotlin.math.cos(angle).toFloat()
            val sin = kotlin.math.sin(angle).toFloat()
            val age = (lead - i + 8) % 8
            drawLine(
                color = TvColors.Text.copy(alpha = 1f - age * 0.11f),
                start = c + androidx.compose.ui.geometry.Offset(cos * inner, sin * inner),
                end = c + androidx.compose.ui.geometry.Offset(cos * outer, sin * outer),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** La barretta di avanzamento di tvOS in fondo alla copertina. */
@Composable
private fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(14.dp).padding(horizontal = 10.dp, vertical = 5.dp)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(androidx.compose.ui.graphics.Color(0x66000000), cornerRadius = r)
        drawRoundRect(TvColors.Text, size = size.copy(width = size.width * fraction.coerceIn(0.03f, 1f)), cornerRadius = r)
    }
}

private val matchDay = java.text.SimpleDateFormat("EEE d · HH:mm", java.util.Locale.ITALIAN)

/** La fascia sport: le partite delle squadre seguite e dove vederle. OK apre il canale, se c'è. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SportRow(matches: List<it.ron1n.tv.core.sport.Match>, entry: FocusRequester?, onMatch: (it.ron1n.tv.core.sport.Match) -> Unit) {
    val own = remember { FocusRequester() }
    val first = entry ?: own
    Column {
        Text("Sport", style = TvType.Headline, modifier = Modifier.padding(start = 56.dp, bottom = 12.dp))
        LazyRow(modifier = Modifier.focusRestorer(first), contentPadding = PaddingValues(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            itemsIndexed(matches, key = { _, m -> m.id }) { i, m ->
                FocusCard(Modifier.then(if (i == 0) Modifier.focusRequester(first) else Modifier).size(260.dp, 120.dp), corner = 16.dp, onClick = { onMatch(m) }) {
                    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(m.league.name.uppercase(), style = TvType.Caption)
                        Text(m.title, style = TvType.Tab, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when (m.state) {
                                "in" -> "In corso  " + (m.score ?: "")
                                else -> matchDay.format(java.util.Date(m.startMs))
                            },
                            style = TvType.Caption.copy(color = TvColors.Text),
                        )
                        Text(m.league.italianChannels.take(2).joinToString(" · "), style = TvType.Caption, maxLines = 1)
                    }
                }
            }
        }
    }
}
