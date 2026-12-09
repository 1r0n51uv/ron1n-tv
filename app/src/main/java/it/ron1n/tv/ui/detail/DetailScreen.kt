package it.ron1n.tv.ui.detail

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import it.ron1n.tv.ui.theme.RetryImage
import coil3.request.ImageRequest
import it.ron1n.tv.core.addons.CINEMETA_URL
import it.ron1n.tv.core.addons.MetaDetail
import it.ron1n.tv.core.addons.MetaPreview
import it.ron1n.tv.core.addons.MetaVideo
import it.ron1n.tv.core.addons.CastMember
import it.ron1n.tv.core.nuvio.parseTimestampMs
import it.ron1n.tv.core.streams.PlayRequest
import it.ron1n.tv.ui.home.ImdbBadge
import it.ron1n.tv.ui.player.PlayTarget
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import it.ron1n.tv.graph
import it.ron1n.tv.ui.home.ActivityIndicator
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DetailUi(
    val loading: Boolean = true,
    val meta: MetaDetail? = null,
    val tmdbId: String? = null,
    /** Per ogni richiesta: null = sto cercando, altrimenti quante fonti ci sono. */
    val sources: Map<PlayRequest, Int?> = emptyMap(),
)

class DetailViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val _ui = MutableStateFlow(DetailUi())
    val ui = _ui.asStateFlow()
    private var loadedFor: String? = null

    private val searching = mutableSetOf<PlayRequest>()

    /** Cerca le fonti in sottofondo (una volta per richiesta, poi dalla cache): Riproduci compare solo se ce ne sono. */
    fun prefetch(req: PlayRequest) {
        if (_ui.value.sources.containsKey(req) || !searching.add(req)) return
        _ui.value = _ui.value.copy(sources = _ui.value.sources + (req to null))
        viewModelScope.launch {
            val n = runCatching { graph.sourcesFor(req).size }.getOrDefault(0)
            _ui.value = _ui.value.copy(sources = _ui.value.sources + (req to n))
            searching.remove(req)
        }
    }

    fun load(preview: MetaPreview) {
        val key = preview.type + ":" + preview.id
        if (loadedFor == key) return
        loadedFor = key
        _ui.value = DetailUi()
        viewModelScope.launch {
            val type = if (preview.type.lowercase() in setOf("series", "tv", "show")) "series" else "movie"
            val meta = runCatching { graph.addonClient.meta(CINEMETA_URL, type, preview.id) }.getOrNull()
                ?.let { runCatching { graph.tmdb.italian(it) }.getOrDefault(it) }
            // L'id TMDB serve ai plugin: da Cinemeta, o da TMDB se Cinemeta non ce l'ha.
            val tmdbId = meta?.tmdbId?.toString() ?: graph.tmdb.findId(preview.id, type == "series")?.toString()
            _ui.value = DetailUi(loading = false, meta = meta, tmdbId = tmdbId)
        }
    }
}

/**
 * La scheda del titolo, con la disposizione di Nuvio: immagine a tutto schermo, logo, Riproduci o
 * Riprendi con i pulsanti tondi, il prossimo episodio, regista o sceneggiatori, trama, generi, anno,
 * IMDb, durata, paese, lingua; poi stagioni ed episodi e il cast.
 */
