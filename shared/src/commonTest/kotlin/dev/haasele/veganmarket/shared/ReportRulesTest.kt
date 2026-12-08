package dev.haasele.veganmarket.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReportRulesTest {
    private fun v(r: ReportRequest) = ReportRules.validate(r)

    @Test fun categoryNeedsAConcreteDiet() {
        assertEquals("diet_required", v(ReportRequest(ReportType.WRONG_CATEGORY)))
        assertEquals("diet_required", v(ReportRequest(ReportType.WRONG_CATEGORY, suggestedDiet = Diet.NON_FOOD)))
        assertNull(v(ReportRequest(ReportType.WRONG_CATEGORY, suggestedDiet = Diet.ANIMAL)))
        assertNull(v(ReportRequest(ReportType.WRONG_CATEGORY, suggestedDiet = Diet.VEGAN, text = "steht auf der Packung")))
    }
    @Test fun priceNeedsNumberOrDescription() {
        assertEquals("price_required", v(ReportRequest(ReportType.WRONG_PRICE)))
        assertEquals("price_invalid", v(ReportRequest(ReportType.WRONG_PRICE, suggestedPriceCents = 0)))
        assertEquals("price_invalid", v(ReportRequest(ReportType.WRONG_PRICE, suggestedPriceCents = 2_000_000)))
        assertNull(v(ReportRequest(ReportType.WRONG_PRICE, suggestedPriceCents = 99)))
        assertNull(v(ReportRequest(ReportType.WRONG_PRICE, text = "Regalpreis 0,89")))
    }
    @Test fun freeTextTypesNeedText() {
        listOf(ReportType.OTHER, ReportType.WRONG_NAME, ReportType.WRONG_INGREDIENTS).forEach {
            assertEquals("text_required", v(ReportRequest(it)), it.name)
            assertEquals("text_required", v(ReportRequest(it, text = "   ")), it.name)
            assertNull(v(ReportRequest(it, text = "x")), it.name)
        }
    }
    @Test fun imageReportNeedsNothingElse() = assertNull(v(ReportRequest(ReportType.WRONG_IMAGE)))
    @Test fun textLengthIsCapped() {
        assertNull(v(ReportRequest(ReportType.OTHER, text = "x".repeat(ReportRules.MAX_TEXT))))
        assertEquals("text_too_long", v(ReportRequest(ReportType.OTHER, text = "x".repeat(ReportRules.MAX_TEXT + 1))))
    }
}
