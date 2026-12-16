package com.nuvio.tv

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.domain.model.StreamBehaviorHints

/**
 * ron1n-tv: ogni fonte mostra risoluzione e dimensione. Gli addon torrent e On Demand le danno già;
 * per le altre si leggono dal testo del nome e della descrizione («1080p», «2.4 GB»).
 */
object RonStreamQuality {
    private val RESOLUTION = Regex("(?i)(?<![\\p{L}\\p{N}])(4k|2160p|1440p|1080p|720p|576p|480p)(?![\\p{L}\\p{N}])")
    private val SIZE = Regex("(?i)(?<![\\p{L}\\p{N}.])(\\d{1,4}(?:[.,]\\d{1,2})?)\\s?(TB|GB|GiB|MB|MiB)(?![\\p{L}\\p{N}])")

    fun resolutionLabel(text: String): String? {
        val raw = RESOLUTION.find(text)?.groupValues?.get(1)?.lowercase() ?: return null
        return if (raw == "4k" || raw == "2160p") "4K" else raw
    }

    fun sizeBytes(text: String): Long? {
        val m = SIZE.find(text) ?: return null
        val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val unit = when (m.groupValues[2].lowercase()) {
            "tb" -> 1L shl 40
            "gb", "gib" -> 1L shl 30
            else -> 1L shl 20
        }
        return (value * unit).toLong().takeIf { it > 0 }
    }

    fun withQuality(stream: Stream): Stream {
        val text = listOfNotNull(stream.name, stream.title, stream.description).joinToString("\n")
        if (text.isBlank()) return stream

        val hasResolutionBadge = stream.badges.any { resolutionLabel(it.name) != null }
        val resolution = if (hasResolutionBadge) null else resolutionLabel(text)
        val sizeMissing = stream.behaviorHints?.videoSize == null
        val size = if (sizeMissing) sizeBytes(text) else null
        if (resolution == null && size == null) return stream

        var result = stream
        if (resolution != null) {
            val badge = StreamBadge(
                name = resolution,
                tagColor = "#1F2328",
                tagStyle = StreamBadge.STYLE_LABEL,
                textColor = "#FFFFFF"
            )
            result = result.copy(badges = listOf(badge) + result.badges)
        }
        if (size != null) {
            val hints = result.behaviorHints?.copy(videoSize = size)
                ?: StreamBehaviorHints(notWebReady = null, bingeGroup = null, countryWhitelist = null, proxyHeaders = null, videoSize = size)
            result = result.copy(behaviorHints = hints)
        }
        return result
    }
}
