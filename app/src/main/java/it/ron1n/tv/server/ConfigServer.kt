package it.ron1n.tv.server

import fi.iki.elonen.NanoHTTPD
import it.ron1n.tv.AppGraph
import it.ron1n.tv.core.iptv.XtreamConfig
import java.net.Inet4Address
import java.net.NetworkInterface

const val CONFIG_PORT = 8090

/**
 * La pagina di configurazione dal telefono (come in ron1n-nuvio): un piccolo server sulla rete di casa,
 * senza codice, attivo solo con l'app aperta. Per ora: la sorgente IPTV. La password non torna mai indietro
 * nella pagina.
 */
class ConfigServer(private val graph: AppGraph) : NanoHTTPD(CONFIG_PORT) {

    fun startSafely(): Boolean = runCatching { if (!isAlive) start(SOCKET_READ_TIMEOUT, true) }.isSuccess

    fun stopSafely() = runCatching { stop() }

    override fun serve(session: IHTTPSession): Response = try {
        when {
            session.method == Method.POST && session.uri == "/iptv" -> saveIptv(session)
            session.method == Method.POST && session.uri == "/extra" -> saveExtra(session)
            session.method == Method.POST && session.uri == "/nuvio" -> saveNuvio(session)
            session.method == Method.POST && session.uri == "/progress/forget" -> forgetProgress(session)
            session.method == Method.POST && session.uri == "/progress/set" -> setProgress(session)
            session.method == Method.GET && (session.uri == "/" || session.uri == "/index.html") -> page(null)
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Non trovato")
        }
    } catch (e: Exception) {
        newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Errore")
    }

    private fun saveIptv(session: IHTTPSession): Response {
        session.parseBody(HashMap())
        val p = session.parameters.mapValues { it.value.firstOrNull().orEmpty().trim() }
        val current = graph.iptv.value
        val config = XtreamConfig(
            url = p["url"].orEmpty(),
            username = p["username"].orEmpty(),
            // Vuota = invariata.
            password = p["password"].orEmpty().ifEmpty { current?.password.orEmpty() },
        )
        if (!config.isValid) return page("Controlla indirizzo, utente e password.")
        graph.saveIptv(config)
        return page("Salvato. La TV usa la nuova sorgente IPTV.")
    }

    /** Indirizzo e chiave pubblica del server Nuvio (li manda il mini PC). Non tornano mai nella pagina. */
    private fun saveNuvio(session: IHTTPSession): Response {
        session.parseBody(HashMap())
        val p = session.parameters.mapValues { it.value.firstOrNull().orEmpty().trim() }
        val url = p["url"].orEmpty()
        val key = p["key"].orEmpty()
        if (!url.startsWith("https://") || key.length < 20) return page("Indirizzo o chiave Nuvio non validi.")
        graph.saveNuvio(url, key)
        return page("Salvato. Account Nuvio pronto.")
    }

