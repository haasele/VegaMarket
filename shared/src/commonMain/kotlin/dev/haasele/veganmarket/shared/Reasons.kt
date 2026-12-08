package dev.haasele.veganmarket.shared

enum class Lang { EN, DE }

/**
 * Sprachneutrale Begründungen. Der Server speichert/liefert nur einen Schlüssel (`~key|arg`); die App stellt ihn in der
 * Sprache des Nutzers dar. Freitext (z. B. von der KI) enthält kein führendes `~` und wird unverändert angezeigt.
 */
object Reasons {
    fun key(k: String, arg: String? = null): String = "~$k" + (arg?.let { "|$it" } ?: "")

    fun render(encoded: String, lang: Lang): String {
        if (!encoded.startsWith("~")) return encoded
        val k = encoded.substring(1).substringBefore('|')
        val a = encoded.substringAfter('|', "")
        val t = TEXTS[k] ?: return encoded
        return (if (lang == Lang.DE) t.second else t.first).replace("{a}", dietWord(a, lang).takeIf { k == "ai_set" } ?: a)
    }

    private fun dietWord(a: String, lang: Lang) = when (a) {
        "vegan" -> if (lang == Lang.DE) "vegan" else "vegan"
        "vegetarian" -> if (lang == Lang.DE) "vegetarisch" else "vegetarian"
        "animal" -> if (lang == Lang.DE) "tierisch" else "animal-based"
        else -> if (lang == Lang.DE) "unklar" else "unclear"
    }

    /** key -> (English, Deutsch); {a} wird durch das Argument ersetzt. */
    private val TEXTS: Map<String, Pair<String, String>> = mapOf(
        // Titel-Klassifizierung
        "nonfood_category" to ("Category “{a}” is not food" to "Kategorie „{a}“ ist kein Lebensmittel"),
        "nonfood" to ("Not food (“{a}”)" to "Kein Lebensmittel („{a}“)"),
        "vegan_label" to ("Labelled vegan/plant-based (“{a}”)" to "Als vegan/pflanzlich gekennzeichnet („{a}“)"),
        "meat_substitute" to ("Meat/sausage substitute (“{a}”), vegan not confirmed" to "Fleisch-/Wurstersatz („{a}“), vegan nicht bestätigt"),
        "veg_label" to ("Labelled vegetarian (“{a}”), vegan not confirmed" to "Als vegetarisch gekennzeichnet („{a}“), vegan nicht bestätigt"),
        "plant_alt" to ("Plant-based alternative (“{a}”)" to "Pflanzliche Alternative („{a}“)"),
        "plant_base_meat_name" to ("Plant-based (“{a}”) with a meat name, vegan not confirmed" to "Pflanzliche Basis („{a}“) mit Fleischname, vegan nicht bestätigt"),
        "animal" to ("Contains animal term (“{a}”)" to "Enthält tierischen Begriff („{a}“)"),
        "hard_cheese" to ("Hard cheese (“{a}”): traditionally made with animal rennet" to "Hartkäse („{a}“): traditionell mit tierischem Lab"),
        "dairy_egg_honey" to ("Contains milk/egg/honey term (“{a}”)" to "Enthält Milch-/Ei-/Honig-Begriff („{a}“)"),
        "processed" to ("Processed product (“{a}”): ingredients needed" to "Verarbeitetes Produkt („{a}“): Zutaten nötig"),
        "plant_product" to ("Plant-based product (“{a}”)" to "Pflanzliches Produkt („{a}“)"),
        "mostly_vegan" to ("Usually vegan (“{a}”), check the ingredient list" to "Meist vegan („{a}“), Zutatenliste prüfen"),
        // Zutatenanalyse (Open Food Facts)
        "ing_nonveg" to ("Ingredient list (Open Food Facts): contains non-vegetarian ingredients (e.g. gelatine, meat, fish)" to "Zutatenliste (Open Food Facts): enthält nicht-vegetarische Zutaten (z. B. Gelatine, Fleisch, Fisch)"),
        "ing_notvegan_unknown" to ("Ingredient list (Open Food Facts): not vegan, vegetarian status unclear" to "Zutatenliste (Open Food Facts): nicht vegan, vegetarisch ungeklärt"),
        "ing_veg_dairy" to ("Ingredient list (Open Food Facts): vegetarian (contains milk/egg/honey)" to "Zutatenliste (Open Food Facts): vegetarisch (enthält Milch/Ei/Honig)"),
        "ing_veg_has_animal" to ("Ingredient list (Open Food Facts): contains animal ingredients (e.g. milk/egg), but no meat" to "Zutatenliste (Open Food Facts): enthält tierische Zutaten (z. B. Milch/Ei), aber kein Fleisch"),
        "ing_vegetarian" to ("Ingredient list (Open Food Facts): vegetarian" to "Zutatenliste (Open Food Facts): vegetarisch"),
        "ing_veg_unsure" to ("Ingredient list (Open Food Facts): vegetarian (vegan not certain)" to "Zutatenliste (Open Food Facts): vegetarisch (vegan nicht sicher)"),
        "ing_all_plant" to ("Ingredient list (Open Food Facts): all ingredients are plant-based" to "Zutatenliste (Open Food Facts): alle Zutaten pflanzlich"),
        "conflict_title_ing" to ("Title and ingredient list contradict each other – please check the package" to "Titel und Zutatenliste widersprechen sich – bitte Packung prüfen"),
        // Gegenprüfung / KI
        "seal_confirmed" to ("Vegan seal and ingredient analysis agree" to "Vegan-Siegel und Zutatenanalyse stimmen überein"),
        "seal_conflict" to ("Vegan claim/seal and ingredient list contradict each other – please check the package" to "Vegan-Angabe/Siegel und Zutatenliste widersprechen sich – bitte Packung prüfen"),
        "ai_confirmed" to ("AI check confirmed, with a cited source" to "KI-Prüfung mit Quellenbeleg bestätigt"),
        "ai_set" to ("AI check with a cited source: {a}" to "KI-Prüfung mit Quellenbeleg: {a}"),
        "ai_disputed" to ("The check contradicts the previous classification (no source) – please check the package" to "Prüfung widerspricht der bisherigen Einstufung (kein Quellenbeleg) – bitte Packung prüfen"),
        // Wer hat bestätigt
        "by_seal" to ("Vegan seal + ingredient analysis" to "Vegan-Siegel + Zutatenanalyse"),
        "by_admin" to ("Administrator review" to "Prüfung durch Administrator"),
        "admin_set" to ("Set by an administrator" to "Von einem Administrator festgelegt"),
        "by_ai" to ("AI check ({a}) with a cited source" to "KI-Prüfung ({a}) mit Quellenbeleg"),
    )
}
