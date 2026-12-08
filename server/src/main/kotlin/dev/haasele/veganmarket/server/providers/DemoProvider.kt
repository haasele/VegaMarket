package dev.haasele.veganmarket.server.providers

import dev.haasele.veganmarket.shared.RawOffer
import dev.haasele.veganmarket.shared.Retailer
import dev.haasele.veganmarket.shared.Retailer.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Erfundene Beispieldaten (Preise/Händler), damit die App ohne echte Datenquelle läuft. Einige EANs sind echt, um die EAN-Zuordnung zu zeigen. Nicht für Produktion. */
class DemoProvider : OfferProvider {
    override val name = "demo"
    override val retailers: Set<Retailer> = setOf(EDEKA, REWE, KAUFLAND, PENNY, LIDL, NETTO)

    override suspend fun fetch(): List<RawOffer> {
        val from = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val to = from.plusDays(5)
        var i = 0
        fun o(r: Retailer, title: String, cents: Int, was: Int? = null, unit: String? = null, brand: String? = null, cat: String? = null, ean: String? = null) =
            RawOffer("demo-${r.name.lowercase()}-${i++}", r, title, brand = brand, priceCents = cents, originalPriceCents = was,
                unit = unit, validFrom = from.toString(), validTo = to.toString(), category = cat, ean = ean)

        return listOf(
            o(EDEKA, "Bio Bananen", 149, 199, "1 kg"),
            o(EDEKA, "Hähnchenbrustfilet", 599, 799, "500 g"),
            o(EDEKA, "Vollmilch 3,5 %", 99, unit = "1 l", brand = "Gut & Günstig"),
            o(EDEKA, "Haferdrink Barista", 149, 179, "1 l", brand = "Oatly", ean = "7394376616228"),
            o(REWE, "Fleischtomaten", 199, 279, "500 g"),
            o(REWE, "Vegane Bratwurst", 249, 329, "2 Stück", brand = "REWE Beste Wahl Vegan", ean = "4070308153216"),
            o(REWE, "Rinderhackfleisch", 449, 599, "500 g"),
            o(REWE, "Spaghetti", 89, 119, "500 g", brand = "Barilla", ean = "8076800195057"),
            o(KAUFLAND, "Eisbergsalat", 79, 99, "Stück"),
            o(KAUFLAND, "Gouda jung", 189, 249, "400 g"),
            o(KAUFLAND, "Lachsfilet", 799, 999, "250 g"),
            o(KAUFLAND, "Akkuschrauber Set", 3999, 5999, cat = "Werkzeug"),
            o(PENNY, "Bio Eier 10er", 279, 329, "Freiland"),
            o(PENNY, "Kichererbsen", 69, 89, "400 g Dose", ean = "4388844018198"),
            o(PENNY, "Haribo Goldbären", 99, 149, "175 g", ean = "4001686301326"),
            o(PENNY, "Pizza Margherita", 149, 199, "350 g"),
            o(LIDL, "Vemondo Hafer Skyr Alternative", 99, 129, "150 g"),
            o(LIDL, "Räuchertofu", 179, 229, "200 g", brand = "Taifun", ean = "4012359111104"),
            o(LIDL, "Wiener Würstchen", 199, 249, "4 Stück"),
            o(LIDL, "Erdnussbutter crunchy", 229, 299, "350 g"),
            o(NETTO, "Wassereis Mix", 149, 199, "10 Stück"),
            o(NETTO, "Katzenfutter mit Huhn", 59, 79, "85 g"),
            o(NETTO, "Basmati Reis", 229, 299, "1 kg", ean = "4316268458085"),
            o(NETTO, "Parmesan gerieben", 169, 219, "100 g"),
        )
    }
}
