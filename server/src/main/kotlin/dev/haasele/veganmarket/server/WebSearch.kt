package dev.haasele.veganmarket.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.net.ProxySelector
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class SearchHit(val title: String, val url: String, val snippet: String)

/** Websuche für das Prüf-Modell (OpenAI-kompatible Modelle bringen keine eigene mit). */
interface WebSearchProvider {
    val name: String
    suspend fun search(query: String, limit: Int = 6): List<SearchHit>

    companion object {
        /** SEARXNG_URL (selbst gehostet, kostenlos) oder BRAVE_API_KEY; sonst null. */
        fun fromEnv(): WebSearchProvider? {
            System.getenv("SEARXNG_URL")?.takeIf { it.isNotBlank() }?.let { return SearxngSearch(it) }
            System.getenv("BRAVE_API_KEY")?.takeIf { it.isNotBlank() }?.let { return BraveSearch(it) }
            return null
        }
    }
}

private val sharedHttp: HttpClient = HttpClient.newBuilder().proxy(ProxySelector.getDefault())
    .connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build()

private suspend fun getJson(url: String, headers: Map<String, String>): JsonObject = withContext(Dispatchers.IO) {
    val b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().header("Accept", "application/json")
    headers.forEach { (k, v) -> b.header(k, v) }
    val r = sharedHttp.send(b.build(), HttpResponse.BodyHandlers.ofString())
    check(r.statusCode() == 200) { "Suche: HTTP ${r.statusCode()}" }
    Json.parseToJsonElement(r.body()).jsonObject
}

/** SearXNG-Instanz mit aktiviertem JSON-Format (`search.formats: [html, json]`). */
class SearxngSearch(baseUrl: String) : WebSearchProvider {
    private val base = baseUrl.trimEnd('/')
    override val name = "SearXNG"
    override suspend fun search(query: String, limit: Int): List<SearchHit> =
        getJson("$base/search?format=json&language=de&q=" + URLEncoder.encode(query, Charsets.UTF_8), emptyMap())["results"]?.jsonArray.orEmpty()
            .mapNotNull { r -> val o = r.jsonObject
                SearchHit(o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    o["content"]?.jsonPrimitive?.contentOrNull.orEmpty()) }
            .take(limit)
}

class BraveSearch(private val apiKey: String) : WebSearchProvider {
    override val name = "Brave Search"
    override suspend fun search(query: String, limit: Int): List<SearchHit> =
        getJson("https://api.search.brave.com/res/v1/web/search?country=de&search_lang=de&count=$limit&q=" + URLEncoder.encode(query, Charsets.UTF_8),
            mapOf("X-Subscription-Token" to apiKey))["web"]?.jsonObject?.get("results")?.jsonArray.orEmpty()
            .mapNotNull { r -> val o = r.jsonObject
                SearchHit(o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    o["description"]?.jsonPrimitive?.contentOrNull.orEmpty()) }
}

/** Merkt sich abgerufene Seiten: das Modell und die spätere Quellenprüfung sehen exakt denselben Text. */
class CachingPageFetcher(private val delegate: PageFetcher) : PageFetcher {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, java.util.Optional<String>>()
    override suspend fun fetch(url: String): String? =
        cache[url]?.orElse(null) ?: (if (cache.containsKey(url)) null else delegate.fetch(url).also { cache[url] = java.util.Optional.ofNullable(it) })
    fun clear() = cache.clear()
}

/** Kürzt lange Seiten auf die relevanten Stellen (Zutaten, vegan, Gelatine …), damit Tokens gespart werden. */
object PageExcerpt {
    private val KEYWORDS = listOf("zutaten", "ingredients", "inhaltsstoffe", "vegan", "vegetar", "gelatine", "allergen", "enthält", "milch", "ei ")

    fun extract(text: String, max: Int = 12_000): String {
        val t = text.replace(Regex("\\s+"), " ").trim()
        if (t.length <= max) return t
        val lower = t.lowercase()
        val windows = KEYWORDS.flatMap { k -> generateSequence(lower.indexOf(k)) { i -> lower.indexOf(k, i + 800).takeIf { it >= 0 } }.takeWhile { it >= 0 }.take(3).toList() }
            .sorted().map { (it - 500).coerceAtLeast(0) to (it + 900).coerceAtMost(t.length) }
        val merged = mutableListOf<Pair<Int, Int>>()
        for (w in listOf(0 to 1500) + windows) {
            if (merged.isNotEmpty() && w.first <= merged.last().second) merged[merged.lastIndex] = merged.last().first to maxOf(merged.last().second, w.second)
            else merged += w
        }
        val sb = StringBuilder()
        for ((a, b) in merged) { if (sb.length + (b - a) > max) break; sb.append(t, a, b).append(" […] ") }
        return sb.toString().take(max)
    }
}
