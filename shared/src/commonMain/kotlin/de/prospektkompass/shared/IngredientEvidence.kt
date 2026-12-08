package de.prospektkompass.shared

/** Ergebnis der Zutatenanalyse eines Produktkatalogs (Open Food Facts: ingredients_analysis_tags). */
enum class IngredientVerdict {
    VEGAN,
    /** vegetarisch, enthält aber sicher Tierisches (Milch, Ei, Honig …) */
    VEGETARIAN,
    /** vegetarisch bestätigt, ob vegan ist unsicher (z. B. unbekannte Zutat) */
    VEGETARIAN_VEGAN_UNSURE,
    NOT_VEGAN,
    NOT_VEGETARIAN,
    UNKNOWN,
}

/**
 * Verbindet die Titel-Einstufung mit Zutatenwissen aus dem Katalog. Grundsatz (asymmetrisch, wie bei Open Food Facts):
 *  - Negative Belege (enthält Tierisches) gelten immer – eine einzige tierische Zutat reicht.
 *  - Positive Belege ("vegan") gelten nur, wenn die Zutatenliste als vollständig markiert ist (`reliable`).
 *  - Widersprüche zwischen Titel und Zutaten ergeben "unklar", nie "vegan".
 */
object IngredientEvidence {
    const val CONFIRMED = 0.93

    fun refine(base: Classification, verdict: IngredientVerdict, reliable: Boolean): Classification {
        fun by(d: Diet, c: Double, why: String) = Classification(d, c, "Zutatenliste (Open Food Facts): $why")
        val conflict = Classification(Diet.UNKNOWN, 0.5, "Titel und Zutatenliste widersprechen sich – bitte Packung prüfen")
        return when (verdict) {
            IngredientVerdict.UNKNOWN -> base
            IngredientVerdict.NOT_VEGETARIAN -> when (base.diet) {
                Diet.ANIMAL -> by(Diet.ANIMAL, CONFIRMED, "enthält nicht-vegetarische Zutaten (z. B. Gelatine, Fleisch, Fisch)")
                Diet.VEGAN -> conflict
                Diet.NON_FOOD -> base
                else -> by(Diet.ANIMAL, 0.9, "enthält nicht-vegetarische Zutaten (z. B. Gelatine, Fleisch, Fisch)")
            }
            IngredientVerdict.NOT_VEGAN -> when (base.diet) {
                Diet.VEGAN -> conflict // Titel sagt vegan, Zutaten nicht
                Diet.UNKNOWN -> by(Diet.UNKNOWN, 0.5, "nicht vegan, vegetarisch ungeklärt")
                else -> base
            }
            IngredientVerdict.VEGETARIAN -> when (base.diet) {
                Diet.VEGETARIAN -> if (reliable) by(Diet.VEGETARIAN, CONFIRMED, "vegetarisch (enthält Milch/Ei/Honig)") else base
                Diet.VEGAN -> by(Diet.VEGETARIAN, 0.9, "enthält tierische Zutaten (z. B. Milch/Ei), aber kein Fleisch")
                Diet.UNKNOWN -> if (reliable) by(Diet.VEGETARIAN, 0.9, "vegetarisch") else base
                else -> if (base.diet == Diet.ANIMAL) conflict else base
            }
            IngredientVerdict.VEGETARIAN_VEGAN_UNSURE -> when (base.diet) {
                // vegan bleibt offen: Titel-Einstufung nicht verändern; nur Lücken füllen
                Diet.UNKNOWN -> if (reliable) by(Diet.VEGETARIAN, 0.85, "vegetarisch (vegan nicht sicher)") else base
                Diet.ANIMAL -> conflict
                else -> base
            }
            IngredientVerdict.VEGAN -> when {
                !reliable -> base // positive Aussage ohne vollständige Zutaten: nicht vertrauen
                base.diet == Diet.VEGAN || base.diet == Diet.UNKNOWN -> by(Diet.VEGAN, CONFIRMED, "alle Zutaten pflanzlich")
                base.diet == Diet.NON_FOOD -> base
                else -> conflict
            }
        }
    }

    /** Übersetzt ein Open-Food-Facts-`ingredients_analysis_tags`-Feld (kommagetrennt). */
    fun verdictFromOffTags(tags: String): IngredientVerdict {
        val t = tags.split(',').map { it.trim() }.toSet()
        return when {
            "en:non-vegetarian" in t -> IngredientVerdict.NOT_VEGETARIAN
            "en:vegan" in t -> IngredientVerdict.VEGAN
            "en:vegetarian" in t && "en:non-vegan" in t -> IngredientVerdict.VEGETARIAN
            "en:vegetarian" in t -> IngredientVerdict.VEGETARIAN_VEGAN_UNSURE
            "en:non-vegan" in t -> IngredientVerdict.NOT_VEGAN
            else -> IngredientVerdict.UNKNOWN // inkl. maybe-vegan / *-status-unknown
        }
    }
}
