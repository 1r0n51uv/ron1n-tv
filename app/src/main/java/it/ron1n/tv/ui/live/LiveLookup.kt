package it.ron1n.tv.ui.live

import android.content.Context
import it.ron1n.tv.core.iptv.LiveChannel
import it.ron1n.tv.core.sport.Match
import it.ron1n.tv.graph

/** Trova tra i canali IPTV quello su cui di solito passa la partita (DAZN, Sky Sport, Canale 5…). */
object LiveLookup {
    private var cache: List<LiveChannel>? = null

    suspend fun forMatch(context: Context, match: Match): Pair<List<LiveChannel>, Int>? {
        val client = context.graph.xtream ?: return null
        val all = cache ?: runCatching { client.liveChannels() }.getOrNull()?.also { cache = it } ?: return null
        for (name in match.league.italianChannels) {
            val wanted = name.lowercase()
            val hits = all.filter { it.name.lowercase().contains(wanted) }
                .sortedWith(compareBy({ !it.name.contains("FHD", true) && !it.name.contains("HD", true) }, { it.name.length }))
            if (hits.isNotEmpty()) return hits to 0
        }
        return null
    }
}
