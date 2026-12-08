package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.EvidenceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.time.Duration

/** Holt den Text einer Webseite (oder null). Austauschbar für Tests. */
fun interface PageFetcher { suspend fun fetch(url: String): String? }

/**
 * Holt Seiten sicher (die URLs stammen von einer KI bzw. aus Webseiten):
 *  - nur https auf Port 443, keine Zugangsdaten in der URL ([SsrfGuard.isAllowedUrl]),
 *  - die Verbindung geht nur an öffentliche IPs: geprüft wird genau die Adresse, zu der verbunden wird (kein DNS-Rebinding),
 *  - Weiterleitungen werden einzeln neu geprüft (höchstens 3), nur HTML/Text, höchstens 2 MB, kurze Timeouts.
 * Hinweis: Läuft der Server hinter einem ausgehenden HTTP-Proxy, löst der Proxy Namen auf; dann muss er selbst private Ziele sperren.
 */
class SafePageFetcher : PageFetcher {
    private val guardedDns = object : okhttp3.Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> {
            val all = okhttp3.Dns.SYSTEM.lookup(hostname)
            if (all.isEmpty() || all.any { !SsrfGuard.isPublic(it) }) throw java.net.UnknownHostException("Ziel nicht öffentlich: $hostname")
            return all
        }
    }
    private val client = okhttp3.OkHttpClient.Builder().dns(guardedDns).followRedirects(false).followSslRedirects(false)
        .connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(20)).callTimeout(Duration.ofSeconds(30)).build()

    override suspend fun fetch(url: String): String? = withContext(Dispatchers.IO) {
        var current = url
        repeat(4) {
            if (!SsrfGuard.isAllowedUrl(current)) return@withContext null
            val req = okhttp3.Request.Builder().url(current).header("User-Agent", "VeganMarket-Verifier/0.1").header("Accept", "text/html,text/plain").get().build()
            val resp = try { client.newCall(req).execute() } catch (e: java.io.IOException) { return@withContext null }
            resp.use { r ->
                if (r.code in 300..399) {
                    val loc = r.header("Location") ?: return@withContext null
                    current = try { URI(current).resolve(loc).toString() } catch (e: Exception) { return@withContext null }
                    return@repeat
                }
                if (!r.isSuccessful) return@withContext null
                val type = r.header("Content-Type")?.lowercase().orEmpty()
                if (!(type.startsWith("text/html") || type.startsWith("text/plain") || type.startsWith("application/xhtml"))) return@withContext null
                val body = r.body ?: return@withContext null
                if (body.contentLength() > 8_000_000) return@withContext null
                val src = body.source(); src.request(MAX_BYTES + 1)
                return@withContext src.buffer.readUtf8(minOf(src.buffer.size, MAX_BYTES))
            }
        }
        null
    }

    companion object {
        private const val MAX_BYTES = 2_000_000L
        /** Formale Prüfung ohne Netzwerkzugriff. */
        fun isSafe(url: String): Boolean = SsrfGuard.isAllowedUrl(url)
    }
}

/** Prüft, ob die von der KI zitierten Belege wirklich auf den genannten Seiten stehen. */
class EvidenceChecker(private val fetcher: PageFetcher) {
    class Claim(val url: String, val quote: String, val supports: String)

    suspend fun check(claims: List<Claim>): List<Pair<Claim, Boolean>> {
        val pages = HashMap<String, String?>()
        return claims.take(8).map { c ->
            val text = pages.getOrPut(c.url) { fetcher.fetch(c.url)?.let(::plainText) }
            c to (text != null && contains(text, c.quote))
        }
    }

    fun toInfo(results: List<Pair<Claim, Boolean>>) = results.map { (c, ok) -> EvidenceInfo(c.url, c.quote.take(300), ok) }

    companion object {
        /** HTML grob in Text umwandeln. */
        fun plainText(html: String): String = html
            .replace(Regex("(?is)<(script|style|noscript)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?s)<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&auml;", "ä")
            .replace("&ouml;", "ö").replace("&uuml;", "ü").replace("&szlig;", "ß")

        /** Zitat muss (normalisiert) im Seitentext vorkommen; sehr kurze Zitate zählen nicht. */
        fun contains(pageText: String, quote: String): Boolean {
            val q = ProductStore.norm(quote)
            return q.length >= 12 && ProductStore.norm(pageText).contains(q)
        }
    }
}
