package dev.haasele.veganmarket.server

import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OffCatalogTest {
    private val cols = listOf("code", "product_name", "brands", "countries_tags", "image_small_url", "ingredients_analysis_tags", "ingredients_text", "states_tags", "labels_tags")
    private fun row(vararg v: String) = v.joinToString("\t")
    private fun gz(vararg lines: String) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(lines.joinToString("\n").toByteArray()) } }.toByteArray()

    private fun catalog(): OffCatalog {
        val db = java.io.File.createTempFile("off-test", ".db").also { it.deleteOnExit() }
        return OffCatalog(db.path).also {
            val n = it.import(gz(
                cols.joinToString("\t"),
                row("1", "Hafer Barista Edition", "Oatly", "en:germany,en:france", "https://img/oatly.200.jpg", "en:vegan", "Hafer, Wasser", "en:ingredients-completed,en:photos-uploaded", "en:the-vegan-society"),
                row("2", "Haferdrink", "Alpro", "en:germany", "https://img/alpro.200.jpg", "en:vegan", "Hafer", "", ""),
                row("3", "Oat Drink", "Oatly", "en:france", "https://img/fr.200.jpg", "en:vegan", "", ""), // nicht Deutschland
                row("4", "Banane", "X", "en:germany", "", "en:vegan", "Banane", "", ""), // kein Foto: bleibt für EAN-Suche im Katalog
            ).inputStream())
            assertEquals(3, n)
        }
    }

    @Test
    fun importKeepsOnlyGermanProducts() = assertEquals(3, catalog().count())

    @Test
    fun lookupByEanReturnsIngredientsAndStatus() {
        val p = catalog().byEan("1")!!
        assertEquals("Hafer, Wasser", p.ingredients)
        assertEquals(true, p.ingredientsCompleted)
        assertEquals("en:the-vegan-society", p.labels)
        assertEquals(false, catalog().byEan("2")!!.ingredientsCompleted)
        assertNull(catalog().byEan("999"))
    }

    @Test
    fun productsWithoutPhotoAreNotUsedForTitleSearch() = runBlocking {
        assertNull(LocalImageResolver(catalog()).resolve("Banane", "X"))
    }

    @Test
    fun findsOatlyViaRelaxedSearch() = runBlocking {
        // "Haferdrink Barista" heißt im Katalog "Hafer Barista Edition": nur die gelockerte Suche (Marke + Hauptwort) findet es
        assertEquals("https://img/oatly.400.jpg", LocalImageResolver(catalog()).resolve("Haferdrink Barista", "Oatly"))
    }

    @Test
    fun ignoresProductsFromOtherCountries() = runBlocking {
        assertNull(LocalImageResolver(catalog()).resolve("Oat Drink", "Oatly"))
    }

    @Test
    fun noWrongBrand() = runBlocking {
        val r = LocalImageResolver(catalog())
        assertNull(r.resolve("Haferdrink", "Dennree"))
    }
}
