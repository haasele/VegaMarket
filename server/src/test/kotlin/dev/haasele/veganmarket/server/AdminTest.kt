package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.*
import kotlin.test.*

class AdminTest {
    private fun setup(threshold: Int = 3): Pair<ProductStore, ProductAdmin> {
        newTestDb("adm")
        val store = ProductStore()
        return store to ProductAdmin(store, threshold)
    }

    private fun offer(title: String = "Haferdrink Barista", brand: String? = "Oatly", ean: String? = "7394376616228", price: Int = 149,
                      from: String = "2026-12-07", retailer: Retailer = Retailer.EDEKA, img: String? = "https://img/a.jpg") = Offer(
        "o-$title-$retailer", retailer, title, brand = brand, priceCents = price, unit = "1 l", validFrom = from, validTo = "2026-12-12",
        imageUrl = img, diet = Diet.VEGAN, confidence = 0.8, reason = "Titel", ean = ean,
    )

    // ------------------------------------------------------------ Verwalten

    @Test fun archivedProductsAreHiddenButKeptAndComeBack() {
        val (s, a) = setup()
        val pid = s.must(offer()).productId!!
        a.setArchived(pid, true)
        assertNull(s.ingest(offer()), "archiviert -> nicht ausgeliefert")
        assertNotNull(a.detail(pid), "Daten bleiben erhalten"); assertTrue(a.isArchived(pid))
        a.setArchived(pid, false)
        assertNotNull(s.ingest(offer()))
    }

    @Test fun deletedProductsDoNotComeBackWithTheNextImport() {
        val (s, a) = setup()
        val pid = s.must(offer()).productId!!
        a.delete(pid)
        assertNull(a.detail(pid)); assertEquals(0, s.productCount())
        assertNull(s.ingest(offer()), "gelöscht per EAN gesperrt")
        assertNull(s.ingest(offer(ean = null)), "gelöscht per Name gesperrt")
        assertEquals(0, s.productCount())
    }

    @Test fun adminDietDecisionIsVerifiedAndSurvivesImports() {
        val (s, a) = setup()
        val pid = s.must(offer()).productId!!
        a.update(pid, ProductEdit(diet = Diet.VEGETARIAN))
        val d = a.detail(pid)!!
        assertEquals(Diet.VEGETARIAN, d.diet); assertEquals(Verification.VERIFIED, d.dietVerification)
        assertEquals("Administrator review", d.dietVerifiedBy)
        val again = s.must(offer()) // Prospekt behauptet weiter "vegan"
        assertEquals(Diet.VEGETARIAN, again.diet); assertTrue(again.dietVerified)
    }

    @Test fun renameKeepsOldNameAsAliasSoFlyersStillMatch() {
        val (s, a) = setup()
        val pid = s.must(offer(ean = null)).productId!!
        a.update(pid, ProductEdit(name = "Oat Barista Drink"))
        assertEquals("Oat Barista Drink", a.detail(pid)!!.name)
        val shown = s.must(offer(ean = null))
        assertEquals(pid, shown.productId, "alter Prospekt-Titel wird weiter zugeordnet")
        assertEquals("Oat Barista Drink", shown.title, "der Admin-Name wird statt des Prospekt-Titels angezeigt")
        assertEquals(1, s.productCount())
    }

    @Test fun eanEditsAreValidated() {
        val (s, a) = setup()
        val p1 = s.must(offer()).productId!!
        val p2 = s.must(offer(title = "Anderes", brand = "X", ean = "4006381333931")).productId!!
        assertEquals("invalid_ean", assertFailsWith<AdminException> { a.update(p1, ProductEdit(ean = "123")) }.code)
        assertEquals("ean_taken", assertFailsWith<AdminException> { a.update(p1, ProductEdit(ean = "4006381333931")) }.code)
        a.update(p2, ProductEdit(ean = "")) ; assertNull(a.detail(p2)!!.ean)
        a.update(p1, ProductEdit(ean = "4006 3813-33931")); assertEquals("4006381333931", a.detail(p1)!!.ean)
    }

