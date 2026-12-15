package com.nuvio.tv

import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log

/**
 * ron1n-tv: how long each step of a cold start takes, in logcat under the tag "RonStart"
 * (`adb logcat -s RonStart`), and as named sections in a system trace. Times are from the
 * moment Android started the process.
 */
object RonStart {
    private val seen = java.util.Collections.synchronizedSet(HashSet<String>())
    private val counts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun at(): Long = SystemClock.uptimeMillis() - Process.getStartUptimeMillis()

    inline fun <T> step(name: String, block: () -> T): T {
        Trace.beginSection(name.take(120))
        val start = SystemClock.uptimeMillis()
        try {
            return block()
        } finally {
            Trace.endSection()
            Log.i("RonStart", "STEP $name dur=${SystemClock.uptimeMillis() - start}ms end=${at()} thread=${Thread.currentThread().name}")
        }
    }

    fun mark(name: String) {
        Log.i("RonStart", "MARK $name at=${at()} thread=${Thread.currentThread().name}")
    }

    /** Logged only the first time in this process. */
    fun once(name: String) {
        if (seen.add(name)) mark(name)
    }

    /** Numbered; from the second time on it also logs who asked, to find repeated work. */
    fun repeated(name: String) {
        val n = counts.merge(name, 1, Int::plus) ?: 1
        if (n == 1) mark("$name #1")
        else Log.i("RonStart", "MARK $name #$n at=${at()} thread=${Thread.currentThread().name}", Throwable("chi l'ha chiesto"))
    }
}
