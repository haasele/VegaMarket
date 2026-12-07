package de.prospektkompass.server

import de.prospektkompass.server.providers.OfferProvider
import de.prospektkompass.shared.DietClassifier
import de.prospektkompass.shared.Offer
import de.prospektkompass.shared.RawOffer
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
class OfferRepository(private val providers: List<OfferProvider>) {
    private val log = LoggerFactory.getLogger(OfferRepository::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var offers: List<Offer> = emptyList()
        private set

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
        val fresh = mutableListOf<Offer>()
        for (p in providers) {
            try {
                val raw = p.fetch()
                fresh += raw.filter { it.validTo >= today }.map(::classify)
                log.info("Provider {}: {} Angebote", p.name, raw.size)
            } catch (e: Exception) {
                // Ein kaputter Provider soll die anderen nicht mitreißen; alte Daten dieses Providers bleiben.
                log.warn("Provider {} fehlgeschlagen: {}", p.name, e.message)
                fresh += offers.filter { it.retailer in p.retailers }
            }
        }
        offers = fresh.distinctBy { it.id }
        generatedAt = Instant.now().toString()
    }

    private fun classify(r: RawOffer): Offer {
        val c = DietClassifier.classify(r.title, r.description, r.brand, r.category)
        return Offer(
            id = r.id, retailer = r.retailer, title = r.title, description = r.description, brand = r.brand,
            priceCents = r.priceCents, originalPriceCents = r.originalPriceCents, unit = r.unit,
            validFrom = r.validFrom, validTo = r.validTo, imageUrl = r.imageUrl, category = r.category,
            diet = c.diet, confidence = c.confidence, reason = c.reason,
        )
    }
}
