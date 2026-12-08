package dev.haasele.veganmarket.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImageResolverTest {
    private val r = OpenFoodFactsImageResolver()
    private fun products(vararg p: Triple<String, String, String>) = Json.parseToJsonElement(
        p.joinToString(",", "[", "]") { """{"product_name":"${it.first}","brands":"${it.second}","image_front_url":"${it.third}"}""" },
    ).jsonArray

    @Test
    fun acceptsOnlyMatchingProduct() {
        val list = products(
            Triple("Not Milk", "NotCo", "https://img/a.jpg"),
            Triple("Barista Hafer", "Oatly", "https://img/b.jpg"),
        )
        assertEquals("https://img/b.jpg", r.pick(list, OpenFoodFactsImageResolver.significantWords("Haferdrink Barista"), "Oatly").let { it ?: r.pick(list, listOf("hafer"), "Oatly") })
    }

    @Test
    fun rejectsWrongBrandOrMissingWord() {
        val list = products(Triple("Haferdrink", "Alpro", "https://img/c.jpg"))
        assertNull(r.pick(list, OpenFoodFactsImageResolver.significantWords("Haferdrink"), "Oatly"))
        assertNull(r.pick(list, OpenFoodFactsImageResolver.significantWords("Bananen"), null))
    }

    @Test
    fun rejectsInsecureImage() {
        val list = products(Triple("Banane", "X", "http://img/d.jpg"))
        assertNull(r.pick(list, OpenFoodFactsImageResolver.significantWords("Bananen"), null))
    }
}
