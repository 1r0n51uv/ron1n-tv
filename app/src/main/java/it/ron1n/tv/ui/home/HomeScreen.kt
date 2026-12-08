package it.ron1n.tv.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import it.ron1n.tv.core.addons.CatalogRow
import it.ron1n.tv.core.addons.MetaPreview
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType

private val PosterWidth = 132.dp
private val PosterHeight = 198.dp

/**
 * La Home: solo righe, niente Top Shelf. In alto le righe personali (Continua a guardare, Nuovi episodi,
 * In arrivo, Sport) quando hanno qualcosa; sotto i cataloghi degli addon come in Nuvio. Le righe vuote
 * non si mostrano.
 */
@Composable
fun HomeScreen(listState: LazyListState, entry: FocusRequester, onOpen: (MetaPreview, FocusRequester) -> Unit, vm: HomeViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()

    if (ui.catalogRows.isEmpty()) {
        if (ui.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ActivityIndicator() }
        } else {
            CalmPlaceholder("Nessun catalogo raggiungibile ora. Riprovo alla prossima apertura.")
        }
        return
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = it.ron1n.tv.ui.TabBarSpace + 20.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Le righe personali arrivano con la sincronizzazione dell'account: finché sono vuote non compaiono.
        itemsIndexed(ui.catalogRows, key = { _, row -> row.key }) { index, row ->
            PosterRow(row, if (index == 0) entry else null, onOpen)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PosterRow(row: CatalogRow, entry: FocusRequester? = null, onOpen: (MetaPreview, FocusRequester) -> Unit) {
    // Entrando in una riga il fuoco va sulla prima copertina (non su quella che sta sotto la scheda di
    // provenienza); tornandoci, sull'ultima che avevi lasciato.
    val own = remember { FocusRequester() }
    val first = entry ?: own
    Column {
        Text(row.title, style = TvType.Headline, modifier = Modifier.padding(start = 48.dp, bottom = 12.dp))
        LazyRow(
            modifier = Modifier.focusRestorer(first),
            contentPadding = PaddingValues(horizontal = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            itemsIndexed(row.items, key = { _, it -> it.type + ":" + it.id }) { index, meta ->
                PosterCard(meta, if (index == 0) Modifier.focusRequester(first) else Modifier, onOpen)
            }
        }
    }
}

@Composable
private fun PosterCard(meta: MetaPreview, modifier: Modifier = Modifier, onOpen: (MetaPreview, FocusRequester) -> Unit) {
    val context = LocalContext.current
    val self = remember { FocusRequester() }
    Column(Modifier.width(PosterWidth)) {
        FocusCard(
            modifier.focusRequester(self).size(PosterWidth, PosterHeight),
            corner = 12.dp,
            glassFill = meta.poster.isNullOrBlank(),
            onClick = { onOpen(meta, self) },
        ) {
            if (meta.poster.isNullOrBlank()) {
                Text(
                    meta.name,
                    style = TvType.Body.copy(textAlign = TextAlign.Center),
                    modifier = Modifier.padding(12.dp),
                )
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(meta.poster).size(264, 396).build(),
                    contentDescription = meta.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                meta.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter)) }
            }
        }
        Text(
            meta.name,
            style = TvType.Caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        meta.subtitle?.let {
            Text(it, style = TvType.Caption.copy(color = TvColors.TextTertiary), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
