package it.ron1n.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.focus.focusProperties
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import it.ron1n.tv.ui.detail.DetailScreen
import it.ron1n.tv.graph
import it.ron1n.tv.ui.live.LiveLookup
import kotlinx.coroutines.launch
import it.ron1n.tv.ui.player.PlayTarget
import it.ron1n.tv.ui.player.PlayerScreen
import it.ron1n.tv.ui.search.SearchScreen
import it.ron1n.tv.ui.live.LivePlayer
import it.ron1n.tv.ui.live.LiveScreen
import it.ron1n.tv.core.iptv.LiveChannel
import it.ron1n.tv.core.addons.MetaPreview
import androidx.compose.runtime.LaunchedEffect
import it.ron1n.tv.ui.theme.DpadSignal
import it.ron1n.tv.ui.account.AccountScreen
import it.ron1n.tv.ui.home.CalmPlaceholder
import it.ron1n.tv.ui.home.HomeScreen
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType
import it.ron1n.tv.ui.theme.tvBackdrop
import it.ron1n.tv.ui.theme.glass

/** Le schede: icona lineare accanto al nome; Cerca e Impostazioni solo icona, come su tvOS. */
enum class TopTab(val label: String, val icon: ImageVector, val iconOnly: Boolean = false) {
    Home("Home", TabIcons.Home),
    Movies("Film", TabIcons.Film),
    Series("Serie", TabIcons.Series),
    Live("TV", TabIcons.Live),
    Search("Cerca", TabIcons.Search, iconOnly = true),
    Settings("Impostazioni", TabIcons.Settings, iconOnly = true),
}

