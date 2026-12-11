package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.server.providers.OfferProvider
import dev.haasele.veganmarket.shared.Classification
import dev.haasele.veganmarket.shared.Corroboration
import dev.haasele.veganmarket.shared.Diet
import dev.haasele.veganmarket.shared.DietClassifier
import dev.haasele.veganmarket.shared.Ean
import dev.haasele.veganmarket.shared.IngredientEvidence
import dev.haasele.veganmarket.shared.Offer
import dev.haasele.veganmarket.shared.RawOffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.LocalDate
import kotlin.time.Duration.Companion.hours

/** Hält die aktuell gültigen, klassifizierten Angebote im Speicher und aktualisiert sie periodisch. */
class OfferRepository(
    private val providers: List<OfferProvider>,
    private val images: ImageResolver? = null,
    private val catalog: ProductCatalog? = null,
    private val store: ProductStore? = null,
    private val imageDelayMs: Long = 7_000, // Open Food Facts erlaubt nur wenige Suchen pro Minute
    private val imageRetryMs: Long = 60_000,
) {
    private val log = LoggerFactory.getLogger(OfferRepository::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Ausgelieferte Angebote: [classified] angereichert um den Stand der Produktdatenbank (ohne archivierte/gelöschte). */
    @Volatile
    var offers: List<Offer> = emptyList()
        private set

    /** Prüfsumme der ausgelieferten Angebote: Teil der Cache-Schlüssel, ändert sich bei jeder inhaltlichen Änderung (auch zwischen Instanzen vergleichbar). */
    @Volatile
    var version: Int = 0
        private set

    /** Klassifiziert, aber ohne Datenbankstand: Basis, aus der [publish] bei jeder Änderung neu ableitet (z. B. nach Admin-Edit). */
    @Volatile
    private var classified: List<Pair<Offer, Corroboration.Outcome?>> = emptyList()

    /** Gefundene Fotos je Angebotsschlüssel; null = nichts Passendes gefunden (nicht erneut suchen). */
    private val imageCache = java.util.concurrent.ConcurrentHashMap<String, java.util.Optional<String>>()
    private var enrichJob: kotlinx.coroutines.Job? = null

    private fun imageKey(title: String, brand: String?) = "${title.lowercase()}|${brand?.lowercase().orEmpty()}"

    @Volatile
    var generatedAt: String = Instant.EPOCH.toString()
        private set

    /** Holt alles einmal sofort (blockierend) und startet dann den Aktualisierungs-Loop. */
    suspend fun start(refreshEvery: kotlin.time.Duration = 6.hours) {
        refresh()
        scope.launch {
            while (true) {
                delay(refreshEvery)
                refresh()
            }
        }
    }

    suspend fun refresh() {
        val today = LocalDate.now().toString()
        val fresh = mutableListOf<Pair<Offer, Corroboration.Outcome?>>()
        for (p in providers) {
            try {
                val raw = p.fetch()
                fresh += raw.filter { it.validTo >= today }.map(::classify)
                log.info("Provider {}: {} Angebote", p.name, raw.size)
            } catch (e: Exception) {
                // Ein kaputter Provider soll die anderen nicht mitreißen; alte Daten dieses Providers bleiben.
                log.warn("Provider {} fehlgeschlagen: {}", p.name, e.message)
                fresh += classified.filter { it.first.retailer in p.retailers }
            }
        }
        classified = fresh.distinctBy { it.first.id }
        publish()
        generatedAt = Instant.now().toString()
        startImageLookup()
    }

    /** Leitet die ausgelieferten Angebote aus dem aktuellen Datenbankstand ab: neue Prüfergebnisse, Admin-Änderungen, Archivierung. */
    @Synchronized
    private fun publish() {
        val st = store
        offers = if (st == null) classified.map { it.first } else classified.mapNotNull { (o, corr) -> st.ingest(o, corr) }
        version = offers.hashCode()
    }

    /** Nach Änderungen in der Produktdatenbank aufrufen (Prüfdienst, Admin-Panel). */
    fun reapplyStore() = publish()

    /** Sucht im Hintergrund Fotos für Angebote ohne Bild; die Angebote werden Stück für Stück aktualisiert. */
    private fun startImageLookup() {
        val resolver = images ?: return
        enrichJob?.cancel()
        enrichJob = scope.launch {
            var failures = 0
            while (failures < 5) {
                val o = offers.firstOrNull { it.imageUrl == null && it.dataSource == null && !imageCache.containsKey(imageKey(it.title, it.brand)) } ?: return@launch
                val key = imageKey(o.title, o.brand)
                try {
                    val url = resolver.resolve(o.title, o.brand)
                    imageCache[key] = java.util.Optional.ofNullable(url) // "nichts gefunden" ist ein gültiges Ergebnis
                    if (url != null) {
                        classified = classified.map { (c, corr) -> if (imageKey(c.title, c.brand) == key) c.copy(imageUrl = url) to corr else c to corr }
                        publish()
                    }
                    failures = 0
                    delay(imageDelayMs)
                } catch (e: ImageLookupException) {
                    // Dienstfehler (503, Sperre …) NICHT als "kein Foto" merken – später erneut versuchen
                    failures++
                    log.warn("Bildsuche für '{}' fehlgeschlagen ({}), Versuch {}/5", o.title, e.message, failures)
                    delay(imageRetryMs * failures)
                }
            }
        }
    }

    private fun classify(r: RawOffer): Pair<Offer, Corroboration.Outcome?> {
        // Exakte Zuordnung per Barcode (falls die Quelle einen liefert und er gültig ist) – verlässlicher als jede Titelsuche
        val ean = Ean.normalize(r.ean)
        val hit = ean?.let { catalog?.byEan(it) }
        var c = DietClassifier.classify(r.title, r.description, r.brand, r.category)
        var corr: Corroboration.Outcome? = null
        if (hit != null) {
            val verdict = IngredientEvidence.verdictFromOffTags(hit.analysisTags)
            c = IngredientEvidence.refine(c, verdict, hit.ingredientsCompleted)
            // Gegenprüfung mit Siegel-Angaben: bestätigt oder widerspricht
            corr = Corroboration.check(hit.labels, verdict, hit.ingredientsCompleted)
            when (corr.result) {
                Corroboration.Result.CONFIRMED_VEGAN -> c = Classification(Diet.VEGAN, 0.97, corr.explanation)
                Corroboration.Result.CONFLICT -> c = Classification(Diet.UNKNOWN, 0.5, corr.explanation)
                Corroboration.Result.NONE -> {}
            }
        }
        return Offer(
            id = r.id, retailer = r.retailer, title = r.title, description = r.description, brand = r.brand,
            priceCents = r.priceCents, originalPriceCents = r.originalPriceCents, unit = r.unit,
            validFrom = r.validFrom, validTo = r.validTo,
            imageUrl = r.imageUrl ?: hit?.imageUrl?.takeIf { it.isNotBlank() } ?: imageCache[imageKey(r.title, r.brand)]?.orElse(null),
            category = r.category,
            diet = c.diet, confidence = c.confidence, reason = c.reason,
            ean = ean,
            ingredients = hit?.ingredients?.takeIf { it.isNotBlank() },
            ingredientsReliable = hit?.ingredientsCompleted ?: false,
            dataSource = if (hit != null) "Open Food Facts" else null,
        ) to corr
    }
}
