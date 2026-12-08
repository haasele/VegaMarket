package dev.haasele.veganmarket.shared

import kotlinx.serialization.Serializable

/** Vorlagen für Nutzer-Meldungen zu einem Produkt. */
@Serializable
enum class ReportType {
    /** Name/Beschreibung falsch */
    WRONG_NAME,
    /** Falsche Einstufung (z. B. "ist nicht vegan" / "ist doch vegan") – mit Vorschlag [ReportRequest.suggestedDiet] */
    WRONG_CATEGORY,
    /** Preis falsch – mit richtigem Preis [ReportRequest.suggestedPriceCents] */
    WRONG_PRICE,
    WRONG_IMAGE,
    WRONG_INGREDIENTS,
    OTHER,
}

@Serializable
enum class ReportStatus { OPEN, RESOLVED, DISMISSED }

/** Eine Meldung. Strukturierte Teile je nach Vorlage, dazu optional Freitext. */
@Serializable
data class ReportRequest(
    val type: ReportType,
    val suggestedDiet: Diet? = null,
    val suggestedPriceCents: Int? = null,
    val text: String? = null,
)

object ReportRules {
    const val MAX_TEXT = 500
    const val DEFAULT_THRESHOLD = 3

    /** @return null, wenn gültig, sonst ein kurzer Fehlercode. */
    fun validate(r: ReportRequest): String? {
        val text = r.text?.trim().orEmpty()
        if (text.length > MAX_TEXT) return "text_too_long"
        return when (r.type) {
            ReportType.WRONG_CATEGORY -> if (r.suggestedDiet == null || r.suggestedDiet == Diet.NON_FOOD) "diet_required" else null
            ReportType.WRONG_PRICE -> when {
                r.suggestedPriceCents == null && text.isEmpty() -> "price_required"
                r.suggestedPriceCents != null && r.suggestedPriceCents !in 1..1_000_000 -> "price_invalid"
                else -> null
            }
            ReportType.OTHER, ReportType.WRONG_INGREDIENTS, ReportType.WRONG_NAME -> if (text.isEmpty()) "text_required" else null
            ReportType.WRONG_IMAGE -> null
        }
    }
}

@Serializable
data class ReportInfo(
    val id: Long, val productId: Long,
    /** Maskierte E-Mail der meldenden Person (z. B. a***@gmail.com) */
    val reporter: String,
    val type: ReportType, val suggestedDiet: Diet? = null, val suggestedPriceCents: Int? = null, val text: String? = null,
    val status: ReportStatus, val createdAt: String,
)

/** Ein Produkt mit offenen Meldungen (Admin-Warteschlange). */
@Serializable
data class ReportedProduct(
    val productId: Long, val name: String, val brand: String? = null, val ean: String? = null, val imageUrl: String? = null,
    val currentDiet: Diet, val currentPriceCents: Int? = null,
    /** Anzahl verschiedener Personen mit offener Meldung */
    val distinctUsers: Int,
    val byType: Map<ReportType, Int>,
    val thresholdReached: Boolean,
    val reports: List<ReportInfo>,
)
