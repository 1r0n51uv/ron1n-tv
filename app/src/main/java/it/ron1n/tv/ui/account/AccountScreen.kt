package it.ron1n.tv.ui.account

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import it.ron1n.tv.ui.home.ActivityIndicator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import it.ron1n.tv.core.nuvio.QrLoginState
import it.ron1n.tv.graph
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.GlassPanel
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType

/** Impostazioni → Account Nuvio: login col QR, stato della registrazione, uscita. */
@Composable
fun AccountScreen(entry: FocusRequester, vm: AccountViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()

    BackHandler(enabled = ui.qr != null) { vm.cancelQrLogin() }

    Column(
        Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 48.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        GlassPanel(Modifier.width(720.dp).focusRequester(entry).focusGroup(), corner = 28.dp) {
            Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Account Nuvio", style = TvType.Title)
                when {
                    !ui.configured -> Text(
                        "La TV non ha ancora l'indirizzo del server Nuvio: arriva dal mini PC tramite la pagina di configurazione.",
                        style = TvType.Body.copy(color = TvColors.TextSecondary),
                    )
                    ui.session != null -> SignedIn(
                        email = ui.session?.email,
                        registered = ui.registered,
                        onSignOut = vm::signOut,
                    )
                    ui.qr != null -> QrPanel(state = ui.qr!!, onRegenerate = vm::startQrLogin, onCancel = vm::cancelQrLogin)
                    else -> SignedOut(onSignIn = vm::startQrLogin)
                }
            }
        }
        if (ui.qr == null) {
            UpdatePanel()
            P2pPanel()
            PhoneSetup()
        }
    }
}

/** Configura dal telefono: QR verso la pagina della TV sulla rete di casa. */
@Composable
private fun PhoneSetup() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val graph = context.graph
    val ip = remember { graph.deviceIp }
    val iptv by graph.iptv.collectAsStateWithLifecycle()
    GlassPanel(Modifier.width(720.dp), corner = 28.dp) {
        Row(Modifier.padding(28.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ip != null) {
                val url = "http://$ip:${it.ron1n.tv.server.CONFIG_PORT}"
                val bitmap = remember(url) { qrBitmap(url, 320) }
                Box(Modifier.size(150.dp).background(TvColors.Text, RoundedCornerShape(16.dp)).padding(10.dp)) {
                    Image(bitmap = bitmap, contentDescription = "QR per configurare dal telefono", modifier = Modifier.fillMaxSize())
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Configura dal telefono", style = TvType.Headline)
                    Text("Inquadra il codice con il telefono, sulla stessa rete di casa.", style = TvType.Body.copy(color = TvColors.TextSecondary))
                    Text(url, style = TvType.Caption)
                    Text(if (iptv != null) "Sorgente IPTV: configurata" else "Sorgente IPTV: da configurare", style = TvType.Caption.copy(color = TvColors.Text))
                }
            } else {
                Text("La TV non è in rete: la configurazione dal telefono non è disponibile.", style = TvType.Body.copy(color = TvColors.TextSecondary))
            }
        }
    }
}

@Composable
private fun SignedOut(onSignIn: () -> Unit) {
    Text(
        "Libreria, Continua a guardare e progressi arrivano dal tuo account Nuvio, lo stesso dell'app sul telefono.",
        style = TvType.Body.copy(color = TvColors.TextSecondary),
    )
    PlatterButton("Accedi con il telefono", onSignIn, autoFocus = false)
}

@Composable
private fun SignedIn(email: String?, registered: Boolean?, onSignOut: () -> Unit) {
    Text("Connesso${email?.let { " come $it" }.orEmpty()}.", style = TvType.Body)
    Text(
        when (registered) {
            true -> "Questa TV è tra i dispositivi dell'account come Nuvio TV."
            false -> "Registrazione del dispositivo non riuscita: riprovo al prossimo avvio."
            null -> "Registro questa TV tra i dispositivi dell'account…"
        },
        style = TvType.Body.copy(color = TvColors.TextSecondary),
    )
    PlatterButton("Esci", onSignOut, autoFocus = false)
}