    /** Toglie un avanzamento salvato per sbaglio (chiave come "tt…_s1e1"). */
    private fun forgetProgress(session: IHTTPSession): Response {
        session.parseBody(HashMap())
        val key = session.parameters["key"]?.firstOrNull().orEmpty().trim()
        if (key.isEmpty()) return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "chiave mancante")
        val ok = kotlinx.coroutines.runBlocking { graph.forgetProgress(key) }
        return newFixedLengthResponse(if (ok) Response.Status.OK else Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, if (ok) "tolto" else "errore")
    }

    /** Rimette un avanzamento a un punto preciso (per correggere una prova). */
    private fun setProgress(session: IHTTPSession): Response {
        session.parseBody(HashMap())
        val p = session.parameters.mapValues { it.value.firstOrNull().orEmpty().trim() }
        val id = p["id"].orEmpty()
        val season = p["season"]?.toIntOrNull()
        val episode = p["episode"]?.toIntOrNull()
        val position = p["position"]?.toLongOrNull() ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "posizione mancante")
        val duration = p["duration"]?.toLongOrNull() ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "durata mancante")
        val entry = it.ron1n.tv.core.nuvio.WatchProgressEntry(
            contentId = id,
            contentType = p["type"] ?: "series",
            videoId = if (season != null && episode != null) "$id:$season:$episode" else id,
            season = season,
            episode = episode,
            position = position,
            duration = duration,
            lastWatched = p["lastWatched"]?.toLongOrNull() ?: System.currentTimeMillis(),
            progressKey = it.ron1n.tv.core.nuvio.WatchProgressEntry.progressKey(id, season, episode),
        )
        graph.saveProgress(entry)
        return newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "impostato")
    }

    private fun saveExtra(session: IHTTPSession): Response {
        session.parseBody(HashMap())
        val p = session.parameters.mapValues { it.value.firstOrNull().orEmpty().trim() }
        p["tmdb"]?.takeIf { it.isNotEmpty() }?.let { graph.saveTmdbKey(it) }
        p["teams"]?.let { graph.saveTeams(it) }
        p["plugins"]?.let { graph.savePluginRepos(it) }
        p["addons"]?.let { graph.saveExtraAddons(it) }
        return page("Salvato.")
    }

    private fun page(message: String?): Response {
        val c = graph.iptv.value
        val html = """<!doctype html><html lang="it"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>ron1n tv</title>
<style>
:root{color-scheme:dark}body{margin:0;background:#0f0f10;color:#fff;font:16px/1.5 -apple-system,system-ui,sans-serif;padding:24px max(5vw,16px)}
h1{font-size:28px;margin:0 0 4px}p.sub{color:#ffffff99;margin:0 0 24px}
form{background:#1e1e1ecc;border:1px solid #ffffff22;border-radius:20px;padding:20px;max-width:520px}
label{display:block;font-size:14px;color:#ffffff99;margin:14px 0 6px}
input{width:100%;box-sizing:border-box;font-size:16px;padding:12px 14px;border-radius:12px;border:1px solid #ffffff33;background:#0f0f10;color:#fff}
button{margin-top:20px;width:100%;font-size:17px;font-weight:600;padding:14px;border:0;border-radius:14px;background:#fff;color:#000}
.msg{max-width:520px;margin:0 0 16px;padding:12px 14px;border-radius:12px;background:#ffffff14}
</style></head><body>
<h1>ron1n tv</h1><p class="sub">Configurazione dal telefono · Nuvio: ${if (graph.config.isConfigured) "configurato" else "da configurare dal mini PC"}</p>
${message?.let { "<div class=\"msg\">${esc(it)}</div>" } ?: ""}
<form method="post" action="/iptv">
<strong>Sorgente IPTV (Xtream)</strong>
<label for="url">Indirizzo del server</label><input id="url" name="url" inputmode="url" autocomplete="off" placeholder="http://server:porta" value="${esc(c?.url.orEmpty())}">
<label for="username">Utente</label><input id="username" name="username" autocomplete="off" value="${esc(c?.username.orEmpty())}">
<label for="password">Password</label><input id="password" name="password" type="password" autocomplete="off" placeholder="${if (c != null) "invariata se vuota" else ""}">
<button type="submit">Salva sulla TV</button>
</form>
<form method="post" action="/extra" style="margin-top:20px">
<strong>Metadati e sport</strong>
<label for="tmdb">Chiave TMDB (gratuita, per trame e titoli in italiano)</label><input id="tmdb" name="tmdb" autocomplete="off" placeholder="${if (graph.tmdbKey.value != null) "già impostata, lascia vuoto per tenerla" else "chiave API v3"}">
<label for="teams">Squadre seguite (separate da virgola)</label><input id="teams" name="teams" autocomplete="off" value="${esc(graph.teams.value)}">
<label for="plugins">Raccolte plugin di Nuvio (un indirizzo per riga, se l'account non le ha)</label><textarea id="plugins" name="plugins" rows="4" style="width:100%;box-sizing:border-box;font-size:15px;padding:12px 14px;border-radius:12px;border:1px solid #ffffff33;background:#0f0f10;color:#fff">${esc(graph.extraPluginRepos.value.joinToString("\n"))}</textarea>
<label for="addons">Addon di fonti solo su questa TV (manifest, uno per riga; non vanno sull'account)</label><textarea id="addons" name="addons" rows="3" style="width:100%;box-sizing:border-box;font-size:15px;padding:12px 14px;border-radius:12px;border:1px solid #ffffff33;background:#0f0f10;color:#fff">${esc(graph.extraAddonUrls.value.joinToString("\n"))}</textarea>
<button type="submit">Salva sulla TV</button>
</form></body></html>"""
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
}

fun deviceIpAddress(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
        ?.hostAddress
}.getOrNull()
