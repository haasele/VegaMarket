package dev.haasele.veganmarket.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EanAndEvidenceTest {
    @Test fun validEan13() = assertEquals("4006381333931", Ean.normalize("4006381333931"))
    @Test fun upcAGetsLeadingZero() = assertEquals("0036000291452", Ean.normalize("036000291452"))
    @Test fun ean8() = assertEquals("96385074", Ean.normalize("96385074"))
    @Test fun badChecksumRejected() = assertNull(Ean.normalize("4006381333932"))
    @Test fun garbageRejected() { assertNull(Ean.normalize("abc")); assertNull(Ean.normalize(null)); assertNull(Ean.normalize("12345")) }
    @Test fun formattedInput() = assertEquals("4006381333931", Ean.normalize("4006 3813-33931"))

    private fun c(d: Diet, conf: Double = 0.8) = Classification(d, conf, "Titel")

    @Test fun negativeEvidenceAlwaysDowngradesVegan() {
        val r = IngredientEvidence.refine(c(Diet.VEGAN), IngredientVerdict.NOT_VEGAN, reliable = false)
        assertEquals(Diet.UNKNOWN, r.diet) // nie "vegan" bei Widerspruch
    }
    @Test fun positiveVeganNeedsReliableIngredients() {
        assertEquals(Diet.UNKNOWN, IngredientEvidence.refine(c(Diet.UNKNOWN), IngredientVerdict.VEGAN, false).diet)
        val r = IngredientEvidence.refine(c(Diet.UNKNOWN), IngredientVerdict.VEGAN, true)
        assertEquals(Diet.VEGAN, r.diet)
        assertEquals(true, r.confidence >= ModeFilter.STRICT_CONFIDENCE)
    }
    @Test fun meatTitleButVeganIngredientsIsConflict() =
        assertEquals(Diet.UNKNOWN, IngredientEvidence.refine(c(Diet.ANIMAL), IngredientVerdict.VEGAN, true).diet)
    @Test fun veganTitleWithEggIsOnlyVegetarian() =
        assertEquals(Diet.VEGETARIAN, IngredientEvidence.refine(c(Diet.VEGAN), IngredientVerdict.VEGETARIAN, false).diet)
    @Test fun offTags() {
        assertEquals(IngredientVerdict.VEGAN, IngredientEvidence.verdictFromOffTags("en:palm-oil-free,en:vegan,en:vegetarian"))
        assertEquals(IngredientVerdict.NOT_VEGAN, IngredientEvidence.verdictFromOffTags("en:non-vegan,en:vegetarian-status-unknown"))
        assertEquals(IngredientVerdict.NOT_VEGETARIAN, IngredientEvidence.verdictFromOffTags("en:non-vegan,en:non-vegetarian"))
        assertEquals(IngredientVerdict.UNKNOWN, IngredientEvidence.verdictFromOffTags("en:maybe-vegan,en:vegetarian-status-unknown"))
    }

    @Test fun vegetarianButVeganUnsureNeverClaimsAnimalIngredients() {
        assertEquals(IngredientVerdict.VEGETARIAN_VEGAN_UNSURE, IngredientEvidence.verdictFromOffTags("en:maybe-vegan,en:vegetarian"))
        val keep = IngredientEvidence.refine(c(Diet.VEGAN, 0.8), IngredientVerdict.VEGETARIAN_VEGAN_UNSURE, true)
        assertEquals(Diet.VEGAN, keep.diet); assertEquals(0.8, keep.confidence) // Titel-Einstufung bleibt unverändert
        assertEquals(Diet.VEGETARIAN, IngredientEvidence.refine(c(Diet.UNKNOWN), IngredientVerdict.VEGETARIAN_VEGAN_UNSURE, true).diet)
    }
}
