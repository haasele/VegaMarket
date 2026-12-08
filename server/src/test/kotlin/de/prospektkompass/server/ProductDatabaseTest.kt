package de.prospektkompass.server

import de.prospektkompass.shared.*
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class ProductDatabaseTest {
    private fun newStore(): ProductStore {
        Db("jdbc:sqlite:" + java.io.File.createTempFile("pdb", ".db").also { it.deleteOnExit() }.absolutePath)
        return ProductStore()
    }

    private fun offer(
        id: String = "o1", title: String = "Haferdrink Barista", brand: String? = "Oatly", ean: String? = "7394376616228",
        price: Int = 149, from: String = "2026-12-01", retailer: Retailer = Retailer.EDEKA, diet: Diet = Diet.VEGAN, conf: Double = 0.93,
        img: String? = "https://img/a.jpg", ingredients: String? = "Wasser, Hafer",
    ) = Offer(
        id, retailer, title, brand = brand, priceCents = price, validFrom = from, validTo = "2026-12-06",
        imageUrl = img, diet = diet, confidence = conf, reason = "Titel", ean = ean, ingredients = ingredients,
    )

    @Test
    fun sameProductAcrossRetailersAndWeeksIsOneProductWithPriceHistory() {
        val s = newStore()
        val a = s.ingest(offer(retailer = Retailer.EDEKA, price = 149, from = "2026-12-01"))
        val b = s.ingest(offer(id = "o2", retailer = Retailer.REWE, price = 139, from = "2026-12-01", title = "Oatly Hafer Barista"))
        val c = s.ingest(offer(id = "o3", retailer = Retailer.EDEKA, price = 129, from = "2026-12-08"))
        s.ingest(offer(retailer = Retailer.EDEKA, price = 149, from = "2026-12-01")) // Wiederholung: kein Duplikat
        assertEquals(1, s.productCount())
        assertEquals(a.productId, b.productId); assertEquals(a.productId, c.productId)
        val d = s.detail(a.productId!!)!!
        assertEquals(3, d.priceHistory.size)
        assertTrue("Oatly Hafer Barista" in d.alternativeNames, "ähnliche Namen werden gesammelt: ${d.alternativeNames}")
    }

    @Test
    fun withoutEanSameNormalizedNameMatches_differentNamesDoNot() {
        val s = newStore()
        val a = s.ingest(offer(ean = null, title = "Bio Bananen", brand = null))
        val b = s.ingest(offer(id = "x", ean = null, title = "BIO  bananen!", brand = null))
        val c = s.ingest(offer(id = "y", ean = null, title = "Bio Bananen Chips", brand = null))
        assertEquals(a.productId, b.productId)
        assertNotEquals(a.productId, c.productId) // nie zusammenführen, wenn unsicher
    }

    @Test
    fun conflictingEansNeverMerge() {
        val s = newStore()
        val a = s.ingest(offer(ean = "4006381333931", title = "Pudding", brand = "X"))
        val b = s.ingest(offer(id = "z", ean = "4000000000006", title = "Pudding", brand = "X"))
        assertNotEquals(a.productId, b.productId)
    }

    @Test
    fun verifiedDataIsNotOverwrittenByLaterUnverifiedIngest() {
        val s = newStore()
        val pid = s.ingest(offer()).productId!!
        s.applyOutcome(pid, "m", VerificationPolicy.Outcome(Diet.VEGETARIAN, 0.93, "KI-Prüfung", Verification.VERIFIED, null, Verification.UNVERIFIED, "https://img/a.jpg", Verification.VERIFIED, emptyList()), "ok", emptyList())
        val again = s.ingest(offer(diet = Diet.VEGAN, conf = 0.99)) // neuer Prospekt behauptet wieder "vegan"
        assertEquals(Diet.VEGETARIAN, again.diet)
        assertTrue(again.dietVerified); assertTrue(again.imageVerified)
    }

    @Test
    fun rejectedImageIsNotServedAndFallsBackToIllustration() {
        val s = newStore()
        val pid = s.ingest(offer()).productId!!
        s.applyOutcome(pid, "m", VerificationPolicy.Outcome(Diet.VEGAN, 0.93, "", Verification.UNVERIFIED, null, Verification.UNVERIFIED, "https://img/a.jpg", Verification.REJECTED, emptyList()), "x", emptyList())
        assertNull(s.ingest(offer()).imageUrl)
    }
}
