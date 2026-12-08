package dev.haasele.veganmarket.server

/**
 * Bildsuche im lokalen Katalog. Gleiche Vorsicht wie beim Online-Resolver (lieber kein Foto als ein falsches),
 * aber mit Rangfolge: erst streng (alle Titelwörter + Marke), dann gelockert (Marke + Hauptwort).
 */
class LocalImageResolver(private val catalog: OffCatalog) : ImageResolver {
    override suspend fun resolve(title: String, brand: String?): String? {
        val words = OpenFoodFactsImageResolver.significantWords(title)
        if (words.isEmpty()) return null
        val bw = brand?.let(OpenFoodFactsImageResolver::brandWords).orEmpty()

        fun q(ws: List<String>, withBrand: Boolean): String = buildList {
            ws.forEach { add("name:\"$it\"*") }
            if (withBrand) bw.forEach { add("brands:\"$it\"*") }
        }.joinToString(" AND ")

        // 1) streng: alle Titelwörter (+ Marke)
        accept(catalog.search(q(words, true)), words, bw, strictLength = true)?.let { return it }
        // 2) gelockert: bei vorhandener Marke nur das wichtigste (längste) Titelwort + Marke
        if (bw.isNotEmpty()) {
            // Wortstamm statt ganzes Wort: "haferdrink" soll auch "Hafer Barista Edition" finden (FTS-Präfix wirkt nur vorwärts)
            val main = listOf(words.maxBy { it.length })
            val stem = main.map { if (it.length > 5) it.take(5) else it }
            accept(catalog.search(q(stem, true)), main, bw, strictLength = false)?.let { return it }
        }
        return null
    }

    private fun accept(list: List<CatalogProduct>, words: List<String>, bw: List<String>, strictLength: Boolean): String? {
        for (p in list) {
            val name = OpenFoodFactsImageResolver.tokens(p.name)
            val brands = OpenFoodFactsImageResolver.tokens(p.brands)
            val all = name + brands
            fun covered(w: String) = all.any { it.startsWith(w) || w.startsWith(it) && it.length >= 4 }
            if (strictLength && OpenFoodFactsImageResolver.contentTokens(name).size > words.size + 1) continue
            if (words.all(::covered) && bw.all { b -> brands.any { it.startsWith(b) || b.startsWith(it) } }) return p.imageUrl
        }
        return null
    }
}
