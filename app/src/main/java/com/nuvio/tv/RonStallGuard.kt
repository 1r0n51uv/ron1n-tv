package com.nuvio.tv

import android.content.Context
import android.os.SystemClock

/**
 * ron1n-tv: quando la riproduzione si ferma troppe volte in poco tempo: per film e serie un avviso
 * che propone di cambiare fonte, per la TV in diretta il passaggio al canale di riserva. Due
 * interruttori separati nelle Impostazioni; la soglia è la stessa: [STALLS] fermate di almeno
 * [MIN_STALL_MS] in [WINDOW_MS].
 */
object RonStallGuard {
    const val STALLS = 3
    const val WINDOW_MS = 120_000L
    const val MIN_STALL_MS = 1_500L
    const val SEEK_GRACE_MS = 8_000L

    private const val PREFS = "ron1n_stall_guard"
    private const val KEY_VOD = "vod_switch"
    private const val KEY_LIVE = "live_switch"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun vodEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_VOD, true)
    fun setVodEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_VOD, on).apply()
    fun liveEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_LIVE, true)
    fun setLiveEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_LIVE, on).apply()

    /** Conta le fermate di un flusso. Una fermata appena dopo un salto (seek) non conta. */
    class Tracker {
        private val stalls = ArrayDeque<Long>()
        private var startedAt: Long? = null
        private var ignoreUntil = 0L

        fun reset() {
            stalls.clear()
            startedAt = null
            ignoreUntil = 0L
        }

        /**
         * Dopo un salto il caricamento è voluto: per qualche secondo non si conta, e la fermata già
         * aperta si scarta. Ogni nuovo salto riparte da capo, così anche una raffica di salti
         * avanti e indietro non conta come fermata.
         */
        fun onSeek(now: Long = SystemClock.elapsedRealtime()) {
            ignoreUntil = maxOf(ignoreUntil, now + SEEK_GRACE_MS)
            startedAt = null
        }

        fun onBufferingStarted(now: Long = SystemClock.elapsedRealtime()) {
            if (now < ignoreUntil) return
            if (startedAt == null) startedAt = now
        }

        /** true quando si è arrivati alla soglia (e si riparte a contare da zero). */
        fun onBufferingEnded(now: Long = SystemClock.elapsedRealtime()): Boolean {
            val start = startedAt ?: return false
            startedAt = null
            if (now - start < MIN_STALL_MS) return false
            stalls.addLast(now)
            while (stalls.isNotEmpty() && now - stalls.first() > WINDOW_MS) stalls.removeFirst()
            if (stalls.size < STALLS) return false
            stalls.clear()
            return true
        }
    }
}
