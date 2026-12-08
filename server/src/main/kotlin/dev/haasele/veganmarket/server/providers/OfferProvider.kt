package dev.haasele.veganmarket.server.providers

import dev.haasele.veganmarket.shared.RawOffer
import dev.haasele.veganmarket.shared.Retailer

/**
 * Eine Quelle für Prospektangebote. Zwei Arten sind vorgesehen (Hybrid):
 *  - Aggregator-Provider: liefert Angebote vieler Händler auf einmal
 *  - Händler-Provider: ein Scraper/Parser pro Händler (Prospekt-Seite oder PDF)
 *
 * Implementierungen dürfen werfen; der Repository-Loop fängt Fehler je Provider ab,
 * damit ein defekter Scraper nicht alle anderen Händler mitreißt.
 */
interface OfferProvider {
    val name: String

    /** Händler, die dieser Provider abdeckt (zur Anzeige und zum Ersetzen veralteter Daten). */
    val retailers: Set<Retailer>

    suspend fun fetch(): List<RawOffer>
}