    @Test fun ingredientsAndManualVerification() {
        val (s, a) = setup()
        val pid = s.must(offer()).productId!!
        a.update(pid, ProductEdit(ingredients = "Wasser, Hafer"))
        assertEquals(Verification.VERIFIED, a.detail(pid)!!.ingredientsVerification)
        a.setVerification(pid, "diet", Verification.DISPUTED)
        assertEquals(Verification.DISPUTED, a.detail(pid)!!.dietVerification)
        a.setVerification(pid, "diet", Verification.VERIFIED); assertEquals("Administrator review", a.detail(pid)!!.dietVerifiedBy)
        assertEquals("invalid_field", assertFailsWith<AdminException> { a.setVerification(pid, "name", Verification.VERIFIED) }.code)
    }

    @Test fun createProductWithValidation() {
        val (_, a) = setup()
        val id = a.create(NewProduct("Bio Tofu", "Taifun", "4012359111104", diet = Diet.VEGAN, ingredients = "Sojabohnen", imageUrl = "https://img/t.jpg"))
        val d = a.detail(id)!!
        assertEquals(Verification.VERIFIED, d.dietVerification); assertTrue(d.images.single().primary)
        assertEquals("ean_taken", assertFailsWith<AdminException> { a.create(NewProduct("Doppelt", ean = "4012359111104")) }.code)
        assertEquals("invalid_name", assertFailsWith<AdminException> { a.create(NewProduct("  ")) }.code)
        assertEquals("invalid_image_url", assertFailsWith<AdminException> { a.create(NewProduct("X", imageUrl = "http://unsicher/x.jpg")) }.code)
    }

    @Test fun imagesPrimaryRejectAndRemove() {
        val (s, a) = setup()
        val pid = s.must(offer()).productId!!
        a.addImage(pid, NewImage("https://own/1.jpg", primary = true))
        assertEquals("https://own/1.jpg", s.must(offer()).imageUrl, "Hauptbild des Admins hat Vorrang vor dem Prospekt-Foto")
        val own = a.detail(pid)!!.images.first { it.source == "admin" }
        val orig = a.detail(pid)!!.images.first { it.source != "admin" }
        assertEquals("deleted", a.removeImage(own.id))
        assertEquals("rejected", a.removeImage(orig.id))
        assertNull(s.must(offer()).imageUrl, "abgelehntes Foto kommt beim Import nicht zurück")
        assertEquals("invalid_image_url", assertFailsWith<AdminException> { a.addImage(pid, NewImage("javascript:alert(1)")) }.code)
    }

    @Test fun correctedPriceIsLockedAndOverridesTheFlyer() {
        val (s, a) = setup()
        val pid = s.must(offer(price = 999)).productId!! // Prospekt-Fehler: 9,99 statt 0,99
        val row = a.detail(pid)!!.prices.single()
        a.updatePrice(row.id, PriceEdit(priceCents = 99))
        assertEquals(99, s.must(offer(price = 999)).priceCents, "Prospekt überschreibt die Korrektur nicht")
        val prices = a.detail(pid)!!.prices
        assertEquals(1, prices.size); assertTrue(prices.single().locked)
        assertEquals("invalid_price", assertFailsWith<AdminException> { a.updatePrice(row.id, PriceEdit(priceCents = 0)) }.code)
        assertEquals("invalid_date", assertFailsWith<AdminException> { a.updatePrice(row.id, PriceEdit(validFrom = "morgen")) }.code)
    }

    @Test fun namesCanBeAddedAndRemoved() {
        val (s, a) = setup()
        val pid = s.must(offer()).productId!!
        a.addName(pid, "Oatly Barista Edition")
        assertTrue(a.detail(pid)!!.names.any { it.rawName == "Oatly Barista Edition" })
        a.deleteName(pid, ProductStore.norm("Oatly Barista Edition"))
        assertFalse(a.detail(pid)!!.names.any { it.rawName == "Oatly Barista Edition" })
    }

