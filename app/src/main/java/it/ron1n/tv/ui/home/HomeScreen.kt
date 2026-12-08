package it.ron1n.tv.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
fun HomeScreen(listState: LazyListState, vm: HomeViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()

    if (ui.catalogRows.isEmpty()) {
        CalmPlaceholder(if (ui.loading) "Carico i cataloghi…" else "Nessun catalogo raggiungibile ora. Riprovo alla prossima apertura.")
        return
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 28.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Le righe personali arrivano con la sincronizzazione dell'account: finché sono vuote non compaiono.
        items(ui.catalogRows, key = { it.key }) { row -> PosterRow(row) }
    }
}

@Composable
private fun PosterRow(row: CatalogRow) {
    Column {
        Text(row.title, style = TvType.Headline, modifier = Modifier.padding(start = 48.dp, bottom = 12.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            items(row.items, key = { it.type + ":" + it.id }) { meta -> PosterCard(meta) }
        }
    }
}

@Composable
private fun PosterCard(meta: MetaPreview) {
    val context = LocalContext.current
    Column(Modifier.width(PosterWidth)) {
        FocusCard(Modifier.size(PosterWidth, PosterHeight), corner = 12.dp, glassFill = meta.poster.isNullOrBlank()) {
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
            }
        }
        Text(
            meta.name,
            style = TvType.Caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
fun CalmPlaceholder(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, style = TvType.Body.copy(color = TvColors.TextSecondary))
    }
}
