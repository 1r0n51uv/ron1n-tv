package com.nuvio.tv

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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import com.nuvio.tv.core.plugin.PluginManager
import com.nuvio.tv.core.streams.supportsStreamResource
import com.nuvio.tv.data.local.BingeGroupCacheDataStore
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RonPinnedSourceEntryPoint {
    fun bingeGroupCacheDataStore(): BingeGroupCacheDataStore
    fun addonRepository(): AddonRepository
    fun pluginManager(): PluginManager
}

/**
 * ron1n-tv: la fonte fissata per un titolo. Riprendi e l'episodio successivo partono da lei; se
 * lì l'episodio non c'è valgono le regole automatiche di sempre.
 */
object RonPinnedSource {
    private fun entry(context: Context) =
        EntryPointAccessors.fromApplication(context.applicationContext, RonPinnedSourceEntryPoint::class.java)

    /** Le fonti che si possono fissare: addon con flussi per questo tipo e plugin attivi, coi nomi delle fonti. */
    suspend fun sourceNames(context: Context, contentId: String, contentType: String): List<String> {
        val e = entry(context)
        val addons = runCatching {
            e.addonRepository().getInstalledAddons().first().enabledAddons()
                .filter { it.supportsStreamResource(contentType, contentId) }
                .map { it.displayName }
        }.getOrDefault(emptyList())
        val plugins = runCatching {
            val pm = e.pluginManager()
            if (!pm.pluginsEnabled.first()) return@runCatching emptyList()
            val grouped = pm.groupStreamsByRepository.first()
            val repos = if (grouped) pm.repositories.first().associateBy { it.id } else emptyMap()
            pm.enabledScrapers.first().map { s ->
                if (grouped) repos[s.repositoryId]?.name?.takeIf { it.isNotBlank() } ?: s.name else s.name
            }
        }.getOrDefault(emptyList())
        // Le copie del tuo provider IPTV (On Demand), sempre tra le scelte.
        val onDemand = listOf(com.nuvio.tv.livetv.ondemand.OnDemandStreams.groupDisplayName(context))
        return (addons + plugins + onDemand).filter { it.isNotBlank() }.distinct()
    }
}

/** ron1n-tv: voce «Fonte preferita» nei menu del titolo (pressione lunga). */
@Composable
fun RonPinnedSourceButton(contentId: String, contentType: String, onDone: () -> Unit) {
    if (contentId.isBlank()) return
    val context = LocalContext.current
    val store = remember { EntryPointAccessors.fromApplication(context.applicationContext, RonPinnedSourceEntryPoint::class.java).bingeGroupCacheDataStore() }
    var refresh by remember { mutableStateOf(0) }
    val pinned by produceState<String?>(null, contentId, refresh) { value = store.getPinnedSource(contentId) }
    var picking by remember { mutableStateOf(false) }

    Button(
        onClick = { picking = true },
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary
        )
    ) {
        Text("Fonte preferita: ${pinned ?: "automatica"}")
    }

    if (picking) {
        RonPinnedSourceDialog(
            contentId = contentId,
            contentType = contentType,
            current = pinned,
            onPicked = { name ->
                picking = false
                refresh++
                onDone()
            },
            onDismiss = { picking = false }
        )
    }
}

@Composable
private fun RonPinnedSourceDialog(
    contentId: String,
    contentType: String,
    current: String?,
    onPicked: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { EntryPointAccessors.fromApplication(context.applicationContext, RonPinnedSourceEntryPoint::class.java).bingeGroupCacheDataStore() }
    val names by produceState<List<String>?>(null, contentId) {
        value = RonPinnedSource.sourceNames(context, contentId, contentType)
    }
    val lastUsed by produceState<String?>(null, contentId) { value = store.getLastSource(contentId) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(names) { if (names != null) runCatching { firstFocus.requestFocus() } }

    fun pick(name: String?) {
        scope.launch {
            store.setPinnedSource(contentId, name)
            onPicked(name)
        }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = "Fonte preferita",
        subtitle = "Riprendi e l'episodio successivo partono da questa fonte. Se lì l'episodio non c'è, si usa la prima disponibile.",
        width = 520.dp
    ) {
        val options = listOf<String?>(null) + names.orEmpty()
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(options, key = { it ?: "\u0000auto" }) { name ->
                val label = when {
                    name == null -> "Automatica" + (lastUsed?.let { " (ultima usata: $it)" } ?: "")
                    else -> name
                }
                val selected = name.equals(current, ignoreCase = true) || (name == null && current == null)
                Button(
                    onClick = { pick(name) },
                    modifier = (if (name == null) Modifier.focusRequester(firstFocus) else Modifier).fillMaxWidth(),
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.BackgroundCard,
                        contentColor = NuvioTheme.colors.TextPrimary
                    )
                ) {
                    Text(if (selected) "✓ $label" else label)
                }
            }
        }
    }
}
