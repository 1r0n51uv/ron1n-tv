package it.ron1n.tv.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.ron1n.tv.core.addons.CatalogRow
import it.ron1n.tv.graph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

data class HomeUi(
    val loading: Boolean = true,
    val signedIn: Boolean = false,
    val catalogRows: List<CatalogRow> = emptyList(),
    val personalCount: Int = 0,
    val matches: List<it.ron1n.tv.core.sport.Match> = emptyList(),
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val _ui = MutableStateFlow(HomeUi())
    val ui: StateFlow<HomeUi> = _ui.asStateFlow()

    init {
        // Ricarica quando si entra o si esce dall'account: cambiano gli addon.
        viewModelScope.launch {
            graph.account.session.map { it?.userId to (it != null) }.distinctUntilChanged().collectLatest { (_, signedIn) -> coroutineScope {
                _ui.value = _ui.value.copy(loading = true, signedIn = signedIn)
                // Prima le righe personali (se c'è l'account), poi i cataloghi degli addon.
                val personal = async { if (signedIn) graph.personalRows.load() else emptyList() }
                val sport = async { runCatching { graph.sports.upcoming(graph.teams.value.split(",")) }.getOrDefault(emptyList()).take(12) }
                // All'accensione la rete può non essere ancora pronta: si riprova da soli (fino a ~1 minuto)
                // tenendo l'indicatore di caricamento, senza mostrare "non raggiungibile" se poi arriva.
                var rows = emptyList<it.ron1n.tv.core.addons.CatalogRow>()
                for (attempt in 0 until 6) {
                    rows = runCatching { graph.homeCatalogs.rows(graph.homeCatalogs.catalogs(graph.homeAddonUrls())) }.getOrDefault(emptyList())
                    if (rows.isNotEmpty()) break
                    kotlinx.coroutines.delay(2_000L shl attempt.coerceAtMost(4))
                }
                var mine = personal.await()
                if (signedIn && mine.isEmpty()) mine = runCatching { graph.personalRows.load() }.getOrDefault(emptyList())
                _ui.value = HomeUi(loading = false, signedIn = signedIn, catalogRows = mine + rows, personalCount = mine.size, matches = sport.await())
            } }
        }
    }
}
