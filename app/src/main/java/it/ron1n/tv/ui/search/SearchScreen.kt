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
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import it.ron1n.tv.ui.theme.glass
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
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

    fun setQuery(q: String) {
        if (q == _ui.value.query) return
        _ui.value = _ui.value.copy(query = q)
        job?.cancel()
        if (q.trim().length < 3) {
            _ui.value = _ui.value.copy(rows = emptyList(), searching = false, searched = false)
            return
        }
        // Parte da sola dopo 3 lettere, quando smetti di scrivere per un attimo; la ricerca superata si annulla.
        job = viewModelScope.launch {
            delay(300)
            _ui.value = _ui.value.copy(searching = true)
            val cats = catalogs ?: graph.homeCatalogs.searchCatalogs(graph.homeAddonUrls()).also { catalogs = it }
            val rows = graph.homeCatalogs.search(cats, q)
            _ui.value = _ui.value.copy(searching = false, rows = rows, searched = true)
        }
    }
}

/** Cerca: campo di testo con la tastiera di sistema di Fire OS; risultati dagli addon, una riga per catalogo. */
@Composable
fun SearchScreen(entry: FocusRequester, onOpen: (MetaPreview, FocusRequester) -> Unit, onExitUp: () -> Unit, vm: SearchViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item {
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            Box(Modifier.padding(horizontal = 48.dp)) {
                BasicTextField(
                    value = ui.query,
                    onValueChange = vm::setQuery,
                    singleLine = true,
                    interactionSource = interaction,
                    textStyle = TvType.Title,
                    cursorBrush = SolidColor(TvColors.Text),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(entry)
                        // Il campo di testo si tiene Su e Giù per il cursore: li giriamo alla navigazione,
                        // così Su torna alla barra in alto e Giù va ai risultati.
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionUp -> { keyboard?.hide(); onExitUp(); true }
                                Key.DirectionDown -> { keyboard?.hide(); focusManager.moveFocus(FocusDirection.Down) }
                                else -> false
                            }
                        },
                    decorationBox = { field ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(60.dp)
                                .glass(RoundedCornerShape(30.dp), focused)
                                .padding(horizontal = 26.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (ui.query.isEmpty()) {
                                Text(if (focused) "Premi OK per scrivere" else "Film, serie…", style = TvType.Title.copy(color = TvColors.TextTertiary))
                            }
                            field()
                        }
                    },
                )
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
