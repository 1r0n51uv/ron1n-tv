package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists the last-used binge group per content ID (series).
 * When a user watches an episode with a stream that has a bingeGroup,
 * we store it so that subsequent episode plays (from Continue Watching,
 * Details, or Next Episode) can automatically prefer the same source group.
 *
 * Stored locally only - not synced to remote.
 */
@Singleton
class BingeGroupCacheDataStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    companion object {
        private const val FEATURE = "binge_group_cache"
    }

    private fun store(profileId: Int = profileManager.activeProfileId.value) =
        factory.get(profileId, FEATURE)

    private fun prefKey(contentId: String) = stringPreferencesKey("bg_$contentId")
    private fun filenamePrefKey(contentId: String) = stringPreferencesKey("bg_fn_$contentId")
    private fun infoHashPrefKey(contentId: String) = stringPreferencesKey("bg_ih_$contentId")
    // ron1n-tv: la fonte (addon o plugin, come si chiama tra le fonti) fissata per il titolo e l'ultima usata.
    private fun pinnedSourceKey(contentId: String) = stringPreferencesKey("ron_pin_$contentId")
    private fun lastSourceKey(contentId: String) = stringPreferencesKey("ron_last_$contentId")

    suspend fun save(contentId: String, bingeGroup: String) {
        store().edit { prefs ->
            prefs[prefKey(contentId)] = bingeGroup
        }
    }

    suspend fun replace(
        contentId: String,
        bingeGroup: String?,
        filename: String? = null,
        infoHash: String? = null,
        sourceName: String? = null
    ) {
        store().edit { prefs ->
            sourceName?.trim()?.takeIf { it.isNotEmpty() }?.let { prefs[lastSourceKey(contentId)] = it }
            val value = bingeGroup?.takeIf { it.isNotBlank() }
            if (value == null) {
                prefs.remove(prefKey(contentId))
            } else {
                prefs[prefKey(contentId)] = value
            }
            val fn = filename?.takeIf { it.isNotBlank() }
            if (fn == null) {
                prefs.remove(filenamePrefKey(contentId))
            } else {
                prefs[filenamePrefKey(contentId)] = fn
            }
            val ih = infoHash?.takeIf { it.isNotBlank() }
            if (ih == null) {
                prefs.remove(infoHashPrefKey(contentId))
            } else {
                prefs[infoHashPrefKey(contentId)] = ih
            }
        }
    }

    suspend fun get(contentId: String): String? {
        return store().data.first()[prefKey(contentId)]
    }

    suspend fun getFilename(contentId: String): String? {
        return store().data.first()[filenamePrefKey(contentId)]
    }

    suspend fun getInfoHash(contentId: String): String? {
        return store().data.first()[infoHashPrefKey(contentId)]
    }

    suspend fun remove(contentId: String) {
        store().edit { prefs ->
            prefs.remove(prefKey(contentId))
        }
    }

    /** ron1n-tv: fonte fissata dall'utente per il titolo (pressione lunga), o null = automatica. */
    suspend fun getPinnedSource(contentId: String): String? =
        store().data.first()[pinnedSourceKey(contentId)]?.takeIf { it.isNotBlank() }

    suspend fun setPinnedSource(contentId: String, sourceName: String?) {
        store().edit { prefs ->
            val value = sourceName?.trim()?.takeIf { it.isNotEmpty() }
            if (value == null) prefs.remove(pinnedSourceKey(contentId)) else prefs[pinnedSourceKey(contentId)] = value
        }
    }

    /** ron1n-tv: l'ultima fonte da cui si è guardato il titolo. */
    suspend fun getLastSource(contentId: String): String? =
        store().data.first()[lastSourceKey(contentId)]?.takeIf { it.isNotBlank() }

    /** ron1n-tv: la fonte da preferire per il titolo: quella fissata, se no l'ultima usata. */
    suspend fun preferredSource(contentId: String): RonPreferredSource? {
        val prefs = store().data.first()
        prefs[pinnedSourceKey(contentId)]?.takeIf { it.isNotBlank() }?.let { return RonPreferredSource(it, pinned = true) }
        return prefs[lastSourceKey(contentId)]?.takeIf { it.isNotBlank() }?.let { RonPreferredSource(it, pinned = false) }
    }
}

/** ron1n-tv: una fonte da preferire, fissata dall'utente o solo l'ultima usata. */
data class RonPreferredSource(val name: String, val pinned: Boolean)
