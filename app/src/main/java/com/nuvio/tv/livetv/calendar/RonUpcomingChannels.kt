package com.nuvio.tv.livetv.calendar

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.NextUpInfo
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RonUpcomingChannelsEntryPoint {
    fun liveTvChannelStore(): com.nuvio.tv.livetv.data.LiveTvChannelStore
    fun liveTvPreferences(): com.nuvio.tv.livetv.data.LiveTvPreferences
    fun liveTvPlayback(): com.nuvio.tv.livetv.player.LiveTvPlaybackController
}

/**
 * ron1n-tv: canali TV scelti da te che compaiono in Home in «In arrivo»: OK apre il canale in
 * diretta. Si scelgono nelle Impostazioni della TV in diretta (tra i canali preferiti).
 */
object RonUpcomingChannels {
    const val PREFIX = "ron-channel:"
    private const val PREFS = "ron1n_upcoming_channels"
    private const val KEY = "keys"

    fun isChannelCard(contentId: String): Boolean = contentId.startsWith(PREFIX)

    private fun entry(context: Context) =
        EntryPointAccessors.fromApplication(context.applicationContext, RonUpcomingChannelsEntryPoint::class.java)

    fun keys(context: Context): List<String> =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty().split('\n').filter { it.isNotBlank() }

    fun setKeys(context: Context, keys: List<String>) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, keys.distinct().joinToString("\n")).apply()
        CalendarHomeFeed.channelsChanged()
    }

    fun remove(context: Context, key: String) = setKeys(context, keys(context) - key)

    /** Le schede dei canali scelti, nell'ordine in cui li hai scelti. */
    fun cards(context: Context): List<ContinueWatchingItem.NextUp> {
        val chosen = keys(context)
        if (chosen.isEmpty()) return emptyList()
        val store = runCatching { entry(context).liveTvChannelStore() }.getOrNull() ?: return emptyList()
        return chosen.mapIndexedNotNull { i, key ->
            val ch = store.displayedChannel(key) ?: return@mapIndexedNotNull null
            card(ch, i)
        }
    }

    private fun card(ch: LiveChannel, index: Int) = ContinueWatchingItem.NextUp(
        info = NextUpInfo(
            contentId = PREFIX + ch.key,
            contentType = "series",
            name = ch.name,
            poster = ch.logo,
            backdrop = null,
            logo = ch.logo,
            videoId = ch.key,
            season = 0,
            episode = 0,
            episodeTitle = "Canale ${ch.number} · in diretta",
            thumbnail = ch.logo,
            released = null,
            hasAired = false,
            airDateLabel = "In diretta",
            lastWatched = 0L,
            sortTimestamp = index.toLong(),
            releaseTimestamp = index.toLong(),
            isReleaseAlert = false,
            fromCalendar = true
        )
    )

    /** OK sulla scheda: il canale in diretta. False se il canale non c'è più. */
    fun play(context: Context, contentId: String): Boolean {
        val key = contentId.removePrefix(PREFIX)
        val ep = runCatching { entry(context) }.getOrNull() ?: return false
        val ch = ep.liveTvChannelStore().displayedChannel(key) ?: return false
        ep.liveTvPlayback().play(ch)
        CalendarNav.openLiveTv()
        return true
    }

    /** I canali preferiti, tra cui scegliere. */
    suspend fun favorites(context: Context): List<LiveChannel> {
        val ep = runCatching { entry(context) }.getOrNull() ?: return emptyList()
        val favs = runCatching { ep.liveTvPreferences().userState.first().favorites }.getOrDefault(emptyList())
        val store = ep.liveTvChannelStore()
        return favs.mapNotNull { store.displayedChannel(it) }.distinctBy { it.key }
    }
}

/** Impostazioni: quali canali preferiti compaiono in «In arrivo». */
@Composable
fun RonUpcomingChannelsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var channels by remember { mutableStateOf<List<LiveChannel>?>(null) }
    var chosen by remember { mutableStateOf(RonUpcomingChannels.keys(context)) }
    LaunchedEffect(Unit) { channels = RonUpcomingChannels.favorites(context) }
    val first = remember { FocusRequester() }
    LaunchedEffect(channels) { if (!channels.isNullOrEmpty()) runCatching { first.requestFocus() } }

    NuvioDialog(
        onDismiss = onDismiss,
        title = "Canali in «In arrivo»",
        subtitle = "Scegli tra i tuoi canali preferiti: in Home compaiono in «In arrivo» e OK li apre in diretta.",
        width = 560.dp
    ) {
        val list = channels
        when {
            list == null -> Text("Carico i canali…")
            list.isEmpty() -> Text("Non hai canali preferiti: aggiungili dalla guida della TV, poi tornano qui.")
            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(list, key = { it.key }) { ch ->
                    val on = ch.key in chosen
                    Button(
                        onClick = {
                            chosen = if (on) chosen - ch.key else chosen + ch.key
                            RonUpcomingChannels.setKeys(context, chosen)
                        },
                        modifier = (if (ch.key == list.first().key) Modifier.focusRequester(first) else Modifier).fillMaxWidth(),
                        colors = ButtonDefaults.colors(
                            containerColor = NuvioTheme.colors.BackgroundCard,
                            contentColor = NuvioTheme.colors.TextPrimary
                        )
                    ) {
                        Text((if (on) "✓ " else "") + "${ch.number}  ${ch.name}")
                    }
                }
            }
        }
    }
}