    @Test fun listFiltersAndSearch() {
        val (s, a) = setup()
        val p1 = s.must(offer()).productId!!
        s.must(offer(title = "Spaghetti", brand = "Barilla", ean = null))
        a.setArchived(p1, true)
        assertEquals(2, a.list(null, "ALL", 0).total)
        assertEquals(listOf(p1), a.list(null, "ARCHIVED", 0).items.map { it.id })
        assertEquals(1, a.list("barilla", "ALL", 0).total)
        assertEquals(1, a.list("7394376616228", "ALL", 0).total)
    }

    // ------------------------------------------------------------ Meldungen

    private fun report(a: ProductAdmin, user: Long, pid: Long, r: ReportRequest) = a.submitReport(user, "user$user@mail.de", pid, r)
    private val price = ReportRequest(ReportType.WRONG_PRICE, suggestedPriceCents = 99)

    @Test fun productEntersQueueOnlyAtThreeDistinctUsers() {
        val (s, a) = setup(3)
        val pid = s.must(offer()).productId!!
        report(a, 1, pid, price); report(a, 2, pid, ReportRequest(ReportType.WRONG_CATEGORY, suggestedDiet = Diet.ANIMAL))
        assertTrue(a.reportedProducts().isEmpty(), "2 Personen reichen nicht")
        assertEquals(2, a.reportedProducts(includeBelowThreshold = true).single().distinctUsers)
        report(a, 3, pid, ReportRequest(ReportType.OTHER, text = "Verpackung sieht anders aus"))
        val q = a.reportedProducts().single()
        assertEquals(3, q.distinctUsers); assertTrue(q.thresholdReached); assertEquals(pid, q.productId)
    }

    @Test fun queueCountsPeopleNotReports() {
        val (s, a) = setup(3)
        val pid = s.must(offer()).productId!!
        assertEquals(ReportResult.Created, report(a, 1, pid, price))
        assertEquals(ReportResult.Updated, report(a, 1, pid, price.copy(suggestedPriceCents = 89)), "dieselbe Person, derselbe Typ: aktualisieren")
        report(a, 1, pid, ReportRequest(ReportType.WRONG_IMAGE)) // dieselbe Person, anderer Typ: zählt trotzdem eine Person
        report(a, 2, pid, price)
        val q = a.reportedProducts(includeBelowThreshold = true).single()
        assertEquals(2, q.distinctUsers); assertFalse(q.thresholdReached)
        assertEquals(3, q.reports.size)
        assertEquals(2, q.byType[ReportType.WRONG_PRICE]); assertEquals(1, q.byType[ReportType.WRONG_IMAGE])
        assertEquals(89, q.reports.first { it.reporter.startsWith("u***") && it.type == ReportType.WRONG_PRICE && it.suggestedPriceCents == 89 }.suggestedPriceCents)
    }

    @Test fun resolvingResetsTheCountAndKeepsHistory() {
        val (s, a) = setup(2)
        val pid = s.must(offer()).productId!!
        report(a, 1, pid, price); report(a, 2, pid, price)
        assertEquals(1, a.reportedProducts().size)
        assertEquals(2, a.resolveReports(pid, ReportStatus.RESOLVED, "Preis korrigiert"))
        assertTrue(a.reportedProducts(includeBelowThreshold = true).isEmpty())
        report(a, 3, pid, price) // neue Meldung zählt von vorn
        assertEquals(1, a.reportedProducts(includeBelowThreshold = true).single().distinctUsers)
        assertTrue(a.reportedProducts().isEmpty())
    }

    @Test fun reportsAreValidated() {
        val (s, a) = setup()
        val pid = s.must(offer()).productId!!
        fun code(r: ReportRequest) = (report(a, 1, pid, r) as ReportResult.Invalid).code
        assertEquals("diet_required", code(ReportRequest(ReportType.WRONG_CATEGORY)))
        assertEquals("diet_required", code(ReportRequest(ReportType.WRONG_CATEGORY, suggestedDiet = Diet.NON_FOOD)))
        assertEquals("price_required", code(ReportRequest(ReportType.WRONG_PRICE)))
        assertEquals("price_invalid", code(ReportRequest(ReportType.WRONG_PRICE, suggestedPriceCents = -5)))
        assertEquals("text_required", code(ReportRequest(ReportType.OTHER)))
        assertEquals("text_required", code(ReportRequest(ReportType.WRONG_NAME, text = "   ")))
        assertEquals("text_too_long", code(ReportRequest(ReportType.OTHER, text = "x".repeat(501))))
        // Preis mit Freitext statt Zahl ist erlaubt ("Preis steht nur auf dem Regal")
        assertEquals(ReportResult.Created, report(a, 1, pid, ReportRequest(ReportType.WRONG_PRICE, text = "Regalpreis 0,89")))
        assertEquals(ReportResult.Created, report(a, 1, pid, ReportRequest(ReportType.WRONG_IMAGE)))
    }

