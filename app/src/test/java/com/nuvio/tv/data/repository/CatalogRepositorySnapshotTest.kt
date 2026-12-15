package com.nuvio.tv.data.repository

import android.content.Context
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.CatalogSnapshotStore
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.CatalogResponseDto
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Response

class CatalogRepositorySnapshotTest {
    @get:Rule val folder = TemporaryFolder()

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val requestedUrls = mutableListOf<String>()
    private val api = mockk<AddonApi>()
    private val preferences = mockk<LayoutPreferenceDataStore> {
        every { customPosterUrlPattern } returns flowOf("")
        every { customPosterEnabledScreens } returns flowOf(emptySet())
    }
    // Lazy: the TemporaryFolder rule creates its folder only after the test class is built.
    private val repository by lazy { CatalogRepositoryImpl(
        context = mockk<Context>(relaxed = true),
        api = api,
        layoutPreferenceDataStore = preferences,
        serverCatalog = mockk(relaxed = true),
        snapshots = CatalogSnapshotStore(folder.root, moshi) { System.currentTimeMillis() }
    ) }

    private fun answer(json: String) {
        val response = moshi.adapter(CatalogResponseDto::class.java).fromJson(json)!!
        coEvery { api.getCatalog(capture(requestedUrls)) } returns Response.success(response)
    }

    private suspend fun fetch(skip: Int = 0, extraArgs: Map<String, String> = emptyMap()) = repository.getCatalog(
        addonBaseUrl = "https://addon.example",
        addonId = "cinemeta",
        addonName = "Cinemeta",
        catalogId = "top",
        catalogName = "Popolari",
        type = "movie",
        skip = skip,
        skipStep = 100,
        extraArgs = extraArgs,
        supportsSkip = true
    ).last()

    private suspend fun cached() = repository.getCachedCatalog(
        addonBaseUrl = "https://addon.example",
        addonId = "cinemeta",
        addonName = "Cinemeta",
        catalogId = "top",
        catalogName = "Popolari",
        type = "movie",
        skipStep = 100,
        supportsSkip = true
    )

    @Test
    fun `no copy before the first download`() = runTest {
        assertNull(cached())
    }

    @Test
    fun `the first page is saved and read back as the same row`() = runTest {
        answer("""{"metas":[{"id":"tt1","type":"movie","name":"Uno"},{"id":"tt2","type":"movie","name":"Due"}]}""")
        val fresh = (fetch() as NetworkResult.Success).data

        val copy = cached()!!.row

        assertEquals(fresh.items.map { it.id }, copy.items.map { it.id })
        assertEquals(fresh.nextSkip, copy.nextSkip)
        assertEquals(fresh.hasMore, copy.hasMore)
        assertEquals("Popolari", copy.catalogName)
        assertEquals("cinemeta", copy.addonId)
    }

    @Test
    fun `later pages and filtered pages are not saved`() = runTest {
        answer("""{"metas":[{"id":"tt5","type":"movie","name":"Cinque"}]}""")
        fetch(skip = 100)
        fetch(extraArgs = mapOf("genre" to "Drama"))

        assertNull(cached())
        assertEquals(2, requestedUrls.size)
    }

    @Test
    fun `a newer download replaces the saved copy`() = runTest {
        answer("""{"metas":[{"id":"tt1","type":"movie","name":"Uno"}]}""")
        fetch()
        answer("""{"metas":[{"id":"tt9","type":"movie","name":"Nove"},{"id":"tt1","type":"movie","name":"Uno"}]}""")
        fetch()

        assertEquals(listOf("tt9", "tt1"), cached()!!.row.items.map { it.id })
    }
}