/** Schede in alto (niente barra laterale), che spariscono scorrendo la Home. */
@Composable
fun RonTvRoot() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var tab by rememberSaveable { mutableStateOf(LastPlace.read(context)?.tab ?: TopTab.Home) }
    val homeList = rememberLazyListState()
    val moviesList = rememberLazyListState()
    val seriesList = rememberLazyListState()
    val moviesEntry = remember { FocusRequester() }
    val seriesEntry = remember { FocusRequester() }
    val scrolled by remember { derivedStateOf { homeList.firstVisibleItemIndex > 0 || moviesList.firstVisibleItemIndex > 0 || seriesList.firstVisibleItemIndex > 0 } }
    // All'avvio si riapre dove l'avevi lasciata; se eri nel player, sulla scheda del titolo con Riprendi
    // a fuoco (senza ripartire da sola); se eri su un canale, nella TV.
    val restored = remember { LastPlace.read(context) }
    var detail by remember { mutableStateOf(restored?.detail) }
    var returnFocus by remember { mutableStateOf<FocusRequester?>(null) }
    var live by remember { mutableStateOf<Pair<List<LiveChannel>, Int>?>(null) }
    var catchup by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<PlayTarget?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(tab, detail, playing, live) {
        LastPlace.write(context, if (live != null) TopTab.Live else tab, playing?.let { p -> detail?.copy(resumeMs = p.resumeMs, season = p.request.season, episode = p.request.episode) } ?: detail)
    }
    val tabsVisible = !(tab in setOf(TopTab.Home, TopTab.Movies, TopTab.Series) && scrolled) && detail == null && live == null && playing == null
    val homeTabFocus = remember { FocusRequester() }
    // Una richiesta di fuoco per scheda: se il fuoco rientra nella barra (anche perché è sparito il
    // controllo che lo aveva), va sulla scheda aperta, non su Home, così la pagina non cambia da sola.
    val tabRequesters = remember { TopTab.entries.associateWith { if (it == TopTab.Home) homeTabFocus else FocusRequester() } }
    // Dove va il fuoco premendo Giù dalla barra: la barra galleggia sopra il contenuto, quindi la ricerca
    // geometrica non basta e lo diciamo noi.
    val homeEntry = remember { FocusRequester() }
    val settingsEntry = remember { FocusRequester() }
    val liveEntry = remember { FocusRequester() }
    val searchEntry = remember { FocusRequester() }

    BackHandler(enabled = tab != TopTab.Home && detail == null && live == null && playing == null) {
        tab = TopTab.Home
    }
    // All'avvio e quando la scheda cambia senza frecce (Indietro, riapertura), il fuoco va sulla scheda aperta:
    // così non resta "da nessuna parte" e la prima freccia non apre la pagina sbagliata.
    LaunchedEffect(tab) {
        if (detail == null && playing == null && live == null && !DpadSignal.pressedRecently()) {
            kotlinx.coroutines.delay(50)
            runCatching { tabRequesters.getValue(tab).requestFocus() }
        }
    }

    // La barra galleggia sopra il contenuto: nessuna fascia dietro, solo la capsula di vetro.
    Box(Modifier.fillMaxSize().tvBackdrop()) {
        AnimatedContent(
            targetState = tab,
            transitionSpec = { fadeIn(tween(240, delayMillis = 60)) togetherWith fadeOut(tween(160)) },
            modifier = Modifier.fillMaxSize(),
            label = "tab",
        ) { current ->
            Box(Modifier.fillMaxSize()) {
                when (current) {
                    TopTab.Home -> HomeScreen(
                        listState = homeList,
                        entry = homeEntry,
                        onOpen = { meta, from -> returnFocus = from; detail = meta },
                        onMatch = { m -> scope.launch { catchup = null; live = LiveLookup.forMatch(context, m) ?: run { tab = TopTab.Live; null } } },
                    )
                    TopTab.Movies, TopTab.Series -> HomeScreen(
                        listState = if (current == TopTab.Movies) moviesList else seriesList,
                        entry = if (current == TopTab.Movies) moviesEntry else seriesEntry,
                        onOpen = { meta, from -> returnFocus = from; detail = meta },
                        only = if (current == TopTab.Movies) "movie" else "series",
                    )
                    else -> Box(Modifier.fillMaxSize().padding(top = TabBarSpace)) {
                        when (current) {
                            TopTab.Settings -> AccountScreen(entry = settingsEntry)
                            TopTab.Movies, TopTab.Series -> Unit
                            TopTab.Live -> LiveScreen(
                                entry = liveEntry,
                                onPlay = { list, i -> catchup = null; live = list to i },
                                onCatchup = { list, i, url -> catchup = url; live = list to i },
                            )
                            else -> SearchScreen(
                                entry = searchEntry,
                                onOpen = { meta, from -> returnFocus = from; detail = meta },
                                onExitUp = { runCatching { tabRequesters.getValue(TopTab.Search).requestFocus() } },
                            )
                        }
                    }
                }
            }
        }
        live?.let { (list, i) -> LivePlayer(channels = list, startIndex = i, catchupUrl = catchup, onClose = { live = null; catchup = null }) }
        detail?.let { meta ->
            // Col player aperto la scheda non c'è: il fuoco resta tutto al player.
            if (playing == null) DetailScreen(preview = meta, onBack = { detail = null }, onPlay = { playing = it })
        }
        playing?.let { t ->
            // key: ogni episodio è un player nuovo (il prossimo episodio sostituisce il precedente).
            androidx.compose.runtime.key(t.request) {
                PlayerScreen(
                    target = t,
                    onClose = { pos -> playing = null; detail = detail?.copy(resumeMs = pos, season = t.request.season, episode = t.request.episode) },
                    onNext = { playing = it },
                    onPosition = { pos -> LastPlace.write(context, tab, detail?.copy(resumeMs = pos, season = t.request.season, episode = t.request.episode)) },
                )
            }
        }
        // Chiusa la scheda, il fuoco torna sulla copertina da cui l'avevi aperta.
        LaunchedEffect(detail) {
            if (detail == null) returnFocus?.let { runCatching { it.requestFocus() } }
        }
        // Sparisce e ricompare solo la capsula: dissolvenza, scorrimento in alto e leggera riduzione, in un
        // graphicsLayer (niente contenitore che si ridimensiona o ritaglia, quindi nessun riquadro intorno).
        val shown by animateFloatAsState(
            targetValue = if (tabsVisible) 1f else 0f,
            animationSpec = tween(280, easing = FastOutSlowInEasing),
            label = "tabs",
        )
        Box(
            Modifier
                .graphicsLayer {
                    alpha = shown
                    translationY = -(1f - shown) * 40.dp.toPx()
                    val s = 0.94f + 0.06f * shown
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
                .focusProperties { canFocus = tabsVisible },
        ) {
            TabBar(
                selected = tab,
                onSelect = { tab = it },
                homeFocus = homeTabFocus,
                requesters = tabRequesters,
                down = when (tab) {
                    TopTab.Home -> homeEntry
                    TopTab.Settings -> settingsEntry
                    TopTab.Live -> liveEntry
                    TopTab.Movies -> moviesEntry
                    TopTab.Series -> seriesEntry
                    TopTab.Search -> searchEntry
                    else -> FocusRequester.Cancel
                },
            )
        }
    }
}

/** Lo spazio in alto occupato dalla barra delle schede. */
val TabBarSpace = 84.dp