    @Test fun cannotReportUnknownOrArchivedProductsAndSpamIsLimited() {
        val (s, a) = setup()
        val pid = s.must(offer()).productId!!
        assertEquals(ReportResult.NotFound, report(a, 1, 9999, price))
        a.setArchived(pid, true); assertEquals(ReportResult.NotFound, report(a, 1, pid, price))
        a.setArchived(pid, false)
        val others = (1..ProductAdmin.MAX_REPORTS_PER_DAY).map { s.must(offer(title = "P$it", ean = null, brand = null)).productId!! }
        others.forEach { assertTrue(report(a, 7, it, ReportRequest(ReportType.WRONG_IMAGE)) is ReportResult.Created) }
        assertEquals(ReportResult.RateLimited, report(a, 7, pid, ReportRequest(ReportType.WRONG_IMAGE)))
        assertEquals(ReportResult.Created, report(a, 8, pid, ReportRequest(ReportType.WRONG_IMAGE)), "Limit gilt je Person")
    }

    @Test fun reporterEmailsAreMasked() {
        assertEquals("a***@gmail.com", ProductAdmin.maskEmail("alice@gmail.com"))
        assertEquals("***", ProductAdmin.maskEmail("kaputt"))
    }

    @Test fun deletingAProductRemovesItsReports() {
        val (s, a) = setup(1)
        val pid = s.must(offer()).productId!!
        report(a, 1, pid, price); a.delete(pid)
        assertTrue(a.reportedProducts(includeBelowThreshold = true).isEmpty())
    }

    @Test fun auditLogRecordsActions() {
        val (_, a) = setup()
        a.audit("admin@x.de", "update", 5, "name"); a.audit("admin@x.de", "delete", 6, null)
        val log = a.auditLog()
        assertEquals(listOf("delete", "update"), log.map { it.action }) // neueste zuerst
    }

    // ------------------------------------------------------------ Zusammenführen

    private fun two(a: Offer, b: Offer): Triple<ProductStore, ProductAdmin, Pair<Long, Long>> {
        val (s, ad) = setup()
        return Triple(s, ad, s.must(a).productId!! to s.must(b).productId!!)
    }

    @Test fun mergeMovesNamesImagesPricesAndRemovesTheDuplicate() {
        val keep = offer(title = "Haferdrink Barista", ean = null, brand = "Oatly", price = 149, img = "https://img/keep.jpg")
        val dup = offer(title = "Oatly Hafer Barista Drink", ean = null, brand = "Oatly", price = 139, retailer = Retailer.REWE, img = "https://img/dup.jpg")
        val (s, a, ids) = two(keep, dup)
        val (target, source) = ids
        a.merge(source, target)
        assertNull(a.detail(source), "Duplikat ist weg"); assertEquals(1, s.productCount())
        val d = a.detail(target)!!
        assertEquals(setOf("https://img/keep.jpg", "https://img/dup.jpg"), d.images.map { it.url }.toSet())
        assertEquals(setOf(Retailer.EDEKA, Retailer.REWE), d.prices.map { it.retailer }.toSet())
        assertTrue(d.names.any { it.rawName == "Oatly Hafer Barista Drink" })
        // Künftige Prospekte beider Titel landen beim Ziel (kein neues Duplikat)
        assertEquals(target, s.must(dup).productId); assertEquals(target, s.must(keep).productId)
        assertEquals(1, s.productCount())
    }

