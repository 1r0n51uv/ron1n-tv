package com.nuvio.tv

import android.content.Context
import com.nuvio.tv.domain.repository.WatchProgressRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RonWatchProgressEntryPoint {
    fun watchProgressRepository(): WatchProgressRepository
}

/** ron1n-tv: "Segna come non visto" su un titolo iniziato: si cancella l'avanzamento di quell'episodio (o del film). */
object RonMarkUnwatched {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun run(context: Context, contentId: String, season: Int?, episode: Int?) {
        val repo = EntryPointAccessors.fromApplication(context.applicationContext, RonWatchProgressEntryPoint::class.java)
            .watchProgressRepository()
        scope.launch {
            runCatching { repo.removeProgress(contentId, season, episode) }
        }
    }
}
