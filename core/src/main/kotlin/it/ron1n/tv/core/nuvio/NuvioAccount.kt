package it.ron1n.tv.core.nuvio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Dove la TV tiene la sessione (sull'app: SharedPreferences). */
interface SessionStore {
    fun load(): NuvioSession?
    fun save(session: NuvioSession?)
}

class InMemorySessionStore(private var session: NuvioSession? = null) : SessionStore {
    override fun load() = session
    override fun save(session: NuvioSession?) {
        this.session = session
    }
}

/** L'account Nuvio della TV: un solo profilo, una sola sessione. */
class NuvioAccount(
    private val client: NuvioClient,
    private val store: SessionStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val _session = MutableStateFlow(store.load())
    val session: StateFlow<NuvioSession?> = _session.asStateFlow()
    private val refreshMutex = Mutex()

    fun signIn(session: NuvioSession) {
        store.save(session)
        _session.value = session
    }

    fun signOut() {
        store.save(null)
        _session.value = null
    }

    /** Un token valido, rinnovato se scaduto; null se non c'è un account. */
    suspend fun accessToken(forceRefresh: Boolean = false): String? = refreshMutex.withLock {
        val current = _session.value ?: return@withLock null
        if (!forceRefresh && !current.isExpired(nowMs())) return@withLock current.accessToken
        val renewed = try {
            NuvioSession.from(client.refresh(current.refreshToken), nowMs(), previous = current)
        } catch (error: NuvioApiException) {
            // Refresh token rifiutato: la sessione non vale più.
            if (error.statusCode in 400..403) signOut()
            throw error
        }
        signIn(renewed)
        renewed.accessToken
    }

    /** Esegue [block] col token; se il server lo dà per scaduto, rinnova e riprova una volta. */
    suspend fun <T> withToken(block: suspend (String) -> T): T? {
        val token = accessToken() ?: return null
        return try {
            block(token)
        } catch (error: NuvioApiException) {
            if (!error.isJwtExpired) throw error
            val renewed = accessToken(forceRefresh = true) ?: return null
            block(renewed)
        }
    }
}
