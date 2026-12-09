package it.ron1n.tv.core.addons

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Il protocollo degli addon in stile Stremio: manifest e cataloghi.

@Serializable
data class AddonManifest(
    val id: String,
    val name: String,
    val catalogs: List<AddonCatalog> = emptyList(),
    val resources: List<kotlinx.serialization.json.JsonElement> = emptyList(),
    val types: List<String> = emptyList(),
    val idPrefixes: List<String>? = null,
) {
    /** Offre la risorsa (es. "stream", "subtitles") per quel tipo e quell'id? Come lo decide Stremio. */
    fun serves(resource: String, type: String, id: String): Boolean = resources.any { r ->
        when (r) {
            is kotlinx.serialization.json.JsonPrimitive -> r.content == resource &&
                (types.isEmpty() || type in types) && prefixOk(idPrefixes, id)
            is kotlinx.serialization.json.JsonObject -> {
                val name = (r["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                val rTypes = (r["types"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                val rPrefixes = (r["idPrefixes"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                name == resource && (rTypes ?: types).let { it.isEmpty() || type in it } && prefixOk(rPrefixes ?: idPrefixes, id)
            }
            else -> false
        }
    }

    private fun prefixOk(prefixes: List<String>?, id: String) = prefixes.isNullOrEmpty() || prefixes.any { id.startsWith(it) }
}

@Serializable
data class AddonCatalog(
    val type: String,
    val id: String,
    val name: String? = null,
    val extra: List<CatalogExtra> = emptyList(),
    /** Forma vecchia del manifest: nomi degli extra obbligatori. */
    val extraRequired: List<String> = emptyList(),
) {
    /** Un catalogo da Home si apre senza parametri: niente ricerca né genere obbligatorio. */
    val opensWithoutExtras: Boolean
        get() = extraRequired.isEmpty() && extra.none { it.isRequired }

    /** Accetta una ricerca testuale e nient'altro di obbligatorio. */
    val isSearchable: Boolean
        get() = (extra.any { it.name == "search" } || "search" in extraRequired) &&
            extra.none { it.isRequired && it.name != "search" } && extraRequired.all { it == "search" }
}

@Serializable
data class CatalogExtra(
    val name: String,
    val isRequired: Boolean = false,
)

@Serializable
data class MetaPreview(
    val id: String,
    val type: String,
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val posterShape: String? = null,
    val releaseInfo: String? = null,
    @SerialName("imdbRating") val imdbRating: String? = null,
    /** Riga sotto il titolo, per le righe personali (es. "S2 E5"). Non arriva dagli addon. */
    val subtitle: String? = null,
    /** Avanzamento 0..1 per Continua a guardare. Non arriva dagli addon. */
    val progress: Float? = null,
    val logo: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val runtime: String? = null,
    /** Per Continua a guardare: episodio e punto da cui riprendere. */
    val season: Int? = null,
    val episode: Int? = null,
    val resumeMs: Long? = null,
    val remainingMs: Long? = null,
    val episodeTitle: String? = null,
)

@Serializable
data class MetaDetail(
    val id: String,
    val type: String,
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val runtime: String? = null,
    val genres: List<String> = emptyList(),
    val imdbRating: String? = null,
    val videos: List<MetaVideo> = emptyList(),
    val cast: List<String> = emptyList(),
    val director: List<String> = emptyList(),
    val writer: List<String> = emptyList(),
    val country: String? = null,
    val language: String? = null,
    val released: String? = null,
    val status: String? = null,
    val trailers: List<MetaTrailer> = emptyList(),
    @SerialName("app_extras") val appExtras: MetaExtras? = null,
    @SerialName("moviedb_id") val tmdbId: Long? = null,
) {
    /** Le stagioni vere (lo 0 sono gli speciali, in fondo). */
    val seasons: List<Int> get() = videos.mapNotNull { it.season }.distinct().sortedWith(compareBy({ it == 0 }, { it }))
}

@Serializable
data class MetaVideo(
    val id: String = "",
    val title: String? = null,
    val name: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val released: String? = null,
    val thumbnail: String? = null,
    val overview: String? = null,
    val description: String? = null,
)

@Serializable
internal data class MetaResponse(val meta: MetaDetail? = null)

@Serializable
internal data class CatalogResponse(val metas: List<MetaPreview> = emptyList())

@Serializable
data class MetaTrailer(val source: String = "", val type: String? = null)

@Serializable
data class MetaExtras(val cast: List<CastMember> = emptyList())

@Serializable
data class CastMember(val name: String = "", val character: String? = null, val photo: String? = null)
