package com.nuvio.tv.data.local

import com.nuvio.tv.data.remote.dto.CatalogResponseDto
import com.nuvio.tv.data.remote.dto.MetaPreviewDto
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CatalogSnapshotStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private var now = 1_000_000_000_000L
    private fun store() = CatalogSnapshotStore(folder.root, moshi) { now }
    private fun answer(vararg ids: String) =
        CatalogResponseDto(ids.map { MetaPreviewDto(id = it, type = "movie", name = "Film $it") })

    @Test
    fun `a saved answer is read back with its age`() = runTest {
        val store = store()
        store.write("https://addon/catalog/movie/top.json|it", answer("tt1", "tt2"))
        now += 60_000L

        val snapshot = store.read("https://addon/catalog/movie/top.json|it")!!

        assertEquals(listOf("tt1", "tt2"), snapshot.response.metas.map { it?.id })
        assertTrue(snapshot.ageMs >= 0L)
    }

    @Test
    fun `nothing saved means nothing read`() = runTest {
        assertNull(store().read("https://addon/catalog/movie/none.json"))
    }

    @Test
    fun `each key keeps its own copy`() = runTest {
        val store = store()
        store.write("a|it", answer("tt1"))
        store.write("a|en", answer("tt9"))

        assertEquals("tt1", store.read("a|it")!!.response.metas.single()?.id)
        assertEquals("tt9", store.read("a|en")!!.response.metas.single()?.id)
    }

    @Test
    fun `an empty answer never replaces a good one`() = runTest {
        val store = store()
        store.write("k", answer("tt1"))
        store.write("k", CatalogResponseDto(emptyList()))

        assertEquals("tt1", store.read("k")!!.response.metas.single()?.id)
    }

    @Test
    fun `a copy older than the limit is dropped`() = runTest {
        val store = store()
        store.write("k", answer("tt1"))
        folder.root.listFiles()!!.forEach { it.setLastModified(now - CatalogSnapshotStore.MAX_AGE_MS - 60_000L) }

        assertNull(store.read("k"))
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test
    fun `an unreadable copy is dropped`() = runTest {
        val store = store()
        store.write("k", answer("tt1"))
        folder.root.listFiles()!!.single().writeText("{not json")

        assertNull(store.read("k"))
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test
    fun `only the most recent copies are kept`() = runTest {
        val store = store()
        repeat(CatalogSnapshotStore.MAX_FILES + 5) { index ->
            now += 1_000L
            store.write("k$index", answer("tt$index"))
        }

        assertEquals(CatalogSnapshotStore.MAX_FILES, folder.root.listFiles()!!.count { it.name.endsWith(".json") })
        assertNull(store.read("k0"))
        assertEquals("tt${CatalogSnapshotStore.MAX_FILES + 4}", store.read("k${CatalogSnapshotStore.MAX_FILES + 4}")!!.response.metas.single()?.id)
    }

    @Test
    fun `fresh only for the first minutes`() {
        assertTrue(CatalogSnapshotStore.isFresh(0L))
        assertTrue(CatalogSnapshotStore.isFresh(CatalogSnapshotStore.FRESH_MS - 1))
        assertFalse(CatalogSnapshotStore.isFresh(CatalogSnapshotStore.FRESH_MS))
        assertFalse(CatalogSnapshotStore.isFresh(-1L))
    }
}
