package de.prospektkompass.shared

/** Siegel-Angaben aus Produktkatalogen (Open Food Facts `labels_tags`). */
object VeganLabels {
    /** Unabhängig kontrollierte Zertifikate (V-Label, Vegan Society, EVU …). */
    private val SEALS = setOf(
        "en:european-vegetarian-union-vegan", "en:v-label-international-vegan", "en:v-label-vegan", "en:v-label-vegan-international",
        "en:the-vegan-society", "en:vegan-society", "en:vegan-society-trademark", "en:vegan-trademark",
        "de:veganblume", "en:vegan-flower", "en:certified-vegan", "en:vegan-action", "de:veganes-siegel",
        "en:vegan-society-germany", "de:vegan-label-der-vegan-society-deutschland", "en:vegan-certified",
        "de:v-label-international-vegan", "de:vegan-society-vegan-logo", "en:eve-vegan", "en:veganok", "en:vegetarian-society-approved-vegan",
        "it:vegan-cert", "en:vegecert-certified-vegan", "en:europäische-vegetarierunion-vegan", "en:vegan-european-vegetarian-union",
    )
    /** Angabe des Herstellers ("vegan" auf der Packung) – kein unabhängiger Beleg. */
    private const val CLAIM = "en:vegan"

    private fun tags(labels: String) = labels.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    fun hasVeganSeal(labels: String): Boolean = tags(labels).any { it in SEALS }
    fun hasVeganClaim(labels: String): Boolean = CLAIM in tags(labels)
}

/**
 * Gegenprüfung ohne KI: stimmen unabhängige Quellen überein?
 *  - Unabhängig sind: (a) Vegan-Siegel einer Kontrollstelle, (b) Zutatenanalyse der vollständigen Zutatenliste.
 *  - "vegan" gilt als gegengeprüft, wenn Siegel UND Zutatenanalyse "vegan" sagen.
 *  - Sagt eine Quelle vegan (Siegel/Herstellerangabe), die Zutaten aber nicht, ist das ein Widerspruch (Datenfehler auf einer Seite).
 */
object Corroboration {
    enum class Result { CONFIRMED_VEGAN, CONFLICT, NONE }

    class Outcome(val result: Result, val explanation: String)

    fun check(labels: String, verdict: IngredientVerdict, ingredientsReliable: Boolean): Outcome {
        val seal = VeganLabels.hasVeganSeal(labels)
        val claim = VeganLabels.hasVeganClaim(labels)
        val ingredientsSayNotVegan = verdict == IngredientVerdict.NOT_VEGAN || verdict == IngredientVerdict.NOT_VEGETARIAN ||
            verdict == IngredientVerdict.VEGETARIAN
        return when {
            (seal || claim) && ingredientsSayNotVegan ->
                Outcome(Result.CONFLICT, "Vegan-Angabe/Siegel und Zutatenliste widersprechen sich – bitte Packung prüfen")
            seal && verdict == IngredientVerdict.VEGAN && ingredientsReliable ->
                Outcome(Result.CONFIRMED_VEGAN, "Vegan-Siegel und Zutatenanalyse stimmen überein")
            else -> Outcome(Result.NONE, "")
        }
    }
}
