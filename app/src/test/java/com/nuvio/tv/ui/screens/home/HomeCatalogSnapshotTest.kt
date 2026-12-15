package com.nuvio.tv.ui.screens.home

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.repository.CachedCatalog
import com.nuvio.tv.domain.repository.CatalogRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** ron1n-tv: Home draws a catalog from its saved copy first and refreshes it in the background. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeCatalogSnapshotTest {

    private val created = mutableListOf<HomeViewModel>()
    private val catalog = CatalogDescriptor(type = ContentType.MOVIE, id = "top", name = "Popular")
    private val addon = Addon(
        id = "cinemeta",
        name = "Cinemeta",
        version = "1.0.0",
        description = null,
        logo = null,
        baseUrl = "https://addon.example",
        catalogs = listOf(catalog),
        types = listOf(ContentType.MOVIE),
        resources = emptyList()
    )

    @Before
    fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        created.forEach { it.viewModelScope.cancel() }
        created.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `a recent saved copy is shown and the add-on is not asked again`() = runBlocking {
        val repository = FakeCatalogRepository(cached = CachedCatalog(row("tt1", "tt2"), ageMs = 60_000L))
        val viewModel = newViewModel(repository)
        viewModel.pendingCatalogLoads = 1

        viewModel.loadCatalogPipeline(addon, catalog, viewModel.catalogLoadGeneration)
        awaitIdle(viewModel)

        assertEquals(listOf("tt1", "tt2"), viewModel.shownIds())
        assertEquals(0, repository.networkCalls.get())
        assertEquals(0, viewModel.pendingCatalogLoads)
    }

    @Test
    fun `an older saved copy is shown at once and then refreshed from the add-on`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val repository = FakeCatalogRepository(
            cached = CachedCatalog(row("tt1", "tt2"), ageMs = 2L * 60L * 60L * 1000L),
            network = row("tt9", "tt3"),
            gate = gate
        )
        val viewModel = newViewModel(repository)
        viewModel.pendingCatalogLoads = 1

        viewModel.loadCatalogPipeline(addon, catalog, viewModel.catalogLoadGeneration)

        // Before the add-on answers, Home already has the saved row and nothing is pending.
        assertEquals(listOf("tt1", "tt2"), viewModel.shownIds())
        assertEquals(0, viewModel.pendingCatalogLoads)

        gate.complete(Unit)
        awaitIdle(viewModel)

        assertEquals(1, repository.networkCalls.get())
        assertEquals(listOf("tt9", "tt3"), viewModel.shownIds())
        assertEquals(0, viewModel.pendingCatalogLoads)
    }

    @Test
    fun `new titles from the add-on are added in front of the saved ones`() = runBlocking {
        val repository = FakeCatalogRepository(
            cached = CachedCatalog(row("tt1", "tt2"), ageMs = 2L * 60L * 60L * 1000L),
            network = row("tt0", "tt1", "tt2")
        )
        val viewModel = newViewModel(repository)
        viewModel.pendingCatalogLoads = 1

        viewModel.loadCatalogPipeline(addon, catalog, viewModel.catalogLoadGeneration)
        awaitIdle(viewModel)

        assertEquals(listOf("tt0", "tt1", "tt2"), viewModel.shownIds())
    }

    @Test
    fun `when the add-on fails the saved copy stays`() = runBlocking {
        val repository = FakeCatalogRepository(
            cached = CachedCatalog(row("tt1"), ageMs = 2L * 60L * 60L * 1000L),
            network = null
        )
        val viewModel = newViewModel(repository)
        viewModel.pendingCatalogLoads = 1

        viewModel.loadCatalogPipeline(addon, catalog, viewModel.catalogLoadGeneration)
        awaitIdle(viewModel)

        assertEquals(1, repository.networkCalls.get())
        assertEquals(listOf("tt1"), viewModel.shownIds())
        assertEquals(0, viewModel.pendingCatalogLoads)
    }

    @Test
    fun `without a saved copy the add-on is asked as before`() = runBlocking {
        val repository = FakeCatalogRepository(cached = null, network = row("tt5"))
        val viewModel = newViewModel(repository)
        viewModel.pendingCatalogLoads = 1

        viewModel.loadCatalogPipeline(addon, catalog, viewModel.catalogLoadGeneration)
        awaitIdle(viewModel)

        assertEquals(1, repository.networkCalls.get())
        assertEquals(listOf("tt5"), viewModel.shownIds())
        assertEquals(0, viewModel.pendingCatalogLoads)
    }

    @Test
    fun `a return to Home does not read the saved copy`() = runBlocking {
        val repository = FakeCatalogRepository(cached = CachedCatalog(row("tt1"), ageMs = 1_000L), network = row("tt7"))
        val viewModel = newViewModel(repository)
        viewModel.pendingCatalogLoads = 1

        viewModel.loadCatalogPipeline(addon, catalog, viewModel.catalogLoadGeneration, isRefresh = true)
        awaitIdle(viewModel)

        assertEquals(0, repository.cacheReads.get())
        assertEquals(1, repository.networkCalls.get())
        assertEquals(listOf("tt7"), viewModel.shownIds())
    }

    @Test
    fun `nothing is shown for a load that was replaced`() = runBlocking {
        val repository = FakeCatalogRepository(cached = CachedCatalog(row("tt1"), ageMs = 1_000L))
        val viewModel = newViewModel(repository)
        val stale = viewModel.catalogLoadGeneration
        viewModel.catalogLoadGeneration += 1

        viewModel.loadCatalogPipeline(addon, catalog, stale)
        awaitIdle(viewModel)

        assertNull(viewModel.readCatalogRow(viewModel.catalogKey(addon.id, catalog.apiType, catalog.id)))
    }

    private fun HomeViewModel.shownIds(): List<String>? =
        readCatalogRow(catalogKey(addon.id, catalog.apiType, catalog.id))?.items?.map { it.id }

    private suspend fun awaitIdle(viewModel: HomeViewModel) {
        withTimeout(5_000L) {
            while (synchronized(viewModel.activeCatalogLoadJobs) { viewModel.activeCatalogLoadJobs.any { it.isActive } }) {
                kotlinx.coroutines.delay(10L)
            }
        }
    }

    private fun row(vararg ids: String) = CatalogRow(
        addonId = addon.id,
        addonName = addon.name,
        addonBaseUrl = addon.baseUrl,
        catalogId = catalog.id,
        catalogName = catalog.name,
        type = ContentType.MOVIE,
        items = ids.map { item(it) }
    )

    private fun item(id: String) = MetaPreview(
        id = id,
        type = ContentType.MOVIE,
        name = "Film $id",
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        imdbRating = null,
        genres = emptyList()
    )

    private class FakeCatalogRepository(
        private val cached: CachedCatalog?,
        private val network: CatalogRow? = null,
        private val gate: CompletableDeferred<Unit>? = null
    ) : CatalogRepository {
        val networkCalls = AtomicInteger()
        val cacheReads = AtomicInteger()

        override fun getCatalog(
            addonBaseUrl: String,
            addonId: String,
            addonName: String,
            catalogId: String,
            catalogName: String,
            type: String,
            skip: Int,
            skipStep: Int,
            extraArgs: Map<String, String>,
            supportsSkip: Boolean,
            posterScreen: com.nuvio.tv.core.poster.CustomPosterScreen
        ): Flow<NetworkResult<CatalogRow>> = flow {
            networkCalls.incrementAndGet()
            emit(NetworkResult.Loading)
            gate?.await()
            emit(network?.let { NetworkResult.Success(it) } ?: NetworkResult.Error("offline"))
        }

        override suspend fun getCachedCatalog(
            addonBaseUrl: String,
            addonId: String,
            addonName: String,
            catalogId: String,
            catalogName: String,
            type: String,
            skipStep: Int,
            supportsSkip: Boolean,
            posterScreen: com.nuvio.tv.core.poster.CustomPosterScreen
        ): CachedCatalog? {
            cacheReads.incrementAndGet()
            return cached
        }
    }

    private fun newViewModel(catalogRepository: CatalogRepository): HomeViewModel {
        val profileManager = mockk<com.nuvio.tv.core.profile.ProfileManager>(relaxed = true) {
            // Never ready, so the init chain parks instead of running the whole home pipeline.
            every { activeProfileReady } returns MutableStateFlow(false)
            every { activeProfileId } returns MutableStateFlow(1)
        }
        val cwEnrichmentCache =
            mockk<com.nuvio.tv.data.local.ContinueWatchingEnrichmentCache>(relaxed = true) {
                every { cacheCleared } returns MutableStateFlow(0)
            }
        val watchProgressRepository =
            mockk<com.nuvio.tv.domain.repository.WatchProgressRepository>(relaxed = true) {
                every { getAllEpisodeProgress(any()) } returns flowOf(emptyMap())
            }
        val viewModel = HomeViewModel(
            episodeShuffleStore = mockk(relaxed = true),
            episodeShuffle = com.nuvio.tv.domain.model.EpisodeShuffle(),
            appContext = mockk(relaxed = true),
            addonRepository = mockk(relaxed = true),
            startupSyncService = mockk(relaxed = true),
            catalogRepository = catalogRepository,
            watchProgressRepository = watchProgressRepository,
            libraryRepository = mockk(relaxed = true),
            metaRepository = mockk(relaxed = true),
            collectionsDataStore = mockk(relaxed = true),
            layoutPreferenceDataStore = mockk(relaxed = true),
            playerSettingsDataStore = mockk(relaxed = true),
            tmdbSettingsDataStore = mockk(relaxed = true),
            mdbListSettingsDataStore = mockk(relaxed = true),
            traktSettingsDataStore = mockk(relaxed = true),
            authSessionNoticeDataStore = mockk(relaxed = true),
            tmdbService = mockk(relaxed = true),
            tmdbMetadataService = mockk(relaxed = true),
            mdbListRepository = mockk(relaxed = true),
            imdbEpisodeRatingsRepository = mockk(relaxed = true),
            trailerService = mockk(relaxed = true),
            watchedSeriesStateHolder = mockk(relaxed = true),
            cwEnrichmentCache = cwEnrichmentCache,
            profileManager = profileManager,
            tvRecommendationManager = mockk(relaxed = true),
            simklSyncRepository = mockk(relaxed = true),
            simklRewatchWriter = mockk(relaxed = true),
            serverCatalog = mockk(relaxed = true),
            calendarRepository = mockk(relaxed = true) {
                every { premieres } returns kotlinx.coroutines.flow.flowOf(emptyList())
                every { premiereRefreshIds } returns kotlinx.coroutines.flow.flowOf(emptySet())
            },
            trailerPlayerPool = mockk(relaxed = true),
            backgroundTrailerController = mockk(relaxed = true),
            homeLiveRows = mockk(relaxed = true) {
                every { shownRows } returns MutableStateFlow(emptyList())
                every { names } returns MutableStateFlow(emptyMap())
                every { emptyRowIds } returns MutableStateFlow(emptySet())
                every { vodRows } returns MutableStateFlow(emptyMap())
            }
        )
        viewModel.startupGracePeriodActive = false
        created += viewModel
        return viewModel
    }
}