@Composable
private fun QrPanel(state: QrLoginState, onRegenerate: () -> Unit, onCancel: () -> Unit) {
    when (state) {
        QrLoginState.Starting -> {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ActivityIndicator(28.dp)
                Text("Preparo il codice…", style = TvType.Body.copy(color = TvColors.TextSecondary))
            }
            QrButtons(onRegenerate, onCancel, focusRegenerate = false)
        }
        is QrLoginState.Waiting -> {
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(state) {
                while (true) {
                    now = System.currentTimeMillis()
                    delay(1000)
                }
            }
            val remainingS = state.expiresAtMs?.let { ((it - now) / 1000).coerceAtLeast(0) }
            val expired = remainingS == 0L
            val bitmap = remember(state.url) { qrBitmap(state.url) }
            val dim by animateFloatAsState(if (expired) 0.12f else 1f, tween(300), label = "dim")
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(220.dp)
                        .graphicsLayer { alpha = dim }
                        .background(TvColors.Text, RoundedCornerShape(20.dp))
                        .padding(12.dp),
                ) {
                    Image(bitmap = bitmap, contentDescription = "Codice QR per accedere", modifier = Modifier.fillMaxSize())
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (expired) "Il codice è scaduto: generane uno nuovo." else "Inquadra il codice con il telefono e approva l'accesso.",
                        style = TvType.Body,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("Codice", style = TvType.Caption)
                    Text(state.userCode, style = TvType.LargeTitle.copy(color = if (expired) TvColors.TextTertiary else TvColors.Text))
                    if (remainingS != null) {
                        Text(
                            if (expired) "Scaduto" else "Scade tra %d:%02d".format(remainingS / 60, remainingS % 60),
                            style = TvType.Caption.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }
            QrButtons(onRegenerate, onCancel, focusRegenerate = expired)
        }
        QrLoginState.Expired -> Retry("Il codice è scaduto.", onRegenerate, onCancel)
        is QrLoginState.Ended -> Retry(
            if (state.status == "used") "Il codice è già stato usato." else "Accesso annullato dal telefono.",
            onRegenerate,
            onCancel,
        )
        is QrLoginState.Failed -> Retry("Non riesco a raggiungere Nuvio: ${state.message.take(160)}", onRegenerate, onCancel)
        is QrLoginState.SignedIn -> Text("Accesso eseguito.", style = TvType.Body)
    }
}

/** Rigenera e Annulla. Il fuoco resta sempre qui dentro: se sparisse, finirebbe sulla barra delle schede. */
@Composable
private fun QrButtons(onRegenerate: () -> Unit, onCancel: () -> Unit, focusRegenerate: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        PlatterButton("Rigenera", onRegenerate, autoFocus = focusRegenerate, width = 200.dp)
        PlatterButton("Annulla", onCancel, autoFocus = !focusRegenerate, width = 200.dp)
    }
}

@Composable
private fun Retry(message: String, onRegenerate: () -> Unit, onCancel: () -> Unit) {
    Text(message, style = TvType.Body.copy(color = TvColors.TextSecondary))
    QrButtons(onRegenerate, onCancel, focusRegenerate = true)
}

@Composable
private fun PlatterButton(label: String, onClick: () -> Unit, autoFocus: Boolean = true, width: androidx.compose.ui.unit.Dp = 300.dp) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(label, autoFocus) { if (autoFocus) runCatching { focus.requestFocus() } }
    FocusCard(Modifier.focusRequester(focus).height(52.dp).width(width), corner = 26.dp, onClick = onClick) { focused ->
        Box(
            Modifier.fillMaxSize().background(if (focused) TvColors.Focus else TvColors.Scrim.copy(alpha = 0f), RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text))
        }
    }
}

