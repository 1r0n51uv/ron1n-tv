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
import kotlinx.coroutines.launch

data class HomeUi(
    val loading: Boolean = true,
    val signedIn: Boolean = false,
    val catalogRows: List<CatalogRow> = emptyList(),
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val _ui = MutableStateFlow(HomeUi())
    val ui: StateFlow<HomeUi> = _ui.asStateFlow()

    init {
        // Ricarica quando si entra o si esce dall'account: cambiano gli addon.
        viewModelScope.launch {
            graph.account.session.map { it?.userId to (it != null) }.distinctUntilChanged().collectLatest { (_, signedIn) ->
                _ui.value = _ui.value.copy(loading = true, signedIn = signedIn)
                val catalogs = graph.homeCatalogs.catalogs(graph.homeAddonUrls())
                val rows = graph.homeCatalogs.rows(catalogs)
                _ui.value = HomeUi(loading = false, signedIn = signedIn, catalogRows = rows)
            }
        }
    }
}
