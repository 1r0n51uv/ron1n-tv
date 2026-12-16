package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.NextEpisodeThresholdMode
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.core.util.isEpisodeReleaseAired
import com.nuvio.tv.core.util.parseEpisodeReleaseLocalDate
import com.nuvio.tv.domain.model.Video
import java.time.Clock
import java.time.LocalDate

object PlayerNextEpisodeRules {
    fun resolveNextEpisode(
        videos: List<Video>,
        currentSeason: Int?,
        currentEpisode: Int
    ): Video? {
        // Absolute-numbered content (e.g. some anime via Kitsu) carries no season; order by episode
        // number alone and advance to the next one.
        if (currentSeason == null) {
            val sorted = videos
                .filter { it.episode != null }
                .sortedWith(compareBy<Video>({ it.season ?: 0 }, { it.episode ?: 0 }))
            val index = sorted.indexOfFirst { it.episode == currentEpisode }
            return if (index < 0) null else sorted.getOrNull(index + 1)
        }

        val sortedEpisodes = videos
            .filter { it.season != null && it.episode != null }
            .sortedWith(compareBy<Video> { it.season ?: Int.MAX_VALUE }.thenBy { it.episode ?: Int.MAX_VALUE })

        val currentIndex = sortedEpisodes.indexOfFirst {
            it.season == currentSeason && it.episode == currentEpisode
        }
        if (currentIndex < 0) return null

        return sortedEpisodes.getOrNull(currentIndex + 1)
    }

    fun shouldShowNextEpisodeCard(
        positionMs: Long,
        durationMs: Long,
        skipIntervals: List<SkipInterval>,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float
    ): Boolean {
        // A duration below the current position is not a valid end-of-video signal.
        if (durationMs > 0L && positionMs > durationMs + END_OF_VIDEO_EPSILON_MS) return false

        // Outro timestamps from a longer release can start after this file ends.
        // They can never be reached, so fall back to the user's threshold.
        val outroSegments = skipIntervals.filter {
            it.type in OUTRO_SEGMENT_TYPES &&
                (durationMs <= 0L || it.startTime * 1_000.0 < durationMs)
        }

        // ron1n-tv: la scheda compare alla scena dopo i titoli se IntroDB la conosce, altrimenti
        // all'inizio dei titoli; se non cliccata, il prossimo episodio parte da solo (come l'originale).
        if (outroSegments.isNotEmpty()) {
            if (durationMs <= 0L) return false
            // Solo titoli nella seconda metà: un capitolo «finale» all'inizio non è la fine dell'episodio.
            val endCredits = outroSegments.filter { it.startTime * 1_000.0 >= durationMs / 2.0 }
            val credits = endCredits.minByOrNull { it.startTime }
            if (credits != null) {
                val scene = credits.followingPostCreditsScene(skipIntervals, durationMs)
                    ?.takeIf { it.provider != "heuristic" }
                return positionMs / 1_000.0 >= (scene?.startTime ?: credits.startTime)
            }
        }

        // Fallback to the settings threshold when no outro data exists.
        if (durationMs <= 0L) return false
        // ron1n-tv: senza tempi dei titoli (IntroDB ne ha pochi) la scheda compare almeno
        // NO_DATA_LEAD_MS prima della fine, non a pochi secondi dalla fine.
        val remainingMs = durationMs - positionMs
        val leadMs = if (durationMs >= MIN_DURATION_FOR_LEAD_MS) NO_DATA_LEAD_MS else 0L
        if (remainingMs <= leadMs) return true
        return when (thresholdMode) {
            NextEpisodeThresholdMode.PERCENTAGE -> {
                val clampedPercent = thresholdPercent.coerceIn(97f, 100f)
                (positionMs.toDouble() / durationMs.toDouble()) >= (clampedPercent / 100.0)
            }
            NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
                val clampedMinutes = thresholdMinutesBeforeEnd.coerceIn(0f, 3.5f)
                remainingMs <= (clampedMinutes * 60_000f).toLong()
            }
        }
    }

    fun postCreditsSkipStartMs(
        skipIntervals: List<SkipInterval>,
        durationMs: Long
    ): Long? =
        skipIntervals
            .filter { it.startTime.isFinite() && it.followingPostCreditsScene(skipIntervals, durationMs) != null }
            .minOfOrNull { (it.startTime * 1_000.0).toLong() }

    /** True when a reading is clearly before the end and outside the next-episode window. */
    fun isAwayFromEnd(
        positionMs: Long,
        durationMs: Long,
        skipIntervals: List<SkipInterval>,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float
    ): Boolean =
        durationMs > 0L &&
            positionMs < durationMs - NEAR_END_MS &&
            !shouldShowNextEpisodeCard(
                positionMs = positionMs,
                durationMs = durationMs,
                skipIntervals = skipIntervals,
                thresholdMode = thresholdMode,
                thresholdPercent = thresholdPercent,
                thresholdMinutesBeforeEnd = thresholdMinutesBeforeEnd
            )

    fun parseEpisodeReleaseDate(raw: String?): LocalDate? {
        return parseEpisodeReleaseLocalDate(raw)
    }

    fun hasEpisodeAired(raw: String?, clock: Clock = Clock.systemDefaultZone()): Boolean {
        return isEpisodeReleaseAired(raw, clock) ?: true
    }

    val OUTRO_SEGMENT_TYPES = setOf("outro", "ed", "mixed-ed")

    const val POST_OUTRO_AUTOPLAY_GAP_MS = 5_000L

    const val END_OF_VIDEO_EPSILON_MS = 1_000L

    /** ron1n-tv: anticipo minimo della scheda quando mancano i tempi dei titoli. */
    const val NO_DATA_LEAD_MS = 90_000L
    const val MIN_DURATION_FOR_LEAD_MS = 8 * 60_000L

    /** How close to the duration MPV treats as the end of the file. */
    const val NEAR_END_MS = 500L
}
