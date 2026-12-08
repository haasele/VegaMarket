package dev.haasele.veganmarket.shared

/** Sichtbarkeitsregeln der Modi. Läuft auf dem Server, damit VEGAN_ONLY Nicht-Veganes nie ausliefert. */
object ModeFilter {
    /** Ab dieser Sicherheit gilt eine Einstufung für VEGETARIAN/VEGAN als verlässlich. */
    const val MIN_CONFIDENCE = 0.7

    /** VEGAN_ONLY zeigt nur, was (nahezu) sicher vegan ist. */
    const val STRICT_CONFIDENCE = 0.85

    fun isVisible(diet: Diet, confidence: Double, mode: ViewMode, showUnclear: Boolean): Boolean = when (mode) {
        ViewMode.ALL -> true
        ViewMode.VEGETARIAN ->
            ((diet == Diet.VEGAN || diet == Diet.VEGETARIAN) && confidence >= MIN_CONFIDENCE) ||
                (showUnclear && diet == Diet.UNKNOWN)
        ViewMode.VEGAN ->
            (diet == Diet.VEGAN && confidence >= MIN_CONFIDENCE) ||
                (showUnclear && diet == Diet.UNKNOWN)
        ViewMode.VEGAN_ONLY -> diet == Diet.VEGAN && confidence >= STRICT_CONFIDENCE
    }

    /** @return sichtbare Angebote und Anzahl ausgeblendeter (0 bei VEGAN_ONLY). */
    fun apply(offers: List<Offer>, mode: ViewMode, showUnclear: Boolean): Pair<List<Offer>, Int> {
        val visible = offers.filter { isVisible(it.diet, it.confidence, mode, showUnclear) }
        val hidden = if (mode == ViewMode.VEGAN_ONLY || mode == ViewMode.ALL) 0 else offers.size - visible.size
        return visible to hidden
    }
}
