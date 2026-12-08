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
)

@Serializable
internal data class CatalogResponse(val metas: List<MetaPreview> = emptyList())
