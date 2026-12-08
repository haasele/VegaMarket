package de.prospektkompass.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.net.ProxySelector
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.text.Normalizer
import java.time.Duration

/** Findet zu einem Prospekt-Angebot ein passendes Produktfoto (oder null, wenn keins sicher passt). */
interface ImageResolver {
    /** @return Foto-URL, oder null, wenn nichts Passendes existiert. @throws ImageLookupException bei Dienstfehlern (nicht merken, später erneut versuchen). */
    suspend fun resolve(title: String, brand: String?): String?
}

class ImageLookupException(message: String) : Exception(message)

/**
 * Sucht Produktfotos bei Open Food Facts (offene Daten, Bilder CC-BY-SA – Quellenangabe in der App nötig).
 *
 * Bewusst konservativ: Ein Foto wird nur übernommen, wenn der Produktname alle wesentlichen Wörter des
 * Angebotstitels enthält (und die Marke, falls angegeben). Ein falsches Foto ist schlimmer als keins –
 * die App zeigt dann die illustrative Ersatzgrafik. Gesucht wird sequenziell und gedrosselt (OFF-Limit).
 */
class OpenFoodFactsImageResolver(
    private val baseUrl: String = "https://world.openfoodfacts.org",
) : ImageResolver {
    private val log = LoggerFactory.getLogger(OpenFoodFactsImageResolver::class.java)
    private val http = HttpClient.newBuilder()
        .proxy(ProxySelector.getDefault())
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    override suspend fun resolve(title: String, brand: String?): String? {
        val words = significantWords(title)
        if (words.isEmpty()) return null
        val query = listOfNotNull(brand?.takeIf { brandWords(it).isNotEmpty() }, title).joinToString(" ")
        val url = "$baseUrl/cgi/search.pl?search_simple=1&action=process&json=1&page_size=12" +
            "&fields=product_name,brands,image_front_url" +
            "&tagtype_0=countries&tag_contains_0=contains&tag_0=germany" +
            "&search_terms=" + URLEncoder.encode(query, Charsets.UTF_8)
        val req = HttpRequest.newBuilder(URI.create(url))
            .header("User-Agent", "Prospekt-Kompass/0.1 (Open-Source-Prospektaggregator)")
            .timeout(Duration.ofSeconds(20)).GET().build()
        return try {
            val resp = withContext(Dispatchers.IO) { http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).await() }
            if (resp.statusCode() != 200) throw ImageLookupException("Status ${resp.statusCode()}")
            // Bei Überlast/Sperre liefert OFF mitunter HTML statt JSON – das ist ein Fehler, kein "nicht gefunden"
            val json = try { Json.parseToJsonElement(resp.body()).jsonObject } catch (e: Exception) { throw ImageLookupException("keine JSON-Antwort") }
            pick(json["products"]?.jsonArray ?: JsonArray(emptyList()), words, brand)
        } catch (e: ImageLookupException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ImageLookupException(e.message ?: e.javaClass.simpleName)
        }
    }

    internal fun pick(products: JsonArray, words: List<String>, brand: String?): String? {
        val bw = brand?.let(::brandWords).orEmpty()
        for (p in products) {
            val o = p as? JsonObject ?: continue
            val img = o["image_front_url"]?.jsonPrimitive?.content?.takeIf { it.startsWith("https://") } ?: continue
            val name = tokens(o["product_name"]?.jsonPrimitive?.content.orEmpty())
            val brands = tokens(o["brands"]?.jsonPrimitive?.content.orEmpty())
            val all = name + brands
            fun covered(w: String) = all.any { it.startsWith(w) || w.startsWith(it) && it.length >= 4 }
            // Produktname darf nicht viel länger sein als der Titel (sonst z. B. "Bananen-Chips" statt Bananen)
            if (contentTokens(name).size > words.size + 1) continue
            if (words.all(::covered) && bw.all { b -> brands.any { it.startsWith(b) || b.startsWith(it) } }) return img
        }
        return null
    }

    companion object {
        private val STOP = setOf("bio", "mit", "und", "von", "der", "die", "das", "aus", "für", "mix", "set", "stück", "jung", "gerieben", "crunchy", "barista", "alternative")

        private val STOP_N = STOP.map { normalize(it) }.toSet()

        fun contentTokens(t: List<String>) = t.filter { it !in STOP_N }

        fun tokens(s: String): List<String> = normalize(s).split(' ').filter { it.isNotBlank() }

        fun normalize(s: String): String =
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
                .replace("ß", "ss").replace(Regex("[^a-z0-9]+"), " ").trim()

        fun significantWords(title: String): List<String> =
            tokens(title).filter { it.length >= 3 && it.any(Char::isLetter) && it !in STOP.map(::normalize) }
                .map { it.removeSuffix("n").removeSuffix("s").removeSuffix("e") }.filter { it.length >= 3 }

        fun brandWords(brand: String): List<String> = tokens(brand).filter { it.length >= 3 && it !in setOf("vegan", "beste", "wahl", "gut", "gunstig") }
            .take(1)
    }
}
