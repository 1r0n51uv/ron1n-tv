package it.ron1n.tv.core.nuvio

/** Risposta HTTP non riuscita dal backend di Nuvio. */
class NuvioApiException(
    val endpoint: String,
    val statusCode: Int,
    val responseBody: String,
) : Exception("Nuvio $endpoint: HTTP $statusCode ${responseBody.take(300)}") {

    /** La funzione RPC non esiste sul server (PostgREST "Could not find the function"). */
    fun isMissingFunction(name: String): Boolean {
        val body = responseBody.lowercase()
        return body.contains("could not find the function") && body.contains(name.lowercase())
    }

    /** Il token è scaduto o non è più valido: si rinnova e si riprova una volta. */
    val isJwtExpired: Boolean
        get() {
            val body = responseBody.lowercase()
            return statusCode == 401 || body.contains("jwt expired") || body.contains("pgrst301") || body.contains("pgrst303")
        }
}
