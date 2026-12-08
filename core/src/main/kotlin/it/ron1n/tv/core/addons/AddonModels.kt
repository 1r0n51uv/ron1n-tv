package it.ron1n.tv.core.addons

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Il protocollo degli addon in stile Stremio: manifest e cataloghi.

@Serializable
data class AddonManifest(
    val id: String,
    val name: String,
    val catalogs: List<AddonCatalog> = emptyList(),
)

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
