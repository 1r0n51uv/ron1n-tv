package it.ron1n.tv.core.addons

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Una riga della Home presa dal catalogo di un addon. */
data class CatalogRow(
    val key: String,
    val title: String,
    val addonName: String,
    val items: List<MetaPreview>,
    /** Card orizzontali (Continua a guardare), come in Nuvio. */
    val wide: Boolean = false,
)

/** Un catalogo da mostrare in Home, prima di scaricarne i titoli. */
data class HomeCatalog(
    val addonUrl: String,
    val addonName: String,
    val catalog: AddonCatalog,
) {
    val key: String get() = "${addonBaseUrl(addonUrl)}|${catalog.type}|${catalog.id}"
}

/**
 * Le righe dei cataloghi per la Home, come in Nuvio: gli addon nell'ordine dell'account e, per ognuno,
 * i cataloghi nell'ordine del manifest. Si saltano i cataloghi che chiedono parametri (ricerca, genere
 * obbligatorio) e le righe vuote; un addon che non risponde non ferma gli altri.
 */
class HomeCatalogs(
    private val client: AddonClient,
    private val maxParallel: Int = 4,
    private val maxItemsPerRow: Int = 30,
) {
    suspend fun catalogs(addonUrls: List<String>): List<HomeCatalog> = coroutineScope {
        val gate = Semaphore(maxParallel)
        addonUrls.distinctBy(::addonBaseUrl).map { url ->
            async {
                gate.withPermit {
                    val manifest = safely { client.manifest(url) } ?: return@withPermit emptyList()
                    manifest.catalogs
                        .filter { it.opensWithoutExtras }
                        .map { HomeCatalog(url, manifest.name, it) }
                }
            }
        }.awaitAll().flatten()
    }

    /** I cataloghi di ricerca degli addon, nell'ordine degli addon. */
    suspend fun searchCatalogs(addonUrls: List<String>): List<HomeCatalog> = coroutineScope {
        val gate = Semaphore(maxParallel)
        addonUrls.distinctBy(::addonBaseUrl).map { url ->
            async {
                gate.withPermit {
                    val manifest = safely { client.manifest(url) } ?: return@withPermit emptyList()
                    manifest.catalogs.filter { it.isSearchable }.map { HomeCatalog(url, manifest.name, it) }
                }
            }
        }.awaitAll().flatten()
    }

    /** I risultati della ricerca, una riga per catalogo (Film, Serie, ...); righe vuote escluse. */
    suspend fun search(catalogs: List<HomeCatalog>, query: String): List<CatalogRow> = coroutineScope {
        if (query.isBlank()) return@coroutineScope emptyList()
        val gate = Semaphore(maxParallel)
        catalogs.map { home ->
            async {
                gate.withPermit {
                    val items = safely { client.search(home.addonUrl, home.catalog.type, home.catalog.id, query) }
                        ?.filter { it.name.isNotBlank() }?.distinctBy { it.id }?.take(maxItemsPerRow).orEmpty()
                    if (items.isEmpty()) null
                    else CatalogRow(home.key + "|q", searchTitle(home), home.addonName, items)
                }
            }
        }.awaitAll().filterNotNull()
    }

    private fun searchTitle(home: HomeCatalog): String {
        val kind = when (home.catalog.type.lowercase()) {
            "movie" -> "Film"
            "series" -> "Serie"
            else -> home.catalog.type.replaceFirstChar { it.uppercase() }
        }
        return "$kind · ${home.addonName}"
    }

    suspend fun rows(catalogs: List<HomeCatalog>): List<CatalogRow> = coroutineScope {
        val gate = Semaphore(maxParallel)
        catalogs.map { home ->
            async {
                gate.withPermit {
                    val items = safely { client.catalog(home.addonUrl, home.catalog.type, home.catalog.id) }
                        ?.filter { it.name.isNotBlank() }
                        ?.distinctBy { it.id }
                        ?.take(maxItemsPerRow)
                        .orEmpty()
                    if (items.isEmpty()) null
                    else CatalogRow(home.key, rowTitle(home.catalog), home.addonName, items)
                }
            }
        }.awaitAll().filterNotNull()
    }

    private suspend fun <T> safely(block: suspend () -> T): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        null
    }
}

/** Il titolo della riga in italiano: i nomi noti di Cinemeta tradotti, gli altri come li dà l'addon. */
fun rowTitle(catalog: AddonCatalog): String {
    val kind = when (catalog.type.lowercase()) {
        "movie" -> "Film"
        "series" -> "Serie"
        "tv", "channel" -> "Canali"
        else -> catalog.type.replaceFirstChar { it.uppercase() }
    }
    val name = catalog.name?.trim().orEmpty()
    val known = when (name.lowercase()) {
        "popular" -> "popolari"
        "featured" -> "più votati"
        "new" -> "novità"
        "top" -> "popolari"
        else -> null
    }
    return when {
        known != null -> "$kind $known"
        name.isBlank() -> kind
        else -> "$name · $kind"
    }
}