/** Aggiornamenti dalle release GitHub, come Nuvio: compare solo se c'è una versione più nuova. */
@Composable
private fun UpdatePanel() {
    val graph = androidx.compose.ui.platform.LocalContext.current.graph
    val release by graph.availableUpdate.collectAsStateWithLifecycle()
    val r = release ?: return
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var state by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    GlassPanel(Modifier.width(720.dp), corner = 28.dp) {
        Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Aggiornamento ${r.version} disponibile", style = TvType.Headline)
            r.notes.lines().filter { it.isNotBlank() }.take(4).forEach { Text(it.trim().removePrefix("- "), style = TvType.Caption) }
            state?.let { Text(it, style = TvType.Body.copy(color = TvColors.TextSecondary)) }
            PlatterButton("Installa ${r.version}", {
                state = "Scarico…"
                scope.launch {
                    state = runCatching { graph.installUpdate(r); "Conferma l'installazione sullo schermo." }
                        .getOrElse { "Download non riuscito: riprova." }
                }
            }, autoFocus = false)
        }
    }
}

/** Streaming P2P (torrent) come nelle impostazioni di Nuvio: OK cambia il valore. */
@Composable
private fun P2pPanel() {
    val graph = androidx.compose.ui.platform.LocalContext.current.graph
    val ts = graph.torrentSettings
    val s by ts.settings.collectAsStateWithLifecycle()
    GlassPanel(Modifier.width(720.dp), corner = 28.dp) {
        Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Streaming P2P", style = TvType.Headline)
            Text("Fonti torrent degli addon, riprodotte col motore di Nuvio. Il tuo IP è visibile agli altri peer.", style = TvType.Caption)
            var askConsent by remember { androidx.compose.runtime.mutableStateOf(false) }
            SettingRow("Streaming P2P", if (s.p2pEnabled) "Attivo" else "Disattivo") {
                if (s.p2pEnabled) ts.setP2pEnabled(false) else askConsent = true
            }
            // Il consenso di Nuvio, prima di accendere il P2P (con il P2P spento le fonti torrent non compaiono).
            if (askConsent && !s.p2pEnabled) {
                Text(
                    "Lo streaming P2P usa la tecnologia peer-to-peer. Abilitandolo accetti che: il tuo indirizzo IP sarà visibile agli altri peer; " +
                        "sei l'unico responsabile per i contenuti a cui accedi; confermi di avere il diritto di trasmetterli nella tua giurisdizione. " +
                        "Puoi disattivarlo qui in qualsiasi momento.",
                    style = TvType.Caption,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PlatterButton("Abilita P2P", { ts.setP2pEnabled(true); askConsent = false }, autoFocus = true, width = 220.dp)
                    PlatterButton("Annulla", { askConsent = false }, autoFocus = false, width = 220.dp)
                }
            }
            if (s.p2pEnabled) {
                SettingRow("Profilo torrent", s.torrentProfile.label) {
                    val all = it.ron1n.tv.torrent.TorrentProfile.entries
                    ts.setTorrentProfile(all[(s.torrentProfile.ordinal + 1) % all.size])
                }
                SettingRow("Cache torrent", s.cacheSize.label) {
                    val all = listOf(
                        it.ron1n.tv.torrent.TorrentCacheSize.MEMORY_ONLY,
                        it.ron1n.tv.torrent.TorrentCacheSize.GB_2,
                        it.ron1n.tv.torrent.TorrentCacheSize.GB_5,
                    )
                    ts.setCacheSize(all[(all.indexOf(s.cacheSize) + 1).mod(all.size)])
                }
                SettingRow("Upload ai peer", if (s.enableUpload) "Sì" else "No") { ts.setEnableUpload(!s.enableUpload) }
                SettingRow("Statistiche torrent", if (s.hideTorrentStats) "Nascoste" else "Visibili") { ts.setHideTorrentStats(!s.hideTorrentStats) }
            }
        }
    }
}

@Composable
private fun SettingRow(label: String, value: String, onClick: () -> Unit) {
    FocusCard(Modifier.fillMaxWidth().height(52.dp), corner = 16.dp, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxSize().background(if (focused) TvColors.Focus else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(16.dp)).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text))
            Text(value, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.TextSecondary))
        }
    }
}
