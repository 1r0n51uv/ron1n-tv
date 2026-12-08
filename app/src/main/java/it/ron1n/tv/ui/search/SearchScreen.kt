package it.ron1n.tv.ui.search

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import it.ron1n.tv.core.addons.CatalogRow
import it.ron1n.tv.core.addons.HomeCatalog
import it.ron1n.tv.core.addons.MetaPreview
import it.ron1n.tv.graph
import it.ron1n.tv.ui.home.ActivityIndicator
import it.ron1n.tv.ui.home.PosterRow
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.GlassPanel
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SearchUi(val query: String = "", val searching: Boolean = false, val rows: List<CatalogRow> = emptyList(), val searched: Boolean = false)

class SearchViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val _ui = MutableStateFlow(SearchUi())
    val ui = _ui.asStateFlow()
    private var catalogs: List<HomeCatalog>? = null
    private var job: Job? = null

    fun type(text: String) = setQuery(_ui.value.query + text)
    fun backspace() = setQuery(_ui.value.query.dropLast(1))
    fun clear() = setQuery("")

    private fun setQuery(q: String) {
        _ui.value = _ui.value.copy(query = q)
        job?.cancel()
        if (q.trim().length < 2) {
            _ui.value = _ui.value.copy(rows = emptyList(), searching = false, searched = false)
            return
        }
        // Si cerca quando smetti di scrivere per un attimo, non a ogni lettera.
        job = viewModelScope.launch {
            delay(450)
            _ui.value = _ui.value.copy(searching = true)
            val cats = catalogs ?: graph.homeCatalogs.searchCatalogs(graph.homeAddonUrls()).also { catalogs = it }
            val rows = graph.homeCatalogs.search(cats, q)
            _ui.value = _ui.value.copy(searching = false, rows = rows, searched = true)
        }
    }
}

private val keyRows = listOf("abcdefghijklm", "nopqrstuvwxyz", "1234567890")

/** Cerca: tastiera a schermo (stile tvOS, a righe) e risultati dagli addon, una riga per catalogo. */
@Composable
fun SearchScreen(entry: FocusRequester, onOpen: (MetaPreview, FocusRequester) -> Unit, vm: SearchViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 48.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                GlassPanel(Modifier.fillMaxWidth().height(56.dp), corner = 28.dp) {
                    Text(
                        ui.query.ifEmpty { "Film, serie…" },
                        style = TvType.Title.copy(color = if (ui.query.isEmpty()) TvColors.TextTertiary else TvColors.Text),
                        modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 24.dp),
                    )
                }
                keyRows.forEachIndexed { r, keys ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        keys.forEachIndexed { i, c ->
                            Key(c.toString(), Modifier.then(if (r == 0 && i == 0) Modifier.focusRequester(entry) else Modifier)) { vm.type(c.toString()) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Key("spazio", Modifier.width(220.dp)) { vm.type(" ") }
                    Key("⌫", Modifier.width(100.dp)) { vm.backspace() }
                    Key("cancella", Modifier.width(160.dp)) { vm.clear() }
                }
            }
        }
        when {
            ui.searching -> item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ActivityIndicator() } }
            ui.searched && ui.rows.isEmpty() -> item {
                Text("Nessun risultato per “${ui.query.trim()}”.", style = TvType.Body.copy(color = TvColors.TextSecondary), modifier = Modifier.padding(horizontal = 48.dp))
            }
            else -> items(ui.rows, key = { it.key }) { row -> PosterRow(row, null, onOpen) }
        }
    }
}

@Composable
private fun Key(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusCard(modifier.height(48.dp).then(if (label.length == 1) Modifier.width(48.dp) else Modifier), corner = 12.dp, onClick = onClick) { focused ->
        Box(Modifier.fillMaxSize().background(if (focused) TvColors.Focus else Color.Transparent, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Text(label, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text))
        }
    }
}
