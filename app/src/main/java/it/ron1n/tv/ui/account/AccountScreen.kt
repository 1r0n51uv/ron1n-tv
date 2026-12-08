package it.ron1n.tv.ui.account

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import it.ron1n.tv.core.nuvio.QrLoginState
import it.ron1n.tv.ui.theme.FocusCard
import it.ron1n.tv.ui.theme.GlassPanel
import it.ron1n.tv.ui.theme.TvColors
import it.ron1n.tv.ui.theme.TvType

/** Impostazioni → Account Nuvio: login col QR, stato della registrazione, uscita. */
@Composable
fun AccountScreen(vm: AccountViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()

    BackHandler(enabled = ui.qr != null) { vm.cancelQrLogin() }

    Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 28.dp), contentAlignment = Alignment.TopCenter) {
        GlassPanel(Modifier.width(720.dp), corner = 28.dp) {
            Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Account Nuvio", style = TvType.Title)
                when {
                    !ui.configured -> Text(
                        "Questa build non ha l'indirizzo di Nuvio. Sul mini PC aggiungi NUVIO_SUPABASE_URL e " +
                            "NUVIO_SUPABASE_ANON_KEY in local.properties e ricompila.",
                        style = TvType.Body.copy(color = TvColors.TextSecondary),
                    )
                    ui.session != null -> SignedIn(
                        email = ui.session?.email,
                        registered = ui.registered,
                        onSignOut = vm::signOut,
                    )
                    ui.qr != null -> QrPanel(state = ui.qr!!, onRetry = vm::startQrLogin)
                    else -> SignedOut(onSignIn = vm::startQrLogin)
                }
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
    PlatterButton("Accedi con il telefono", onSignIn)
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
    PlatterButton("Esci", onSignOut)
}

@Composable
private fun QrPanel(state: QrLoginState, onRetry: () -> Unit) {
    when (state) {
        QrLoginState.Starting -> Text("Preparo il codice…", style = TvType.Body.copy(color = TvColors.TextSecondary))
        is QrLoginState.Waiting -> {
            val bitmap = remember(state.url) { qrBitmap(state.url) }
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(220.dp).background(TvColors.Text, RoundedCornerShape(20.dp)).padding(12.dp),
                ) {
                    Image(bitmap = bitmap, contentDescription = "Codice QR per accedere", modifier = Modifier.fillMaxSize())
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Inquadra il codice con il telefono e approva l'accesso.", style = TvType.Body)
                    Spacer(Modifier.height(4.dp))
                    Text("Codice", style = TvType.Caption)
                    Text(state.userCode, style = TvType.LargeTitle)
                    Text("Indietro per annullare.", style = TvType.Caption)
                }
            }
        }
        QrLoginState.Expired -> Retry("Il codice è scaduto.", onRetry)
        is QrLoginState.Ended -> Retry(
            if (state.status == "used") "Il codice è già stato usato." else "Accesso annullato dal telefono.",
            onRetry,
        )
        is QrLoginState.Failed -> Retry("Non riesco a raggiungere Nuvio: ${state.message.take(160)}", onRetry)
        is QrLoginState.SignedIn -> Text("Accesso eseguito.", style = TvType.Body)
    }
}

@Composable
private fun Retry(message: String, onRetry: () -> Unit) {
    Text(message, style = TvType.Body.copy(color = TvColors.TextSecondary))
    PlatterButton("Nuovo codice", onRetry)
}

@Composable
private fun PlatterButton(label: String, onClick: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(label) { runCatching { focus.requestFocus() } }
    FocusCard(Modifier.focusRequester(focus).height(52.dp).width(300.dp), corner = 26.dp, onClick = onClick) { focused ->
        Box(
            Modifier.fillMaxSize().background(if (focused) TvColors.Focus else TvColors.Scrim.copy(alpha = 0f), RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = TvType.Tab.copy(color = if (focused) TvColors.FocusText else TvColors.Text))
        }
    }
}