    @Test fun mergeAdoptsEanOrKeepsBothSoOffersWithEitherEanFindTheTarget() {
        // Ziel ohne EAN übernimmt die EAN des Duplikats
        val (s1, a1, id1) = two(offer(title = "Tofu natur", brand = "X", ean = null), offer(title = "Bio Tofu", brand = "X", ean = "4006381333931"))
        a1.merge(id1.second, id1.first)
        assertEquals("4006381333931", a1.detail(id1.first)!!.ean)
        assertEquals(id1.first, s1.must(offer(title = "Irgendwas", brand = "X", ean = "4006381333931")).productId)
        // Beide haben verschiedene EANs: Haupt-EAN bleibt, die andere wird weitere EAN
        val (s2, a2, id2) = two(offer(title = "Tofu natur", brand = "X", ean = "4006381333931"), offer(title = "Tofu natur 2", brand = "X", ean = "4001686301326"))
        a2.merge(id2.second, id2.first)
        val d = a2.detail(id2.first)!!
        assertEquals("4006381333931", d.ean); assertEquals(listOf("4001686301326"), d.otherEans)
        assertEquals(id2.first, s2.must(offer(title = "Tofu natur 2", brand = "X", ean = "4001686301326")).productId, "Angebot mit der anderen EAN landet beim Ziel")
        assertEquals(1, s2.productCount())
        // weitere EANs sind nicht frei vergebbar
        val other = a2.create(NewProduct("Anderes"))
        assertEquals("ean_taken", assertFailsWith<AdminException> { a2.update(other, ProductEdit(ean = "4001686301326")) }.code)
    }

    @Test fun mergeDietRules() {
        // Geprüftes (Admin) im Ziel gewinnt gegen Ungeprüftes
        val (_, a, ids) = two(offer(title = "A", brand = null, ean = null), offer(title = "B", brand = null, ean = null))
        a.update(ids.first, ProductEdit(diet = Diet.VEGETARIAN)); a.merge(ids.second, ids.first)
        assertEquals(Diet.VEGETARIAN, a.detail(ids.first)!!.diet)
        // Geprüftes im Duplikat gewinnt gegen Ungeprüftes im Ziel
        val (_, a2, id2) = two(offer(title = "C", brand = null, ean = null), offer(title = "D", brand = null, ean = null))
        a2.update(id2.second, ProductEdit(diet = Diet.ANIMAL)); a2.merge(id2.second, id2.first)
        val d2 = a2.detail(id2.first)!!
        assertEquals(Diet.ANIMAL, d2.diet); assertEquals(Verification.VERIFIED, d2.dietVerification)
    }

    @Test fun mergeUnverifiedConflictTakesTheStricterAndMarksItDisputed() {
        val vegan = offer(title = "E", brand = null, ean = null).copy(diet = Diet.VEGAN)
        val animal = offer(title = "F", brand = null, ean = null).copy(diet = Diet.ANIMAL)
        val (_, a, ids) = two(vegan, animal)
        a.merge(ids.second, ids.first)
        val d = a.detail(ids.first)!!
        assertEquals(Diet.ANIMAL, d.diet, "im Zweifel nie vegan"); assertEquals(Verification.DISPUTED, d.dietVerification)
    }

    @Test fun mergeFillsGapsAndCombinesIngredientsAndReports() {
        val (s, a) = setup(3)
        val t = s.must(offer(title = "G", brand = null, ean = null)).productId!!
        val src = s.must(offer(title = "H", brand = "Marke", ean = null)).productId!!
        a.update(src, ProductEdit(category = "Drinks", ingredients = "Wasser, Hafer"))
        report(a, 1, t, price); report(a, 1, src, price) // dieselbe Person, derselbe Typ -> bleibt eine Meldung
        report(a, 2, src, price); report(a, 3, src, ReportRequest(ReportType.WRONG_IMAGE))
        a.merge(src, t)
        val d = a.detail(t)!!
        assertEquals("Marke", d.brand); assertEquals("Drinks", d.category); assertEquals("Wasser, Hafer", d.ingredients)
        assertEquals(Verification.VERIFIED, d.ingredientsVerification)
        val q = a.reportedProducts().single()
        assertEquals(3, q.distinctUsers, "Meldungen werden zusammengezählt (3 verschiedene Personen)")
        assertEquals(4 - 1, q.reports.size, "doppelte Meldung derselben Person wurde zusammengelegt")
        assertTrue(a.reportedProducts(includeBelowThreshold = true).all { it.productId == t })
    }

