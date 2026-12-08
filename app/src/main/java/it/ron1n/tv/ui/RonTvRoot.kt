package it.ron1n.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.vector.ImageVector
import it.ron1n.tv.ui.theme.TabIcons
import it.ron1n.tv.ui.account.AccountScreen
import it.ron1n.tv.ui.home.CalmPlaceholder
import it.ron1n.tv.ui.home.HomeScreen
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType
import it.ron1n.tv.ui.theme.glass
import it.ron1n.tv.ui.theme.tvBackdrop

/** Le schede: icona lineare accanto al nome; Cerca e Impostazioni solo icona, come su tvOS. */
enum class TopTab(val label: String, val icon: ImageVector, val iconOnly: Boolean = false) {
    Home("Home", TabIcons.Home),
    Movies("Film", TabIcons.Film),
    Series("Serie", TabIcons.Series),
    Live("TV", TabIcons.Live),
    Search("Cerca", TabIcons.Search, iconOnly = true),
    Settings("Impostazioni", TabIcons.Settings, iconOnly = true),
}

/** Schede testuali in alto (niente barra laterale), che spariscono scorrendo la Home. */
@Composable
fun RonTvRoot() {
    var tab by rememberSaveable { mutableStateOf(TopTab.Home) }
    val homeList = rememberLazyListState()
    val scrolled by remember { derivedStateOf { homeList.firstVisibleItemIndex > 0 } }
    val tabsVisible = !(tab == TopTab.Home && scrolled)
    val homeTabFocus = remember { FocusRequester() }

    BackHandler(enabled = tab != TopTab.Home) {
        tab = TopTab.Home
        runCatching { homeTabFocus.requestFocus() }
    }

    Box(Modifier.fillMaxSize().tvBackdrop()) {
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = tabsVisible,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
            ) {
                TabBar(selected = tab, onSelect = { tab = it }, homeFocus = homeTabFocus)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    TopTab.Home -> HomeScreen(listState = homeList)
                    TopTab.Settings -> AccountScreen()
                    TopTab.Movies -> CalmPlaceholder("I film arrivano nei prossimi passi.")
                    TopTab.Series -> CalmPlaceholder("Le serie arrivano nei prossimi passi.")
                    TopTab.Live -> CalmPlaceholder("La TV in diretta arriva nei prossimi passi.")
                    TopTab.Search -> CalmPlaceholder("La ricerca arriva nei prossimi passi.")
                }
            }
        }
    }
}

/** La barra delle schede tvOS: una capsula di vetro; la scheda a fuoco diventa la piastra bianca. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TabBar(selected: TopTab, onSelect: (TopTab) -> Unit, homeFocus: FocusRequester) {
    Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .glass(RoundedCornerShape(50))
                .padding(6.dp)
                .focusRestorer(homeFocus),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TopTab.entries.forEach { item ->
                TabItem(
                    tab = item,
                    selected = item == selected,
                    // Come su tvOS, la scheda si apre appena riceve il fuoco.
                    onFocused = { onSelect(item) },
                    modifier = if (item == TopTab.Home) Modifier.focusRequester(homeFocus) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun TabItem(tab: TopTab, selected: Boolean, onFocused: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .onFocusChanged { if (it.isFocused) onFocused() }
            .focusable(interactionSource = interaction)
            .graphicsLayer {
                val s = if (focused) 1.06f else 1f
                scaleX = s
                scaleY = s
            }
            .background(
                when {
                    focused -> TvColors.Focus
                    selected -> TvColors.Separator
                    else -> androidx.compose.ui.graphics.Color.Transparent
                },
                shape,
            )
            .padding(horizontal = if (tab.iconOnly) 12.dp else 18.dp, vertical = 8.dp),
    ) {
        val color = when {
            focused -> TvColors.FocusText
            selected -> TvColors.Text
            else -> TvColors.TextSecondary
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                imageVector = tab.icon,
                contentDescription = if (tab.iconOnly) tab.label else null,
                tint = color,
                modifier = Modifier.size(20.dp),
            )
            if (!tab.iconOnly) Text(text = tab.label, style = TvType.Tab.copy(color = color))
        }
    }
}
