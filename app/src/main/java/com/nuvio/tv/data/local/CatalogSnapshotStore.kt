package com.nuvio.tv.data.local

import android.content.Context
import android.util.Log
import com.nuvio.tv.data.remote.dto.CatalogResponseDto
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ron1n-tv: the last first page of each add-on catalog, kept on disk so Home can be drawn from it
 * straight away on a cold start, while the add-ons are asked again in the background
 * (stale-while-revalidate). Before this every catalog on Home was downloaded again at each start,
 * and Home showed placeholders until the slowest of the first ones answered.
 *
 * The raw add-on answer is stored, not the finished row, so custom poster patterns and the
 * mapping are applied again when it is read, exactly as for a network answer.
 */
@Singleton
class CatalogSnapshotStore internal constructor(
    private val dir: File,
    moshi: Moshi,
    private val clock: () -> Long
) {
    @Inject
    constructor(@ApplicationContext context: Context, moshi: Moshi) :
        this(File(context.cacheDir, DIR_NAME), moshi, System::currentTimeMillis)

    data class Snapshot(val response: CatalogResponseDto, val ageMs: Long)

    private val adapter = moshi.adapter(CatalogResponseDto::class.java)

    /** The saved answer for [key], or null when there is none or it is older than [MAX_AGE_MS]. */
    suspend fun read(key: String): Snapshot? = withContext(Dispatchers.IO) {
        val file = fileFor(key)
        if (!file.isFile) return@withContext null
        val ageMs = (clock() - file.lastModified()).coerceAtLeast(0L)
        if (ageMs > MAX_AGE_MS) {
            file.delete()
            return@withContext null
        }
        runCatching { adapter.fromJson(file.readText()) }
            .onFailure { Log.w(TAG, "Unreadable catalog snapshot, dropped", it); file.delete() }
            .getOrNull()
            ?.takeIf { it.metas.isNotEmpty() }
            ?.let { Snapshot(it, ageMs) }
    }

    /** Saves [response] for [key]; an empty answer is not saved, so it can't hide a good one. */
    suspend fun write(key: String, response: CatalogResponseDto) = withContext(Dispatchers.IO) {
        if (response.metas.isEmpty()) return@withContext
        runCatching {
            dir.mkdirs()
            val file = fileFor(key)
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeText(adapter.toJson(response))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
            file.setLastModified(clock())
            prune()
        }.onFailure { Log.w(TAG, "Could not save catalog snapshot", it) }
    }

    /** Keeps the [MAX_FILES] most recently saved catalogs. */
    private fun prune() {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        if (files.size <= MAX_FILES) return
        files.sortedByDescending { it.lastModified() }.drop(MAX_FILES).forEach { it.delete() }
    }

    private fun fileFor(key: String): File = File(dir, sha1(key) + ".json")

    private fun sha1(value: String): String =
        MessageDigest.getInstance("SHA-1").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "CatalogSnapshotStore"
        internal const val DIR_NAME = "catalog_snapshots"

        /** A snapshot this recent is shown without asking the add-on again. */
        const val FRESH_MS = 10L * 60L * 1000L

        /** Older than this a snapshot is too stale to show and is thrown away. */
        const val MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L

        /** Home rarely has more; profiles and languages each have their own. */
        const val MAX_FILES = 120

        fun isFresh(ageMs: Long): Boolean = ageMs in 0 until FRESH_MS
    }
}
