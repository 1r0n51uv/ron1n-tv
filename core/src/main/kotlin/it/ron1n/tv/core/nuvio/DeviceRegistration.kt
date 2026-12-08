package it.ron1n.tv.core.nuvio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val CLIENT_NAME = "Nuvio TV"
private const val REGISTRATION_INTERVAL_MS = 15 * 60 * 1000L
private const val MAX_DEVICE_NAME_LENGTH = 160

data class DeviceClientMetadata(
    val deviceName: String,
    val platform: String,
)

/**
 * Registra la TV tra i dispositivi dell'account Nuvio (RPC register_current_device),
 * al massimo ogni 15 minuti, sempre subito dopo il login. Da ron1n-nuvio: DeviceSessionRegistration.kt.
 */
class DeviceRegistration(
    private val account: NuvioAccount,
    private val client: NuvioClient,
    private val installationId: () -> String,
    private val clientVersion: String,
    private val metadata: () -> DeviceClientMetadata,
    private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val mutex = Mutex()
    private var lastRegistrationAtMs: Long? = null

    /** true se la TV risulta registrata (ora o di recente). */
    suspend fun registerIfSignedIn(force: Boolean = false): Boolean = mutex.withLock {
        if (account.session.value == null) {
            lastRegistrationAtMs = null
            return@withLock false
        }
        val now = elapsedMs()
        val last = lastRegistrationAtMs
        if (!force && last != null && now - last < REGISTRATION_INTERVAL_MS) return@withLock true

        val params = buildDeviceRegistrationParams(installationId(), clientVersion, metadata())
        try {
            account.withToken { token -> client.registerDevice(token, params) } ?: return@withLock false
            lastRegistrationAtMs = elapsedMs()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            false
        }
    }
}

fun buildDeviceRegistrationParams(
    installationId: String,
    clientVersion: String,
    metadata: DeviceClientMetadata,
): JsonObject = buildJsonObject {
    put("p_installation_id", installationId)
    put("p_client_name", CLIENT_NAME)
    put("p_client_version", clientVersion)
    put("p_platform", metadata.platform)
    put("p_device_name", metadata.deviceName)
}

fun deviceClientMetadata(
    configuredName: String?,
    manufacturer: String,
    model: String,
    osRelease: String,
    sdkInt: Int,
): DeviceClientMetadata {
    val name = selectDeviceName(configuredName, manufacturer, model, fallback = "Android TV")
        .take(MAX_DEVICE_NAME_LENGTH)
    val os = osRelease.trim().ifBlank { sdkInt.toString() }
    return DeviceClientMetadata(deviceName = name, platform = "Android TV $os")
}

fun selectDeviceName(configuredName: String?, manufacturer: String, model: String, fallback: String): String =
    configuredName?.trim()?.takeIf(String::isNotBlank) ?: formatDeviceName(manufacturer, model, fallback)

fun formatDeviceName(manufacturer: String, model: String, fallback: String): String {
    val m = manufacturer.trim()
    val mod = model.trim()
    return when {
        mod.isBlank() -> fallback
        m.isBlank() -> mod
        mod.startsWith(m, ignoreCase = true) -> mod
        else -> "$m $mod"
    }
}

private const val INSTALLATION_ID_PREFIX = "nuvio-tv-"
private const val INSTALLATION_ID_LENGTH = 32
private const val INSTALLATION_ID_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"

/** Un id di installazione nuovo, nel formato di Nuvio TV. */
fun generateInstallationId(random: kotlin.random.Random = kotlin.random.Random.Default): String =
    INSTALLATION_ID_PREFIX + buildString(INSTALLATION_ID_LENGTH) {
        repeat(INSTALLATION_ID_LENGTH) { append(INSTALLATION_ID_ALPHABET[random.nextInt(INSTALLATION_ID_ALPHABET.length)]) }
    }

fun isValidInstallationId(value: String?): Boolean =
    value != null && value.length in 16..96 && value.all { it.isLetterOrDigit() || it == '-' || it == '_' }
