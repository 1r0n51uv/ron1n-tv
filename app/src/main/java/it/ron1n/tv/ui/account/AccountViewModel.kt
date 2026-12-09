package it.ron1n.tv.ui.account

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.ron1n.tv.graph
import it.ron1n.tv.core.nuvio.NuvioSession
import it.ron1n.tv.core.nuvio.QrLoginState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AccountUi(
    val configured: Boolean,
    val session: NuvioSession? = null,
    val qr: QrLoginState? = null,
    val registered: Boolean? = null,
)

class AccountViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val qr = MutableStateFlow<QrLoginState?>(null)
    private val registered = MutableStateFlow<Boolean?>(null)
    private var qrJob: Job? = null

    val ui: StateFlow<AccountUi> = combine(graph.account.session, qr, registered, graph.nuvioConfig) { session, qrState, reg, cfg ->
        AccountUi(configured = cfg.isConfigured, session = session, qr = qrState, registered = reg)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AccountUi(configured = graph.config.isConfigured))

    init {
        if (graph.account.session.value != null) refreshRegistration(force = false)
    }

    fun startQrLogin() {
        qrJob?.cancel()
        qrJob = viewModelScope.launch {
            graph.qrLogin.run(graph.deviceName).collect { state ->
                qr.value = state
                if (state is QrLoginState.SignedIn) {
                    graph.account.signIn(state.session)
                    qr.value = null
                    // Subito dopo il login la registrazione è forzata, come in Nuvio.
                    refreshRegistration(force = true)
                }
            }
        }
    }

    fun cancelQrLogin() {
        qrJob?.cancel()
        qr.value = null
    }

    fun signOut() {
        cancelQrLogin()
        graph.account.signOut()
        registered.value = null
    }

    private fun refreshRegistration(force: Boolean) {
        viewModelScope.launch {
            registered.value = graph.registration.registerIfSignedIn(force)
        }
    }
}
