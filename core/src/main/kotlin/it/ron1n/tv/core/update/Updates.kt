package it.ron1n.tv.core.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** Il repository delle release, in un punto solo. Pubblico: niente token, come Nuvio. */
const val UPDATE_REPO = "1r0n51uv/ron1n-tv"

data class Release(val version: String, val notes: String, val apkUrl: String, val apkName: String)

/** Aggiornamenti dalle release GitHub: l'ultima release con un APK allegato, se più nuova di questa. */
class UpdateChecker(
    private val repo: String = UPDATE_REPO,
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build(),
    private val api: String = "https://api.github.com",
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$api/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json").header("User-Agent", "ron1n-tv").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val dto = json.decodeFromString<ReleaseDto>(r.body?.string().orEmpty())
            val apk = dto.assets.firstOrNull { it.name.endsWith(".apk") } ?: return@use null
            Release(dto.tagName.removePrefix("v"), dto.body.orEmpty(), apk.url, apk.name)
        }
    }

    suspend fun newerThan(current: String): Release? = latest()?.takeIf { isNewer(it.version, current) }

    suspend fun download(release: Release, into: File): File = withContext(Dispatchers.IO) {
        into.parentFile?.mkdirs()
        http.newCall(Request.Builder().url(release.apkUrl).header("User-Agent", "ron1n-tv").build()).execute().use { r ->
            check(r.isSuccessful) { "Download non riuscito (${r.code})" }
            into.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
        }
        into
    }
}

/** "0.10.0" è più nuovo di "0.9.3"; si confrontano i numeri, non le stringhe. */
fun isNewer(candidate: String, current: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
    val a = parts(candidate)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

@Serializable
private data class AssetDto(val name: String, @SerialName("browser_download_url") val url: String)

@Serializable
private data class ReleaseDto(@SerialName("tag_name") val tagName: String, val body: String? = null, val assets: List<AssetDto> = emptyList())
