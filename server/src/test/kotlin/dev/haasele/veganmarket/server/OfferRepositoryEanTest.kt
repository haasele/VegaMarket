package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.server.providers.OfferProvider
import dev.haasele.veganmarket.shared.*
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class OfferRepositoryEanTest {
    private fun offer(id: String, title: String, ean: String?, brand: String? = null) = RawOffer(
        id, Retailer.EDEKA, title, brand = brand, priceCents = 99, validFrom = "2000-01-01", validTo = "2999-12-31", ean = ean,
    )

    private class Provider(val offers: List<RawOffer>) : OfferProvider {
        override val name = "t"; override val retailers = setOf(Retailer.EDEKA)
        override suspend fun fetch() = offers
    }

    private val catalog = object : ProductCatalog {
        val items = mapOf(
            "4006381333931" to CatalogProduct("4006381333931", "Hafer Drink", "X", "https://img/a.400.jpg", "en:vegan", "Hafer, Wasser", true, "en:the-vegan-society"),
            "4000000000006" to CatalogProduct("4000000000006", "Pudding", "Y", "", "en:non-vegan,en:vegetarian-status-unknown", "Milch, Zucker", false, "en:vegan"),
            "4001686301326" to CatalogProduct("4001686301326", "Drink ohne Siegel", "Z", "", "en:vegan", "Wasser", true, ""),
        )
        override fun byEan(ean: String) = items[ean]
    }

    private fun run(vararg o: RawOffer): List<Offer> = runBlocking {
        OfferRepository(listOf(Provider(o.toList())), images = null, catalog = catalog).also { it.refresh() }.offers
    }

    @Test
    fun exactEanGivesPhotoIngredientsAndVeganConfirmation() {
        val o = run(offer("1", "Drink", "4006381333931")).single()
        assertEquals("https://img/a.400.jpg", o.imageUrl)
        assertEquals("Hafer, Wasser", o.ingredients)
        assertEquals(Diet.VEGAN, o.diet) // Titel "Drink" allein wäre unklar; Zutaten vollständig + vegan
        assertTrue(o.confidence >= ModeFilter.STRICT_CONFIDENCE)
        assertEquals("Open Food Facts", o.dataSource)
    }

    @Test
    fun nonVeganIngredientsOverrideVeganTitle() {
        val o = run(offer("2", "Vegane Pudding Creme", "4000000000006")).single()
        assertTrue(o.diet != Diet.VEGAN, "Titel sagt vegan, Zutaten nicht -> nie vegan, war ${o.diet}")
    }

    @Test
    fun invalidOrUnknownEanIsIgnored() {
        val bad = run(offer("3", "Drink", "4006381333932")).single() // falsche Prüfziffer
        assertNull(bad.ean); assertNull(bad.ingredients)
        val unknown = run(offer("4", "Drink", "5449000000996")).single() // gültig, aber nicht im Katalog
        assertEquals("5449000000996", unknown.ean); assertNull(unknown.ingredients)
    }

    @Test
    fun sealPlusIngredientAnalysisCorroboratesWithoutAi() {
        Db("jdbc:sqlite:" + java.io.File.createTempFile("corr", ".db").also { it.deleteOnExit() }.absolutePath)
        val store = ProductStore()
        val repo = OfferRepository(listOf(Provider(listOf(offer("1", "Drink", "4006381333931")))), images = null, catalog = catalog, store = store)
        runBlocking { repo.refresh() }
        val o = repo.offers.single()
        assertTrue(o.dietVerified, "Siegel + Zutatenanalyse stimmen überein -> gegengeprüft")
        assertEquals(Reasons.key("by_seal"), store.detail(o.productId!!)!!.dietVerifiedBy)
        // Herstellerangabe allein ("en:vegan") bestätigt nie
        val noSeal = OfferRepository(listOf(Provider(listOf(offer("2", "Drink ohne Siegel", "4001686301326")))), images = null, catalog = catalog, store = store)
        runBlocking { noSeal.refresh() }
        assertFalse(noSeal.offers.single().dietVerified)
    }

    @Test
    fun veganClaimButNonVeganIngredientsIsConflict() {
        Db("jdbc:sqlite:" + java.io.File.createTempFile("conf", ".db").also { it.deleteOnExit() }.absolutePath)
        val store = ProductStore()
        val repo = OfferRepository(listOf(Provider(listOf(offer("3", "Vegane Pudding Creme", "4000000000006")))), images = null, catalog = catalog, store = store)
        runBlocking { repo.refresh() }
        val o = repo.offers.single()
        assertEquals(Diet.UNKNOWN, o.diet); assertFalse(o.dietVerified)
        assertEquals(Verification.DISPUTED, store.detail(o.productId!!)!!.dietVerification)
    }
}
