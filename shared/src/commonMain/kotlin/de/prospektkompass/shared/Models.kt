package de.prospektkompass.shared

import kotlinx.serialization.Serializable

@Serializable
enum class Retailer(val label: String) {
    EDEKA("EDEKA"),
    REWE("REWE"),
    KAUFLAND("Kaufland"),
    PENNY("PENNY"),
    LIDL("Lidl"),
    NETTO("Netto"),
    ALDI_NORD("ALDI Nord"),
    ALDI_SUED("ALDI SÜD"),
}

/** Ernährungs-Einstufung eines Angebots. NON_FOOD = kein Lebensmittel (Waschmittel, Tierfutter, ...). */
@Serializable
enum class Diet { VEGAN, VEGETARIAN, ANIMAL, UNKNOWN, NON_FOOD }

/**
 * ALL:         alles, mit Kennzeichnung
 * VEGETARIAN:  nur vegetarisch + vegan
 * VEGAN:       nur vegan (inkl. "wahrscheinlich vegan"); Hinweis, wie viel ausgeblendet wurde
 * VEGAN_ONLY:  nur sicher vegan; Nicht-Veganes verlässt den Server gar nicht erst, keinerlei Hinweis darauf
 */
@Serializable
enum class ViewMode { ALL, VEGETARIAN, VEGAN, VEGAN_ONLY }

/** Rohangebot, wie es ein Provider (Aggregator / Händlerseite) liefert. */
@Serializable
data class RawOffer(
    val id: String,
    val retailer: Retailer,
    val title: String,
    val description: String? = null,
    val brand: String? = null,
    val priceCents: Int? = null,
    val originalPriceCents: Int? = null,
    val unit: String? = null,
    /** ISO-Datum yyyy-MM-dd */
    val validFrom: String,
    val validTo: String,
    val imageUrl: String? = null,
    /** Kategorie des Providers, falls vorhanden (hilft bei Non-Food-Erkennung). */
    val category: String? = null,
    /** Barcode (EAN-13/EAN-8/UPC-A), falls die Quelle ihn liefert: ermöglicht exakte Zuordnung zu Produktdaten. */
    val ean: String? = null,
)

@Serializable
data class Classification(
    val diet: Diet,
    /** 0.0 .. 1.0 */
    val confidence: Double,
    /** Kurze, für Menschen lesbare Begründung. */
    val reason: String,
)

@Serializable
data class Offer(
    val id: String,
    val retailer: Retailer,
    val title: String,
    val description: String? = null,
    val brand: String? = null,
    val priceCents: Int? = null,
    val originalPriceCents: Int? = null,
    val unit: String? = null,
    val validFrom: String,
    val validTo: String,
    val imageUrl: String? = null,
    val category: String? = null,
    val diet: Diet,
    val confidence: Double,
    val reason: String,
    /** Geprüfte EAN (nur wenn gültig). */
    val ean: String? = null,
    /** Zutatenliste aus dem Produktkatalog (nur bei exakter EAN-Zuordnung), sonst null. */
    val ingredients: String? = null,
    /** Als vollständig/verlässlich markiert? Nur dann stützt sie ein "vegan". */
    val ingredientsReliable: Boolean = false,
    /** Name der Datenquelle für Zutaten/Foto, z. B. "Open Food Facts". */
    val dataSource: String? = null,
)

@Serializable
data class OffersResponse(
    val offers: List<Offer>,
    /** Anzahl ausgeblendeter Angebote; im Modus VEGAN_ONLY immer 0 (bewusst nicht verraten). */
    val hiddenCount: Int,
    val generatedAt: String,
)

@Serializable
data class AuthRequest(val email: String, val password: String)

@Serializable
data class AuthResponse(val token: String, val email: String)

@Serializable
data class UserSettings(
    val mode: ViewMode = ViewMode.ALL,
    val retailers: Set<Retailer> = emptySet(),
    val showUnclear: Boolean = false,
)

@Serializable
data class ShoppingItem(
    val id: Long,
    val text: String,
    val offerId: String? = null,
    val done: Boolean = false,
)

@Serializable
data class NewShoppingItem(val text: String, val offerId: String? = null)

@Serializable
data class ErrorResponse(val error: String)
