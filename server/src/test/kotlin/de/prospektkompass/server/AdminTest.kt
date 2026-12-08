package de.prospektkompass.server

import de.prospektkompass.shared.*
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
}