    @Test fun mergeKeepsLockedPricesAndDoesNotDuplicateIdenticalOnes() {
        val (s, a, ids) = two(offer(title = "I", brand = null, ean = null, price = 149), offer(title = "J", brand = null, ean = null, price = 149))
        val (t, src) = ids
        a.updatePrice(a.detail(t)!!.prices.single().id, PriceEdit(priceCents = 99)) // Ziel: korrigiert auf 0,99
        a.merge(src, t)
        val prices = a.detail(t)!!.prices
        assertEquals(1, prices.size, "gleicher Händler/Zeitraum: gesperrter Preis des Ziels hat Vorrang")
        assertEquals(99, prices.single().priceCents); assertTrue(prices.single().locked)
    }

    @Test fun mergeImagesSameUrlIsDeduplicatedAndPrimaryStays() {
        val (s, a, ids) = two(offer(title = "K", brand = null, ean = null, img = "https://img/same.jpg"), offer(title = "L", brand = null, ean = null, img = "https://img/same.jpg", retailer = Retailer.LIDL))
        a.addImage(ids.first, NewImage("https://img/own.jpg", primary = true))
        a.merge(ids.second, ids.first)
        val imgs = a.detail(ids.first)!!.images
        assertEquals(2, imgs.size); assertEquals(1, imgs.count { it.primary })
        assertEquals("https://img/own.jpg", imgs.first { it.primary }.url)
    }

    @Test fun mergeValidation() {
        val (_, a, ids) = two(offer(title = "M", brand = null, ean = null), offer(title = "N", brand = null, ean = null))
        assertEquals("merge_same", assertFailsWith<AdminException> { a.merge(ids.first, ids.first) }.code)
        assertEquals(404, assertFailsWith<AdminException> { a.merge(ids.first, 9999) }.status)
        assertEquals(404, assertFailsWith<AdminException> { a.merge(9999, ids.first) }.status)
    }

    @Test fun deletingAMergedProductAlsoBlocksItsOtherEans() {
        val (s, a, ids) = two(offer(title = "O", brand = null, ean = "4006381333931"), offer(title = "P", brand = null, ean = "4001686301326"))
        a.merge(ids.second, ids.first)
        a.delete(ids.first)
        assertNull(s.ingest(offer(title = "Egal", brand = null, ean = "4001686301326")), "weitere EAN ist ebenfalls gesperrt")
    }

    @Test fun duplicateCandidatesSuggestSimilarProductsAndSkipDifferentEans() {
        val (s, a) = setup()
        val base = s.must(offer(title = "Haferdrink Barista", brand = "Oatly", ean = null)).productId!!
        val similar = s.must(offer(title = "Oatly Haferdrink Barista Edition", brand = "Oatly", ean = null, retailer = Retailer.REWE)).productId!!
        s.must(offer(title = "Spaghetti", brand = "Barilla", ean = null))
        val differentEan = s.must(offer(title = "Haferdrink Barista Oatly", brand = "Oatly", ean = "4006381333931", retailer = Retailer.LIDL)).productId!!
        val c = a.duplicateCandidates(base).map { it.id }
        assertTrue(similar in c, "ähnlicher Name + gleiche Marke wird vorgeschlagen")
        assertTrue(differentEan in c, "ohne EAN beim Original: Kandidat mit EAN ist erlaubt")
        assertTrue(c.none { a.detail(it)!!.name == "Spaghetti" })
        // zwei Produkte mit verschiedenen EANs sind verschiedene Artikel -> kein Vorschlag
        val withEan = s.must(offer(title = "Haferdrink Barista", brand = "Oatly", ean = "4001686301326", retailer = Retailer.PENNY)).productId!!
        assertTrue(a.duplicateCandidates(withEan).none { it.id == differentEan })
    }
}
