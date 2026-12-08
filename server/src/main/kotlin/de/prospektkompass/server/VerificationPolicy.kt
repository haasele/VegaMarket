package de.prospektkompass.server

import de.prospektkompass.shared.Diet
import de.prospektkompass.shared.Verification

/**
 * Entscheidet rein deterministisch (ohne KI), was aus einer KI-Aussage in der Datenbank wird.
 * Die KI liefert nur Behauptungen; "geprüft" gibt es erst mit Quellenbeleg, dessen Zitat auf der Seite tatsächlich steht.
 * Grundsatz (Sicherheit vor Vollständigkeit):
 *  - Widerspricht die KI einem "vegan"/"vegetarisch" ohne Beleg, wird das Produkt "unklar" (nie stillschweigend vegan).
 *  - Eine Lockerung ("doch vegan") braucht Beleg UND hohe Sicherheit.
 */
object VerificationPolicy {
    class Stored(
        val diet: Diet, val confidence: Double, val dietVerification: Verification,
        val ingredients: String?, val ingredientsVerification: Verification, val imageUrl: String?,
    )

    class Ai(
        val diet: Diet?, val confidence: Double, val imageMatches: Boolean?,
        val ingredientsConfirmed: Boolean?, val officialIngredients: String?, val aliases: List<String>,
    )

    /** Ergebnis der automatischen Quellenprüfung. */
    class Evidence(val dietQuotesFound: Int, val ingredientsTextFound: Boolean)

    class Outcome(
        val diet: Diet, val confidence: Double, val reason: String, val dietVerification: Verification,
        val ingredients: String?, val ingredientsVerification: Verification,
        val imageUrl: String?, val imageVerification: Verification,
        val aliases: List<String>,
    )

    private fun rank(d: Diet) = when (d) { Diet.VEGAN -> 0; Diet.VEGETARIAN -> 1; Diet.ANIMAL -> 2; else -> -1 }
    private const val CONFIRMED = 0.95
    private const val ACCEPTED = 0.93

    fun decide(s: Stored, ai: Ai, ev: Evidence): Outcome {
        var diet = s.diet; var conf = s.confidence; var dv = s.dietVerification
        var reason = "" // leer = vorhandenen Grund beibehalten
        val aiDiet = ai.diet?.takeIf { rank(it) >= 0 && ai.confidence >= 0.6 }
        val cited = ev.dietQuotesFound >= 1

        if (aiDiet != null) when {
            aiDiet == s.diet -> if (cited) {
                dv = Verification.VERIFIED; conf = maxOf(s.confidence, CONFIRMED); reason = "KI-Prüfung mit Quellenbeleg bestätigt"
            }
            rank(s.diet) < 0 /* bisher unklar */ -> if (cited && ai.confidence >= 0.9) {
                diet = aiDiet; dv = Verification.VERIFIED; conf = ACCEPTED; reason = "KI-Prüfung mit Quellenbeleg: ${label(aiDiet)}"
            }
            rank(aiDiet) > rank(s.diet) -> // KI ist strenger als der bisherige Stand
                if (cited && ai.confidence >= 0.8) {
                    diet = aiDiet; dv = Verification.VERIFIED; conf = ACCEPTED; reason = "KI-Prüfung mit Quellenbeleg: ${label(aiDiet)}"
                } else {
                    diet = Diet.UNKNOWN; dv = Verification.DISPUTED; conf = 0.5
                    reason = "Prüfung widerspricht der bisherigen Einstufung (kein Quellenbeleg) – bitte Packung prüfen"
                }
            else -> // KI wäre lockerer: nur mit Beleg und hoher Sicherheit übernehmen
                if (cited && ai.confidence >= 0.9) {
                    diet = aiDiet; dv = Verification.VERIFIED; conf = ACCEPTED; reason = "KI-Prüfung mit Quellenbeleg: ${label(aiDiet)}"
                } else dv = Verification.DISPUTED // bisheriger (strengerer) Stand bleibt
        }

        // Zutaten
        var ing = s.ingredients; var iv = s.ingredientsVerification
        val official = ai.officialIngredients?.takeIf { it.isNotBlank() }
        when {
            ev.ingredientsTextFound && official != null && ProductStore.norm(official) != ProductStore.norm(s.ingredients.orEmpty()) -> {
                ing = official; iv = Verification.VERIFIED
            }
            ev.ingredientsTextFound && (ai.ingredientsConfirmed == true || (official != null)) -> iv = Verification.VERIFIED
            ai.ingredientsConfirmed == false && s.ingredients != null -> iv = Verification.DISPUTED
        }

        // Foto
        val img = s.imageUrl
        val imv = when {
            img == null -> Verification.UNVERIFIED
            ai.imageMatches == true -> Verification.VERIFIED
            ai.imageMatches == false -> Verification.REJECTED
            else -> Verification.UNVERIFIED
        }
        return Outcome(diet, conf, reason, dv, ing, iv, img, imv, ai.aliases.filter { cited && it.isNotBlank() && it.length <= 80 })
    }

    private fun label(d: Diet) = when (d) { Diet.VEGAN -> "vegan"; Diet.VEGETARIAN -> "vegetarisch"; Diet.ANIMAL -> "tierisch"; else -> "unklar" }
}
