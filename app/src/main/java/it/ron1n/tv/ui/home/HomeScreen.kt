package it.ron1n.tv.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import it.ron1n.tv.graph
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType

private data class HomeRow(val title: String, val emptySignedIn: String)

// Solo righe, niente Top Shelf. I contenuti arrivano nei prossimi passi: per ora righe vuote, con calma.
private val rows = listOf(
    HomeRow("Continua a guardare", "Quello che inizi a guardare ricomparirà qui."),
    HomeRow("Nuovi episodi", "Gli episodi nuovi delle tue serie compariranno qui."),
    HomeRow("In arrivo questa settimana", "Le uscite della settimana compariranno qui."),
    HomeRow("Sport", "Le partite delle tue squadre compariranno qui."),
)

@Composable
fun HomeScreen(listState: LazyListState) {
    val account = LocalContext.current.graph.account
    val session by account.session.collectAsState()
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 28.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(rows, key = { it.title }) { row ->
            Column {
                Text(row.title, style = TvType.Headline, modifier = Modifier.padding(start = 48.dp, bottom = 12.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    item {
                        FocusCard(Modifier.size(width = 274.dp, height = 154.dp)) {
                            Text(
                                text = if (session == null) "Accedi a Nuvio da Impostazioni per vedere i tuoi titoli." else row.emptySignedIn,
                                style = TvType.Body.copy(color = TvColors.TextSecondary, textAlign = TextAlign.Center),
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CalmPlaceholder(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, style = TvType.Body.copy(color = TvColors.TextSecondary))
    }
}
