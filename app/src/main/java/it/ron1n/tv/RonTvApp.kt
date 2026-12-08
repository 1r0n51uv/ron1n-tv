package it.ron1n.tv

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import it.ron1n.tv.core.nuvio.DeviceRegistration
import it.ron1n.tv.core.nuvio.NuvioAccount
import it.ron1n.tv.core.nuvio.NuvioClient
import it.ron1n.tv.core.nuvio.NuvioConfig
import it.ron1n.tv.core.nuvio.NuvioSession
import it.ron1n.tv.core.nuvio.QrLogin
import it.ron1n.tv.core.nuvio.SessionStore
import it.ron1n.tv.core.nuvio.deviceClientMetadata
import it.ron1n.tv.core.nuvio.generateInstallationId
import it.ron1n.tv.core.nuvio.isValidInstallationId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** Le poche dipendenze dell'app, create a mano: niente Hilt. */
class RonTvApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

class AppGraph(context: Context) {
    private val prefs = context.getSharedPreferences("ron1n_tv", Context.MODE_PRIVATE)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val config = NuvioConfig(
        supabaseUrl = BuildConfig.NUVIO_SUPABASE_URL,
        anonKey = BuildConfig.NUVIO_SUPABASE_ANON_KEY,
        deviceLoginWebBaseUrl = BuildConfig.NUVIO_DEVICE_LOGIN_WEB_BASE_URL,
        tvLoginWebBaseUrl = BuildConfig.NUVIO_TV_LOGIN_WEB_BASE_URL,
    )
    val client = NuvioClient(config)
    val account = NuvioAccount(client, PrefsSessionStore(prefs))
    val qrLogin = QrLogin(client)

    private val metadata = deviceClientMetadata(
        configuredName = runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull(),
        manufacturer = Build.MANUFACTURER.orEmpty(),
        model = Build.MODEL.orEmpty(),
        osRelease = Build.VERSION.RELEASE.orEmpty(),
        sdkInt = Build.VERSION.SDK_INT,
    )
    val deviceName: String = metadata.deviceName

    val registration = DeviceRegistration(
        account = account,
        client = client,
        installationId = ::installationId,
        clientVersion = BuildConfig.VERSION_NAME,
        metadata = { metadata },
    )

    /** Registra la TV quando l'app torna in primo piano (al massimo ogni 15 minuti). */
    fun registerInForeground(force: Boolean = false) {
        if (!config.isConfigured) return
        scope.launch { registration.registerIfSignedIn(force) }
    }

    private fun installationId(): String {
        prefs.getString(KEY_INSTALLATION_ID, null)?.takeIf(::isValidInstallationId)?.let { return it }
        return generateInstallationId().also { prefs.edit().putString(KEY_INSTALLATION_ID, it).apply() }
    }

    private companion object {
        const val KEY_INSTALLATION_ID = "installation_id"
    }
}

/** La sessione Nuvio in SharedPreferences dell'app (sandbox privata, un solo profilo). */
private class PrefsSessionStore(private val prefs: android.content.SharedPreferences) : SessionStore {
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): NuvioSession? =
        prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString<NuvioSession>(it) }.getOrNull() }

    override fun save(session: NuvioSession?) {
        prefs.edit().apply {
            if (session == null) remove(KEY) else putString(KEY, json.encodeToString(NuvioSession.serializer(), session))
        }.apply()
    }

    private companion object {
        const val KEY = "nuvio_session"
    }
}

val Context.graph: AppGraph get() = (applicationContext as RonTvApp).graph
