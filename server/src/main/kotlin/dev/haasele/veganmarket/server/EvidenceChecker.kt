package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.EvidenceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Holt den Text einer Webseite (oder null). Austauschbar für Tests. */
fun interface PageFetcher { suspend fun fetch(url: String): String? }

/**
 * Holt Seiten sicher: nur https, keine privaten/lokalen Adressen (Schutz vor SSRF, denn die URLs stammen von einer KI),
 * begrenzte Größe und Weiterleitungen, kurze Timeouts.
 */
class SafePageFetcher : PageFetcher {
    private val http = HttpClient.newBuilder().proxy(java.net.ProxySelector.getDefault())
        .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build()

    override suspend fun fetch(url: String): String? = withContext(Dispatchers.IO) {
        var current = url
        repeat(4) {
            if (!isSafe(current)) return@withContext null
            val req = HttpRequest.newBuilder(URI.create(current)).timeout(Duration.ofSeconds(20))
                .header("User-Agent", "VeganMarket-Verifier/0.1").header("Accept", "text/html,text/plain").GET().build()
            val resp = try { http.send(req, HttpResponse.BodyHandlers.ofInputStream()) } catch (e: Exception) { return@withContext null }
            val code = resp.statusCode()
            if (code in 300..399) {
                val loc = resp.headers().firstValue("location").orElse(null) ?: return@withContext null
                current = URI.create(current).resolve(loc).toString(); resp.body().close(); return@repeat
            }
            if (code != 200) { resp.body().close(); return@withContext null }
            return@withContext resp.body().use { it.readNBytes(2_000_000).toString(Charsets.UTF_8) }
        }
        null
    }

    companion object {
        fun isSafe(url: String): Boolean = try {
            val u = URI.create(url)
            u.scheme == "https" && u.host != null && InetAddress.getAllByName(u.host).none {
                it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isSiteLocalAddress || it.isMulticastAddress
            }
        } catch (e: Exception) { false }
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