@Composable
fun DetailScreen(preview: MetaPreview, onBack: () -> Unit, onPlay: (PlayTarget) -> Unit, vm: DetailViewModel = viewModel(key = "detail")) {
    LaunchedEffect(preview.id) { vm.load(preview) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val primary = remember { FocusRequester() }
    BackHandler(onBack = onBack)

    val meta = ui.meta
    val context = LocalContext.current
    val isSeries = preview.type.lowercase() in setOf("series", "tv", "show")
    val year = (meta?.releaseInfo ?: preview.releaseInfo)?.take(4)?.toIntOrNull()
    val title = meta?.name?.ifBlank { null } ?: preview.name
    val episodes = meta?.videos.orEmpty().filter { (it.season ?: 0) > 0 }.sortedWith(compareBy({ it.season }, { it.episode }))
    val resumeEp = episodes.firstOrNull { it.season == preview.season && it.episode == preview.episode }

    fun target(ep: MetaVideo?, resume: Long, choose: Boolean = false): PlayTarget {
        // Per numero di stagione ed episodio, non per oggetto: con "Riprendi" l'episodio può venire dal salvataggio.
        val next = if (ep == null) emptyList()
            else episodes.filter { (it.season ?: 0) > (ep.season ?: 0) || (it.season == ep.season && (it.episode ?: 0) > (ep.episode ?: 0)) }.take(20)
        return PlayTarget(
            request = PlayRequest(type = if (isSeries) "series" else "movie", id = preview.id, name = title, year = year, season = ep?.season, episode = ep?.episode, tmdbId = ui.tmdbId),
            title = title,
            subtitle = ep?.let { "S${it.season} E${it.episode}" + (it.name ?: it.title)?.let { n -> " · $n" }.orEmpty() },
            resumeMs = resume,
            nextEpisodes = next,
            chooseSource = choose,
            backdrop = meta?.background ?: preview.background,
            logo = meta?.logo ?: preview.logo,
            description = ep?.overview?.ifBlank { null } ?: meta?.description,
            episodeTitle = ep?.let { it.name ?: it.title },
        )
    }
    // Riproduci: film, o il primo episodio; Riprendi: dove eri rimasto.
    // Se l'episodio da riprendere non è nell'elenco dell'addon (numerazioni diverse), si usa quello salvato.
    val savedEp = if (isSeries && resumeEp == null && preview.season != null && preview.episode != null)
        MetaVideo(season = preview.season, episode = preview.episode, name = preview.episodeTitle) else null
    val playTarget = when {
        preview.resumeMs != null && (!isSeries || resumeEp != null) -> target(resumeEp, preview.resumeMs ?: 0)
        preview.resumeMs != null && savedEp != null -> target(savedEp, preview.resumeMs ?: 0)
        isSeries -> target(episodes.firstOrNull(), 0)
        else -> target(null, 0)
    }
    val resumeLabel = if (preview.resumeMs != null) {
        "Riprendi" + if (preview.season != null) " ${preview.season}×${preview.episode}" else ""
    } else "Riproduci"

    Box(
        Modifier
            .fillMaxSize()
            .background(TvColors.Backdrop)
            .focusGroup()
            // Il fuoco non esce dalla scheda verso la Home che sta sotto.
            .focusProperties { onExit = { cancelFocusChange() } },
    ) {
        val art = meta?.background ?: preview.background ?: meta?.poster ?: preview.poster
        if (art != null) {
            RetryImage(
                model = ImageRequest.Builder(context).data(art).size(960, 540).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF20F0F10), 0.5f to Color(0xB30F0F10), 1f to Color(0x330F0F10))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color(0x000F0F10), 1f to Color(0xE60F0F10))))

        LazyColumn(contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 150.dp, bottom = 64.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            item {
                Column(Modifier.width(600.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val logo = meta?.logo ?: preview.logo
                    if (!logo.isNullOrBlank()) {
                        RetryImage(
                            model = ImageRequest.Builder(context).data(logo).size(800, 260).build(),
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart,
                            modifier = Modifier.height(110.dp).width(420.dp),
                        )
                    } else {
                        Text(title, style = TvType.LargeTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    // Riproduci c'è solo se c'è almeno una fonte: si cercano all'apertura della scheda.
                    val found = if (ui.loading) null else ui.sources[playTarget.request]
                    when {
                        found == null -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ActivityIndicator(22.dp)
                            Text("Cerco le fonti…", style = TvType.Body.copy(color = TvColors.TextSecondary))
                        }
                        found == 0 -> Text("Nessuna fonte disponibile", style = TvType.Body.copy(color = TvColors.TextSecondary))
                        else -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            PillButton(resumeLabel, Modifier.focusRequester(primary)) { onPlay(playTarget) }
                            RoundButton("☰", "Fonti") { onPlay(playTarget.copy(chooseSource = true)) }
                            if (preview.resumeMs != null) RoundButton("↺", "Dall'inizio") { onPlay(playTarget.copy(resumeMs = 0)) }
                        }
                    }
                    nextAiring(meta)?.let { InfoChip(it) }
                    val people = when {
                        !meta?.director.isNullOrEmpty() -> "Regista: " + meta!!.director.take(3).joinToString(", ")
                        !meta?.writer.isNullOrEmpty() -> "Sceneggiatore: " + meta!!.writer.take(4).joinToString(", ")
                        else -> null
                    }
                    people?.let { Text(it, style = TvType.Body.copy(color = TvColors.TextSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    (meta?.description ?: preview.description)?.let {
                        Text(it, style = TvType.Body, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val facts = listOfNotNull(meta?.genres?.take(3)?.joinToString(" • ")?.ifBlank { null }, meta?.releaseInfo)
                        if (facts.isNotEmpty()) Text(facts.joinToString("   •   "), style = TvType.Body.copy(color = TvColors.TextSecondary))
                        (meta?.imdbRating ?: preview.imdbRating)?.takeIf { it.isNotBlank() }?.let { ImdbBadge(it) }
                    }
                    val more = listOfNotNull(meta?.runtime, meta?.country?.split(",")?.firstOrNull()?.trim(), meta?.language?.uppercase())
                    if (more.isNotEmpty()) Text(more.joinToString("   •   "), style = TvType.Body)
                    if (ui.loading && meta == null) ActivityIndicator(24.dp)
                }
            }
            if (episodes.isNotEmpty()) {
                item {
                    Episodes(
                        meta!!,
                        preview,
                        sources = { ep -> ui.sources[target(ep, 0).request] },
                        onFocusEpisode = { ep -> vm.prefetch(target(ep, 0).request) },
                        onPlayEpisode = { ep -> onPlay(target(ep, if (ep === resumeEp) preview.resumeMs ?: 0 else 0)) },
                    )
                }
            }
            val cast = meta?.appExtras?.cast.orEmpty().ifEmpty { meta?.cast.orEmpty().map { CastMember(it) } }
            if (cast.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Cast", style = TvType.Headline)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            items(cast.take(20)) { CastFace(it) }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(ui.loading, playTarget.request) { if (!ui.loading) vm.prefetch(playTarget.request) }
    // Il fuoco va su Riproduci appena compare.
    // Una volta sola: le fonti che arrivano dopo non devono riportare indietro il fuoco.
    var focusedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(ui.sources[playTarget.request]) {
        if (!focusedOnce && (ui.sources[playTarget.request] ?: 0) > 0) { focusedOnce = runCatching { primary.requestFocus() }.isSuccess }
    }
}

private fun nextAiring(meta: MetaDetail?): String? {
    meta ?: return null
    val now = System.currentTimeMillis()
    val next = meta.videos.filter { (it.season ?: 0) > 0 }
        .mapNotNull { v -> parseTimestampMs(v.released)?.let { it to v } }
        .filter { it.first > now }
        .minByOrNull { it.first } ?: return null
    val day = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.ITALIAN).format(java.util.Date(next.first))
    return "Prossimo episodio: S${next.second.season} E${next.second.episode} · $day"
}

@Composable
private fun InfoChip(text: String) {
    Box(Modifier.background(Color(0x99000000), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("📅  $text", style = TvType.Body)
    }
}

@Composable
private fun PillButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusCard(modifier.height(44.dp).width(210.dp), corner = 22.dp, onClick = onClick) { focused ->
        Box(
            Modifier.fillMaxSize().background(if (focused) TvColors.Focus else Color(0x33FFFFFF), RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("▶  $label", style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RoundButton(glyph: String, label: String, onClick: () -> Unit) {
    FocusCard(Modifier.size(44.dp), corner = 22.dp, onClick = onClick) { focused ->
        Box(Modifier.fillMaxSize().background(if (focused) TvColors.Focus else Color.Transparent, RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) {
            Text(glyph, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text))
        }
    }
}

@Composable
private fun CastFace(member: CastMember) {
    val context = LocalContext.current
    Column(Modifier.width(120.dp), horizontalAlignment = Alignment.Start) {
        Box(
            Modifier.size(100.dp).background(Color(0x26FFFFFF), androidx.compose.foundation.shape.CircleShape).clip(androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (!member.photo.isNullOrBlank()) {
                RetryImage(
                    model = ImageRequest.Builder(context).data(member.photo).size(200, 200).build(),
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(member.name.take(1), style = TvType.Title)
            }
        }
        Text(member.name, style = TvType.Caption.copy(color = TvColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        member.character?.let { Text(it, style = TvType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Stagioni come pillole, episodi in card larghe con immagine, numero, titolo, trama, durata e data. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Episodes(
    meta: MetaDetail,
    preview: MetaPreview,
    sources: (MetaVideo) -> Int?,
    onFocusEpisode: (MetaVideo) -> Unit,
    onPlayEpisode: (MetaVideo) -> Unit,
) {
    val seasons = meta.seasons.filter { it > 0 }
    var season by remember(meta.id) { mutableStateOf(preview.season?.takeIf { it in seasons } ?: seasons.firstOrNull() ?: 1) }
    val openSeason = remember { FocusRequester() }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Margine attorno alle pillole: ingrandite a fuoco non vengono tagliate ai bordi della riga.
        LazyRow(
            modifier = Modifier.offset(x = (-12).dp, y = 0.dp).focusRestorer(openSeason),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(seasons) { s ->
                FocusCard(Modifier.height(38.dp).then(if (s == season) Modifier.focusRequester(openSeason) else Modifier), corner = 19.dp, glassFill = false, onClick = { season = s }) { focused ->
                    Box(
                        // Il riempimento copre tutto il pulsante, come i filtri delle fonti.
                        Modifier.fillMaxHeight().background(
                            when {
                                focused -> TvColors.Focus
                                s == season -> Color(0x40FFFFFF)
                                else -> Color.Transparent
                            },
                            RoundedCornerShape(19.dp),
                        ).padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Stagione $s", style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text))
                    }
                }
            }
        }
        val episodes = meta.videos.filter { it.season == season }.sortedBy { it.episode ?: 0 }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            items(episodes, key = { it.id.ifBlank { "${it.season}:${it.episode}" } }) { ep ->
                val current = ep.season == preview.season && ep.episode == preview.episode
                EpisodeCard(
                    ep,
                    if (current) preview.progress else null,
                    fallbackArt = meta.background,
                    sources = sources(ep),
                    onFocus = { onFocusEpisode(ep) },
                ) { onPlayEpisode(ep) }
            }
        }
    }
}

@Composable
private fun EpisodeCard(ep: MetaVideo, progress: Float?, fallbackArt: String?, sources: Int?, onFocus: () -> Unit, onClick: () -> Unit) {
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }
    // Le fonti dell'episodio si cercano quando ti fermi un attimo su di lui, non per tutti.
    LaunchedEffect(isFocused) { if (isFocused) { kotlinx.coroutines.delay(400); onFocus() } }
    // Senza fotogramma dell'episodio si usa l'immagine della serie: nessuna card vuota.
    val art = ep.thumbnail?.takeIf { it.isNotBlank() } ?: fallbackArt
    FocusCard(
        Modifier.size(320.dp, 206.dp).onFocusChanged { isFocused = it.isFocused },
        corner = 16.dp,
        glassFill = art == null,
        // Senza fonti l'episodio non parte.
        onClick = { if ((sources ?: 1) > 0) onClick() },
    ) {
        if (art != null) {
            RetryImage(
                model = ImageRequest.Builder(context).data(art).size(640, 412).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.2f to Color(0x33000000), 1f to Color(0xE6000000))))
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.background(Color(0x66000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("EPISODIO ${ep.episode ?: ""}", style = TvType.Caption.copy(color = TvColors.Text))
                }
                when {
                    isFocused && sources == null -> Text("cerco le fonti…", style = TvType.Caption)
                    sources == 0 -> Text("nessuna fonte", style = TvType.Caption)
                }
            }
            Text(ep.name ?: ep.title ?: "Episodio", style = TvType.Tab, maxLines = 1, overflow = TextOverflow.Ellipsis)
            (ep.overview ?: ep.description)?.let { Text(it, style = TvType.Caption.copy(color = TvColors.Text), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            parseTimestampMs(ep.released)?.let {
                Text(java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.ITALIAN).format(java.util.Date(it)), style = TvType.Caption)
            }
        }
        progress?.let {
            androidx.compose.foundation.Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(10.dp).padding(horizontal = 14.dp, vertical = 3.dp)) {
                val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2)
                drawRoundRect(Color(0x55FFFFFF), cornerRadius = r)
                drawRoundRect(Color.White, size = size.copy(width = size.width * it.coerceIn(0.03f, 1f)), cornerRadius = r)
            }
        }
    }
}
