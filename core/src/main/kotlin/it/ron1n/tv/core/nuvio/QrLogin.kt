package it.ron1n.tv.core.nuvio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.security.SecureRandom
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Base64

sealed interface QrLoginState {
    data object Starting : QrLoginState

    /** Il QR è pronto: il telefono apre [url] e approva. */
    data class Waiting(
        val url: String,
        val userCode: String,
        val expiresAtMs: Long?,
    ) : QrLoginState

    data class SignedIn(val session: NuvioSession) : QrLoginState

    /** Il QR è scaduto: se ne chiede uno nuovo. */
    data object Expired : QrLoginState

    /** Il login è stato annullato o usato su un altro dispositivo. */
    data class Ended(val status: String) : QrLoginState

    data class Failed(val message: String) : QrLoginState
}

/**
 * Il login all'account Nuvio col QR, come in ron1n-nuvio (AccountViewModel):
 * avvio, attesa a intervalli dettati dal server, scambio del codice per i token.
 */
class QrLogin(
    private val client: NuvioClient,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val newNonce: () -> String = ::generateDeviceNonce,
) {
    fun run(deviceName: String?): Flow<QrLoginState> = flow {
        emit(QrLoginState.Starting)
        try {
            val nonce = newNonce()
            val start = client.startDeviceLogin(nonce, deviceName)
            val expiresAtMs = parseTimestampMs(start.expiresAt)
            emit(QrLoginState.Waiting(start.verificationUriComplete, start.userCode, expiresAtMs))

            var intervalS = start.pollIntervalSeconds.coerceAtLeast(MIN_POLL_INTERVAL_S)
            while (true) {
                delay(intervalS * 1000L)
                if (expiresAtMs != null && nowMs() >= expiresAtMs) {
                    emit(QrLoginState.Expired)
                    return@flow
                }
                val poll = client.pollLogin(start.deviceCode, nonce)
                intervalS = (poll.pollIntervalSeconds ?: intervalS).coerceAtLeast(MIN_POLL_INTERVAL_S)
                when (val status = poll.status.lowercase()) {
                    "approved" -> {
                        val tokens = client.exchangeLogin(start.deviceCode, nonce)
                        emit(QrLoginState.SignedIn(NuvioSession.from(tokens, nowMs())))
                        return@flow
                    }
                    "expired" -> {
                        emit(QrLoginState.Expired)
                        return@flow
                    }
                    "used", "cancelled" -> {
                        emit(QrLoginState.Ended(status))
                        return@flow
                    }
                    else -> Unit // pending: si aspetta ancora
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            emit(QrLoginState.Failed(error.message ?: error.javaClass.simpleName))
        }
    }

    companion object {
        const val MIN_POLL_INTERVAL_S = 2
    }
}

/** 24 byte casuali in base64url senza padding, come il nonce di Nuvio. */
fun generateDeviceNonce(random: SecureRandom = SecureRandom()): String {
    val bytes = ByteArray(24)
    random.nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

/** Le date di Supabase (ISO 8601 con fuso), in millisecondi; null se illeggibili. */
fun parseTimestampMs(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    return runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }
        .recoverCatching { Instant.parse(value).toEpochMilli() }
        .getOrNull()
}
