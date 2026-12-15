package com.nuvio.tv

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ron1n-tv: stato mostrato al posto del logo nella barra laterale.
 * Mentre la Home carica i cataloghi c'è uno spinner rosso; senza internet un wifi barrato rosso.
 */
object RonAppStatus {
    private val _homeLoading = MutableStateFlow(false)
    val homeLoading: StateFlow<Boolean> = _homeLoading.asStateFlow()
    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline.asStateFlow()
    @Volatile private var watching = false

    fun setHomeLoading(loading: Boolean) {
        _homeLoading.value = loading
    }

    /** Segue la rete di sistema; chiamarlo una volta (le chiamate successive non fanno nulla). */
    fun watchNetwork(context: Context) {
        if (watching) return
        watching = true
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        fun refresh() {
            _offline.value = runCatching {
                val caps = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }
                caps == null || !(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
            }.getOrDefault(false)
        }
        refresh()
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = refresh()
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refresh()
                override fun onLost(network: Network) = refresh()
            })
        }
    }

    internal fun state(loading: Boolean, offline: Boolean): RonLogoState = when {
        offline -> RonLogoState.OFFLINE
        loading -> RonLogoState.LOADING
        else -> RonLogoState.LOGO
    }
}

internal enum class RonLogoState { LOGO, LOADING, OFFLINE }

private val RON_STATUS_RED = Color(0xFFE53935)

/** Il logo (passato come [logo]) oppure, con una transizione animata, lo spinner o il wifi rotto. */
@Composable
fun RonStatusLogo(
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.CenterStart,
    logo: @Composable () -> Unit
) {
    val loading by RonAppStatus.homeLoading.collectAsState()
    val offline by RonAppStatus.offline.collectAsState()
    AnimatedContent(
        targetState = RonAppStatus.state(loading, offline),
        transitionSpec = {
            (fadeIn(tween(280)) + scaleIn(tween(280), initialScale = 0.7f)) togetherWith
                (fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.7f))
        },
        contentAlignment = contentAlignment,
        modifier = modifier,
        label = "ronStatusLogo"
    ) { state ->
        when (state) {
            RonLogoState.LOGO -> logo()
            RonLogoState.LOADING -> Box(Modifier.fillMaxHeight().aspectRatio(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.fillMaxHeight().aspectRatio(1f),
                    color = RON_STATUS_RED,
                    strokeWidth = 3.dp
                )
            }
            RonLogoState.OFFLINE -> Icon(
                imageVector = Icons.Filled.WifiOff,
                contentDescription = null,
                tint = RON_STATUS_RED,
                modifier = Modifier.fillMaxHeight().aspectRatio(1f)
            )
        }
    }
}
