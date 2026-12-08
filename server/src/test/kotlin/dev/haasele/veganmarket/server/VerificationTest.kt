package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.*
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class VerificationTest {
    private fun stored(d: Diet, c: Double = 0.8, v: Verification = Verification.UNVERIFIED) =
        VerificationPolicy.Stored(d, c, v, "Wasser, Hafer", Verification.UNVERIFIED, "https://img/a.jpg")
    private fun ai(d: Diet?, c: Double = 0.95, img: Boolean? = null, conf: Boolean? = null, official: String? = null) =
        VerificationPolicy.Ai(d, c, img, conf, official, listOf("Oatly Barista"))
    private fun ev(found: Int, ing: Boolean = false) = VerificationPolicy.Evidence(found, ing)

    @Test fun agreementWithCitationVerifies() {
        val o = VerificationPolicy.decide(stored(Diet.VEGAN), ai(Diet.VEGAN), ev(1))
        assertEquals(Verification.VERIFIED, o.dietVerification); assertTrue(o.confidence >= 0.95)
    }
    @Test fun agreementWithoutCitationStaysUnverified() {
        val o = VerificationPolicy.decide(stored(Diet.VEGAN), ai(Diet.VEGAN), ev(0))
        assertEquals(Verification.UNVERIFIED, o.dietVerification)
    }
    @Test fun aiMoreStrictWithoutCitationMakesProductUnclearNeverVegan() {
        val o = VerificationPolicy.decide(stored(Diet.VEGAN, 0.93), ai(Diet.VEGETARIAN), ev(0))
        assertEquals(Diet.UNKNOWN, o.diet); assertEquals(Verification.DISPUTED, o.dietVerification)
    }
    @Test fun aiMoreStrictWithCitationIsAdopted() {
        val o = VerificationPolicy.decide(stored(Diet.VEGAN, 0.93), ai(Diet.ANIMAL, 0.9), ev(2))
        assertEquals(Diet.ANIMAL, o.diet); assertEquals(Verification.VERIFIED, o.dietVerification)
    }
    @Test fun looseningNeedsCitationAndHighConfidence() {
        val noCite = VerificationPolicy.decide(stored(Diet.ANIMAL), ai(Diet.VEGAN, 0.99), ev(0))
        assertEquals(Diet.ANIMAL, noCite.diet) // bleibt streng
        val lowConf = VerificationPolicy.decide(stored(Diet.ANIMAL), ai(Diet.VEGAN, 0.85), ev(1))
        assertEquals(Diet.ANIMAL, lowConf.diet)
        val ok = VerificationPolicy.decide(stored(Diet.ANIMAL), ai(Diet.VEGAN, 0.95), ev(1))
        assertEquals(Diet.VEGAN, ok.diet); assertEquals(Verification.VERIFIED, ok.dietVerification)
    }
    @Test fun unknownBecomesVeganOnlyWithCitation() {
        assertEquals(Diet.UNKNOWN, VerificationPolicy.decide(stored(Diet.UNKNOWN, 0.5), ai(Diet.VEGAN), ev(0)).diet)
        assertEquals(Diet.VEGAN, VerificationPolicy.decide(stored(Diet.UNKNOWN, 0.5), ai(Diet.VEGAN), ev(1)).diet)
    }
    @Test fun lowConfidenceAiChangesNothing() {
        val o = VerificationPolicy.decide(stored(Diet.VEGAN), ai(Diet.ANIMAL, 0.4), ev(3))
        assertEquals(Diet.VEGAN, o.diet); assertEquals(Verification.UNVERIFIED, o.dietVerification)
    }
    @Test fun imageVerdicts() {
        assertEquals(Verification.REJECTED, VerificationPolicy.decide(stored(Diet.VEGAN), ai(null, img = false), ev(0)).imageVerification)
        assertEquals(Verification.VERIFIED, VerificationPolicy.decide(stored(Diet.VEGAN), ai(null, img = true), ev(0)).imageVerification)
    }
    @Test fun aliasesOnlyWithCitation() {
        assertTrue(VerificationPolicy.decide(stored(Diet.VEGAN), ai(Diet.VEGAN), ev(0)).aliases.isEmpty())
        assertEquals(1, VerificationPolicy.decide(stored(Diet.VEGAN), ai(Diet.VEGAN), ev(1)).aliases.size)
    }
    @Test fun ingredientsReplacedOnlyWhenOfficialTextFoundOnPage() {
        val o = VerificationPolicy.decide(stored(Diet.VEGAN), ai(Diet.VEGAN, official = "Wasser, Hafer (10 %), Rapsöl"), ev(1, ing = true))
        assertEquals("Wasser, Hafer (10 %), Rapsöl", o.ingredients); assertEquals(Verification.VERIFIED, o.ingredientsVerification)
        val no = VerificationPolicy.decide(stored(Diet.VEGAN), ai(Diet.VEGAN, official = "erfunden"), ev(1, ing = false))
        assertEquals("Wasser, Hafer", no.ingredients); assertEquals(Verification.UNVERIFIED, no.ingredientsVerification)
    }

    // --- Quellenprüfung
    private val page = "<html><script>var x=1</script><body><p>Zutaten: Wasser, Hafer (10&nbsp;%), Rapsöl, Calciumcarbonat.</p></body></html>"
    private val fetcher = PageFetcher { url -> if (url == "https://hersteller.de/p") page else null }

    @Test fun checkerConfirmsRealQuoteAndRejectsInventedOnes() = runBlocking {
        val r = EvidenceChecker(fetcher).check(listOf(
            EvidenceChecker.Claim("https://hersteller.de/p", "Wasser, Hafer (10 %), Rapsöl", "ingredients"),
            EvidenceChecker.Claim("https://hersteller.de/p", "enthält Milchpulver und Honig", "diet"),
            EvidenceChecker.Claim("https://nicht-da.de/x", "Wasser, Hafer (10 %), Rapsöl", "diet"),
            EvidenceChecker.Claim("https://hersteller.de/p", "Hafer", "diet"), // zu kurz
        ))
        assertEquals(listOf(true, false, false, false), r.map { it.second })
    }

    @Test fun fetcherRefusesUnsafeUrls() {
        assertFalse(SafePageFetcher.isSafe("http://example.com/")) // kein https
        assertFalse(SafePageFetcher.isSafe("https://localhost/x"))
        assertFalse(SafePageFetcher.isSafe("https://127.0.0.1/x"))
        assertFalse(SafePageFetcher.isSafe("https://192.168.1.5/x"))
        assertFalse(SafePageFetcher.isSafe("https://169.254.169.254/latest/meta-data"))
        assertFalse(SafePageFetcher.isSafe("ftp://x"))
    }

    // --- Ende-zu-Ende mit Fake-KI
    private class FakeVerifier(val verdict: AiVerdict) : ProductVerifier {
        override val model = "fake"
        override suspend fun verify(p: ProductToVerify) = verdict to "{}"
    }

    private fun setup(verdict: AiVerdict): Triple<ProductStore, VerificationService, Long> {
        Db("jdbc:sqlite:" + java.io.File.createTempFile("vsvc", ".db").also { it.deleteOnExit() }.absolutePath)
        val store = ProductStore()
        val o = store.must(Offer("o", Retailer.EDEKA, "Haferdrink Barista", brand = "Oatly", priceCents = 149, validFrom = "2026-12-01",
            validTo = "2026-12-06", imageUrl = "https://img/a.jpg", diet = Diet.VEGAN, confidence = 0.8, reason = "Titel", ean = "7394376616228"))
        return Triple(store, VerificationService(store, FakeVerifier(verdict), EvidenceChecker(fetcher), {}, intervalMs = 1), o.productId!!)
    }

    @Test fun endToEndVerifiedWhenQuoteIsReal() = runBlocking {
        val (store, svc, id) = setup(AiVerdict(true, "vegan", 0.95, "pflanzlich", true, true, null,
            listOf(AiEvidence("https://hersteller.de/p", "Wasser, Hafer (10 %), Rapsöl", "ingredients")), listOf("Oatly Barista Edition")))
        assertTrue(svc.verifyOne(store.pendingVerification(1).single()))
        val d = store.detail(id)!!
        assertEquals(Verification.VERIFIED, d.dietVerification); assertEquals(Verification.VERIFIED, d.ingredientsVerification)
        assertEquals(Verification.VERIFIED, d.images.single().verification)
        assertNotNull(d.verification); assertTrue(d.verification!!.evidence.single().quoteFound)
        assertTrue("Oatly Barista Edition" in d.alternativeNames)
        assertTrue(store.pendingVerification(5).isEmpty()) // nicht erneut anstehend
    }

    @Test fun endToEndHallucinatedQuoteDoesNotVerify() = runBlocking {
        val (store, svc, id) = setup(AiVerdict(true, "vegan", 0.99, "pflanzlich", null, null, null,
            listOf(AiEvidence("https://hersteller.de/p", "ausdrücklich zertifiziert vegan seit 2019", "diet"))))
        svc.verifyOne(store.pendingVerification(1).single())
        val d = store.detail(id)!!
        assertEquals(Verification.UNVERIFIED, d.dietVerification)
        assertFalse(d.verification!!.evidence.single().quoteFound)
    }

    @Test fun endToEndContradictionWithoutProofTurnsUnclear() = runBlocking {
        val (store, svc, id) = setup(AiVerdict(true, "animal", 0.9, "enthält Milch", null, null, null, emptyList()))
        svc.verifyOne(store.pendingVerification(1).single())
        val d = store.detail(id)!!
        assertEquals(Diet.UNKNOWN, d.diet); assertEquals(Verification.DISPUTED, d.dietVerification)
    }

    @Test fun failedVerifierIsLoggedAndRetriedLater() = runBlocking {
        Db("jdbc:sqlite:" + java.io.File.createTempFile("vfail", ".db").also { it.deleteOnExit() }.absolutePath)
        val store = ProductStore()
        store.must(Offer("o", Retailer.EDEKA, "X", priceCents = 1, validFrom = "2026-12-01", validTo = "2026-12-06", diet = Diet.VEGAN, confidence = 0.8, reason = ""))
        val boom = object : ProductVerifier { override val model = "m"; override suspend fun verify(p: ProductToVerify): Pair<AiVerdict, String> = error("API down") }
        assertFalse(VerificationService(store, boom, EvidenceChecker(fetcher), {}).verifyOne(store.pendingVerification(1).single()))
        assertEquals(1, store.pendingVerification(5).size) // bleibt offen, wird später erneut versucht
    }
}