/**
 * La barra delle schede: una capsula di vetro che galleggia sul contenuto. Una sola piastra scivola sotto la scheda a
 * fuoco (bianca) o, quando il fuoco è sotto, resta discreta sulla scheda aperta.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TabBar(selected: TopTab, onSelect: (TopTab) -> Unit, homeFocus: FocusRequester, down: FocusRequester, requesters: Map<TopTab, FocusRequester>) {
    var barFocused by remember { mutableStateOf(false) }
    var focusedTab by remember { mutableStateOf<TopTab?>(null) }
    var movingTo by remember { mutableStateOf<TopTab?>(null) }
    // La scheda aperta letta al momento dell'evento, non quella della composizione precedente.
    val currentSelected = androidx.compose.runtime.rememberUpdatedState(selected)

    val bounds = remember { mutableStateMapOf<TopTab, Pair<Float, Float>>() }
    val target = if (barFocused) focusedTab ?: selected else selected
    val spec = spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
    val left by animateFloatAsState(bounds[target]?.first ?: 0f, spec, label = "left")
    val width by animateFloatAsState(bounds[target]?.second ?: 0f, spec, label = "width")
    val platter by animateColorAsState(if (barFocused) TvColors.Focus else TvColors.Separator, tween(200), label = "platter")

    Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .glass(RoundedCornerShape(50))
                .padding(6.dp)
                .onFocusChanged { barFocused = it.hasFocus }
                .focusProperties { this.down = down }
                .focusRestorer(requesters.getValue(selected)),
        ) {
            if (width > 0f) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { translationX = left }
                        .drawBehind {
                            val r = size.height / 2
                            drawRoundRect(platter, size = Size(width, size.height), cornerRadius = CornerRadius(r, r))
                        },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TopTab.entries.forEach { item ->
                    TabItem(
                        tab = item,
                        onPlatter = item == target,
                        dark = barFocused && item == target,
                        // Il fuoco che arriva nella barra da solo o salendo dal contenuto va sulla scheda aperta:
                        // le schede si cambiano solo con Sinistra/Destra dentro la barra (sotto).
                        onFocused = {
                            focusedTab = item
                            // Lo spostamento l'abbiamo fatto noi (Sinistra/Destra): va bene così.
                            if (item == movingTo) {
                                movingTo = null
                            } else if (item != currentSelected.value) {
                                runCatching { requesters.getValue(currentSelected.value).requestFocus() }
                            }
                        },
                        modifier = Modifier
                            .onPlaced { bounds[item] = it.positionInParent().x to it.size.width.toFloat() }
                            .focusRequester(requesters.getValue(item))
                            // Sinistra/Destra sulle schede: apre la scheda accanto, circolare (Destra su Impostazioni
                            // torna a Home, Sinistra su Home va a Impostazioni). Gestito qui, non dalla ricerca del fuoco.
                            .onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                val step = when (e.key) {
                                    Key.DirectionRight -> 1
                                    Key.DirectionLeft -> -1
                                    else -> return@onPreviewKeyEvent false
                                }
                                val all = TopTab.entries
                                val next = all[(all.indexOf(item) + step + all.size) % all.size]
                                movingTo = next
                                onSelect(next)
                                focusedTab = next
                                runCatching { requesters.getValue(next).requestFocus() }
                                true
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun TabItem(tab: TopTab, onPlatter: Boolean, dark: Boolean, onFocused: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow), label = "scale")
    val color by animateColorAsState(
        when {
            dark -> TvColors.FocusText
            onPlatter -> TvColors.Text
            else -> TvColors.TextSecondary
        },
        tween(180),
        label = "ink",
    )
    Box(
        modifier
            .onFocusChanged { if (it.isFocused) onFocused() }
            .focusable(interactionSource = interaction)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .padding(horizontal = if (tab.iconOnly) 12.dp else 18.dp, vertical = 8.dp),
    ) {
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

/** Il posto da riaprire, salvato nelle preferenze. */
data class Place(val tab: TopTab, val detail: MetaPreview?)

object LastPlace {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    fun read(context: android.content.Context): Place? = runCatching {
        val raw = context.graph.lastPlace ?: return null
        val tab = TopTab.valueOf(raw.substringBefore('|'))
        val d = raw.substringAfter('|', "").ifBlank { null }?.let { json.decodeFromString(MetaPreview.serializer(), it) }
        Place(tab, d)
    }.getOrNull()

    fun write(context: android.content.Context, tab: TopTab, detail: MetaPreview?) {
        context.graph.lastPlace = tab.name + "|" + (detail?.let { json.encodeToString(MetaPreview.serializer(), it) } ?: "")
    }
}
