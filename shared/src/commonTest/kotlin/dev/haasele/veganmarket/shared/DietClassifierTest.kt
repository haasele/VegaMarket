package dev.haasele.veganmarket.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DietClassifierTest {

    private fun diet(title: String, desc: String? = null, brand: String? = null, cat: String? = null) =
        DietClassifier.classify(title, desc, brand, cat)

    private fun assertDiet(expected: Diet, title: String, brand: String? = null, cat: String? = null) {
        val c = diet(title, brand = brand, cat = cat)
        assertEquals(expected, c.diet, "„$title“ -> ${c.diet} (${c.reason})")
    }

    @Test fun animalBasics() {
        assertDiet(Diet.ANIMAL, "Hähnchenbrustfilet 1 kg")
        assertDiet(Diet.ANIMAL, "Putenbrust Aufschnitt")
        assertDiet(Diet.ANIMAL, "Rinderhack gemischt")
        assertDiet(Diet.ANIMAL, "Lachsfilet ASC")
        assertDiet(Diet.ANIMAL, "Tiefkühlpizza Salami")
        assertDiet(Diet.ANIMAL, "Bratwurst 8 Stück")
        assertDiet(Diet.ANIMAL, "Wiener Würstchen")
        assertDiet(Diet.ANIMAL, "Lammkeule")
    }

    @Test fun veganMarkerBeatsAnimalWord() {
        assertDiet(Diet.VEGAN, "Vegane Bratwurst")
        assertDiet(Diet.VEGAN, "Veganes Hack")
        assertDiet(Diet.VEGAN, "Rügenwalder Mühle Vegane Mühlen Salami")
        assertDiet(Diet.VEGAN, "Hafer-Milch Barista")
        assertDiet(Diet.VEGAN, "Kokosmilch 400 ml")
        assertDiet(Diet.VEGAN, "Käsealternative Scheiben")
    }

    @Test fun vegetarian() {
        assertDiet(Diet.VEGETARIAN, "Vollmilch 3,5 % 1 l")
        assertDiet(Diet.VEGETARIAN, "Bio Eier 10 Stück")
        assertDiet(Diet.VEGETARIAN, "Butterkeks")
        assertDiet(Diet.VEGETARIAN, "Vegetarische Bratwurst")
        assertDiet(Diet.VEGETARIAN, "Tofu-Bratwurst")
        assertDiet(Diet.VEGETARIAN, "Eis am Stiel Vanille")
        assertDiet(Diet.VEGETARIAN, "Gouda jung")
    }

    @Test fun hardCheeseWithAnimalRennetIsNotConfident() {
        val c = diet("Parmesan gerieben")
        assertEquals(Diet.VEGETARIAN, c.diet)
        assertTrue(c.confidence < ModeFilter.MIN_CONFIDENCE)
    }

    @Test fun plantProduce() {
        assertDiet(Diet.VEGAN, "Bio Fleischtomaten 500 g")
        assertDiet(Diet.VEGAN, "Eisbergsalat")
        assertDiet(Diet.VEGAN, "Erdnussbutter crunchy")
        assertDiet(Diet.VEGAN, "Bananen")
        assertDiet(Diet.VEGAN, "Wassereis")
        assertDiet(Diet.VEGAN, "Basmati Reis 1 kg")
        assertDiet(Diet.VEGAN, "Räuchertofu")
        assertDiet(Diet.VEGAN, "Weintrauben kernlos")
    }

    @Test fun falsePositivesStayHarmless() {
        assertEquals(Diet.UNKNOWN, diet("Preisknaller des Monats").diet)
        assertDiet(Diet.UNKNOWN, "Apfelstrudel")
        assertDiet(Diet.UNKNOWN, "Kartoffelsalat")
        assertDiet(Diet.UNKNOWN, "Flammkuchen")
        assertDiet(Diet.UNKNOWN, "Pizza Margherita")
        assertDiet(Diet.UNKNOWN, "Kaugummi")
        assertDiet(Diet.UNKNOWN, "Kabeljau-frei Überraschung".replace("Kabeljau-frei ", ""))
    }

    @Test fun gelatineSweetsAreProbablyAnimal() {
        val c = diet("Haribo Goldbären")
        assertEquals(Diet.ANIMAL, c.diet)
        assertTrue(c.confidence < ModeFilter.STRICT_CONFIDENCE + 0.11)
    }

    @Test fun nonFood() {
        assertDiet(Diet.NON_FOOD, "Katzenfutter mit Huhn")
        assertDiet(Diet.NON_FOOD, "Sonnenmilch LSF 30")
        assertDiet(Diet.NON_FOOD, "Akkuschrauber Set")
        assertDiet(Diet.NON_FOOD, "Irgendwas mit Lachs", cat = "Haushalt & Drogerie")
        assertDiet(Diet.ANIMAL, "Kabeljaufilet")
    }

    @Test fun likelyVeganIsNotStrict() {
        val c = diet("Spaghetti 500 g")
        assertEquals(Diet.VEGAN, c.diet)
        assertTrue(c.confidence < ModeFilter.STRICT_CONFIDENCE)
        assertTrue(c.confidence >= ModeFilter.MIN_CONFIDENCE)
    }

    private fun offer(title: String): Offer {
        val c = diet(title)
        return Offer(
            id = title, retailer = Retailer.LIDL, title = title, validFrom = "2026-12-07", validTo = "2026-12-12",
            diet = c.diet, confidence = c.confidence, reason = c.reason,
        )
    }

    @Test fun modes() {
        val offers = listOf("Bananen", "Spaghetti 500 g", "Vollmilch", "Rinderhack", "Pizza Margherita", "Katzenfutter").map(::offer)

        val (all, _) = ModeFilter.apply(offers, ViewMode.ALL, false)
        assertEquals(6, all.size)

        val (veg, vegHidden) = ModeFilter.apply(offers, ViewMode.VEGETARIAN, false)
        assertEquals(listOf("Bananen", "Spaghetti 500 g", "Vollmilch"), veg.map { it.title })
        assertEquals(3, vegHidden)

        val (vegan, veganHidden) = ModeFilter.apply(offers, ViewMode.VEGAN, false)
        assertEquals(listOf("Bananen", "Spaghetti 500 g"), vegan.map { it.title })
        assertEquals(4, veganHidden)

        val (withUnclear, _) = ModeFilter.apply(offers, ViewMode.VEGAN, true)
        assertTrue(withUnclear.any { it.title == "Pizza Margherita" })

        val (only, onlyHidden) = ModeFilter.apply(offers, ViewMode.VEGAN_ONLY, true)
        assertEquals(listOf("Bananen"), only.map { it.title })
        assertEquals(0, onlyHidden)
    }
}
