package dev.haasele.veganmarket.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReasonsTest {
    @Test fun rendersBothLanguages() {
        val r = Reasons.key("plant_product", "banane")
        assertEquals("Plant-based product (“banane”)", Reasons.render(r, Lang.EN))
        assertEquals("Pflanzliches Produkt („banane“)", Reasons.render(r, Lang.DE))
    }
    @Test fun freeTextAndUnknownKeysPassThrough() {
        assertEquals("Titel", Reasons.render("Titel", Lang.EN))
        assertEquals("~gibt_es_nicht|x", Reasons.render("~gibt_es_nicht|x", Lang.DE))
    }
    @Test fun aiSetLocalizesTheDietWord() {
        assertEquals("AI check with a cited source: animal-based", Reasons.render(Reasons.key("ai_set", "animal"), Lang.EN))
        assertEquals("KI-Prüfung mit Quellenbeleg: vegetarisch", Reasons.render(Reasons.key("ai_set", "vegetarian"), Lang.DE))
    }
    @Test fun everyClassifierOutcomeIsTranslatable() {
        val titles = listOf("Bio Bananen", "Hähnchenbrustfilet", "Vollmilch 3,5 %", "Vegane Bratwurst", "Gouda jung", "Haferdrink", "Pizza Margherita",
            "Akkuschrauber Set", "Spaghetti", "Tofu Bratwurst", "Veganer Joghurt", "Parmesan", "Katzenfutter", "Haribo Goldbären", "Rindersteak", "Vegetarische Frikadelle")
        titles.forEach { t ->
            val c = DietClassifier.classify(t, null, null, null)
            listOf(Lang.EN, Lang.DE).forEach { l ->
                val text = Reasons.render(c.reason, l)
                assertFalse(text.startsWith("~"), "„$t“: Schlüssel ohne Übersetzung ${c.reason}")
                assertTrue(text.isNotBlank())
            }
        }
    }
    @Test fun noGermanLeaksIntoEnglish() {
        val en = Reasons.render(Reasons.key("ing_veg_dairy"), Lang.EN)
        assertFalse(en.contains("Zutaten")); assertTrue(en.contains("vegetarian"))
    }
}
