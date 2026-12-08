package dev.haasele.veganmarket.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CorroborationTest {
    @Test fun sealsAreRecognizedClaimIsNotASeal() {
        assertTrue(VeganLabels.hasVeganSeal("en:organic,en:european-vegetarian-union-vegan"))
        assertTrue(VeganLabels.hasVeganSeal("en:The-Vegan-Society"))
        assertTrue(VeganLabels.hasVeganSeal("en:veganok"))
        assertFalse(VeganLabels.hasVeganSeal("en:v-label-international")) // allgemeines V-Label (auch vegetarisch) ist kein Vegan-Siegel
        assertFalse(VeganLabels.hasVeganSeal("en:vegan"))
        assertTrue(VeganLabels.hasVeganClaim("en:vegan"))
        assertFalse(VeganLabels.hasVeganSeal("en:vegetarian,en:organic"))
    }
    @Test fun sealPlusReliableVeganIngredientsConfirms() =
        assertEquals(Corroboration.Result.CONFIRMED_VEGAN, Corroboration.check("en:the-vegan-society", IngredientVerdict.VEGAN, true).result)
    @Test fun sealWithoutReliableIngredientsDoesNotConfirm() =
        assertEquals(Corroboration.Result.NONE, Corroboration.check("en:the-vegan-society", IngredientVerdict.VEGAN, false).result)
    @Test fun manufacturerClaimAloneNeverConfirms() =
        assertEquals(Corroboration.Result.NONE, Corroboration.check("en:vegan", IngredientVerdict.VEGAN, true).result)
    @Test fun veganSealButNonVeganIngredientsIsConflict() {
        assertEquals(Corroboration.Result.CONFLICT, Corroboration.check("en:vegan", IngredientVerdict.NOT_VEGAN, true).result)
        assertEquals(Corroboration.Result.CONFLICT, Corroboration.check("en:the-vegan-society", IngredientVerdict.VEGETARIAN, false).result)
    }
    @Test fun noLabelsNothing() =
        assertEquals(Corroboration.Result.NONE, Corroboration.check("", IngredientVerdict.NOT_VEGAN, true).result)
}
