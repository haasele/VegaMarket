package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.server.providers.DemoProvider
import dev.haasele.veganmarket.shared.*
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class AdminApiTest {
    private class Env(val client: io.ktor.client.HttpClient, val repo: OfferRepository, val admin: ProductAdmin, val db: Db) {
        /** Admin-Konten lassen sich nicht öffentlich registrieren (nur per Bootstrap): hier direkt in der Datenbank anlegen. */
        suspend fun admin(email: String = "admin@shop.de"): String {
            if (db.findUser(email.lowercase()) == null) db.createUser(email.lowercase(), at.favre.lib.crypto.bcrypt.BCrypt.withDefaults().hashToString(4, "passwort123".toCharArray()))
            return client.post("/api/auth/login") { contentType(ContentType.Application.Json); setBody(AuthRequest(email, "passwort123")) }.body<AuthResponse>().token
        }
    }

    private fun withApp(block: suspend ApplicationTestBuilder.(Env) -> Unit) = testApplication {
        val db = newTestDb("api")
        val store = ProductStore()
        val admin = ProductAdmin(store, 3)
        val repo = OfferRepository(listOf(DemoProvider()), store = store, imageDelayMs = 0).also { runBlocking { it.refresh() } }
        application { module(ServerConfig(jwtSecret = "test", adminEmails = setOf("admin@shop.de"), reportThreshold = 3), repo, db, store, admin) }
        block(Env(createClient { install(ContentNegotiation) { json() } }, repo, admin, db))
    }

    private suspend fun io.ktor.client.HttpClient.register(email: String): String =
        post("/api/auth/register") { contentType(ContentType.Application.Json); setBody(AuthRequest(email, "passwort123")) }.body<AuthResponse>().token

    @Test fun adminApiRequiresLoginAndAdminRights() = withApp { e ->
        assertEquals(HttpStatusCode.Unauthorized, e.client.get("/api/admin/products").status)
        val user = e.client.register("normal@shop.de")
        assertEquals(HttpStatusCode.Forbidden, e.client.get("/api/admin/products") { bearerAuth(user) }.status)
        assertEquals(HttpStatusCode.Forbidden, e.client.delete("/api/admin/products/1") { bearerAuth(user) }.status)
        assertEquals(HttpStatusCode.Forbidden, e.client.post("/api/admin/products") { bearerAuth(user); contentType(ContentType.Application.Json); setBody(NewProduct("X")) }.status)
        val admin = e.admin("Admin@Shop.de") // Groß-/Kleinschreibung egal
        assertEquals(HttpStatusCode.OK, e.client.get("/api/admin/products") { bearerAuth(admin) }.status)
        assertEquals("admin@shop.de", e.client.get("/api/admin/me") { bearerAuth(admin) }.body<AdminMe>().email)
    }

    @Test fun noAdminsConfiguredMeansNobodyIsAdmin() = testApplication {
        val db = newTestDb("noadm"); val store = ProductStore()
        application { module(ServerConfig(jwtSecret = "test", adminEmails = emptySet()), OfferRepository(emptyList()), db, store, ProductAdmin(store)) }
        val c = createClient { install(ContentNegotiation) { json() } }
        val t = c.register("admin@shop.de")
        assertEquals(HttpStatusCode.Forbidden, c.get("/api/admin/products") { bearerAuth(t) }.status)
    }

    @Test fun adminEditsAreAppliedToPublicOffersAndArchivingHidesThem() = withApp { e ->
        val admin = e.admin()
        val list = e.client.get("/api/admin/products?q=Haferdrink") { bearerAuth(admin) }.body<AdminProductList>()
        val pid = list.items.single().id
        // Umbenennen + Einstufung ändern -> sofort in /api/offers
        e.client.put("/api/admin/products/$pid") { bearerAuth(admin); contentType(ContentType.Application.Json); setBody(ProductEdit(diet = Diet.ANIMAL)) }
        val offers = e.client.get("/api/offers").body<OffersResponse>().offers
        assertEquals(Diet.ANIMAL, offers.first { it.productId == pid }.diet)
        // Archivieren -> verschwindet aus Angeboten und öffentlicher Produktseite
        e.client.post("/api/admin/products/$pid/archive") { bearerAuth(admin) }
        assertTrue(e.client.get("/api/offers").body<OffersResponse>().offers.none { it.productId == pid })
        assertEquals(HttpStatusCode.NotFound, e.client.get("/api/products/$pid").status)
        e.client.post("/api/admin/products/$pid/unarchive") { bearerAuth(admin) }
        assertTrue(e.client.get("/api/offers").body<OffersResponse>().offers.any { it.productId == pid })
        // Löschen -> weg und bleibt weg (Tombstone), auch nach neuem Import
        assertEquals(HttpStatusCode.NoContent, e.client.delete("/api/admin/products/$pid") { bearerAuth(admin) }.status)
        runBlocking { e.repo.refresh() }
        assertTrue(e.client.get("/api/offers").body<OffersResponse>().offers.none { it.title == "Haferdrink Barista" })
        assertEquals(HttpStatusCode.NotFound, e.client.get("/api/admin/products/$pid") { bearerAuth(admin) }.status)
    }

    @Test fun reportingRequiresLoginAndThreeUsersFillTheAdminQueue() = withApp { e ->
        val pid = e.client.get("/api/offers").body<OffersResponse>().offers.first().productId!!
        val rep = ReportRequest(ReportType.WRONG_PRICE, suggestedPriceCents = 99)
        assertEquals(HttpStatusCode.Unauthorized, e.client.post("/api/products/$pid/reports") { contentType(ContentType.Application.Json); setBody(rep) }.status)
        val admin = e.admin()
        val users = (1..3).map { e.client.register("u$it@shop.de") }
        users.take(2).forEach { t ->
            assertEquals(HttpStatusCode.Created, e.client.post("/api/products/$pid/reports") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(rep) }.status)
        }
        assertTrue(e.client.get("/api/admin/reports") { bearerAuth(admin) }.body<List<ReportedProduct>>().isEmpty(), "2 Personen: noch nicht in der Warteschlange")
        assertEquals(1, e.client.get("/api/admin/reports?all=true") { bearerAuth(admin) }.body<List<ReportedProduct>>().size, "mit 'alle anzeigen' sichtbar")
        e.client.post("/api/products/$pid/reports") { bearerAuth(users[2]); contentType(ContentType.Application.Json); setBody(ReportRequest(ReportType.WRONG_CATEGORY, suggestedDiet = Diet.ANIMAL)) }
        val q = e.client.get("/api/admin/reports") { bearerAuth(admin) }.body<List<ReportedProduct>>().single()
        assertEquals(3, q.distinctUsers); assertTrue(q.thresholdReached)
        assertTrue(q.reports.all { it.reporter.contains("***") && !it.reporter.contains("u1@") }, "Meldende sind maskiert")
        // Bearbeiten + Abschließen
        e.client.post("/api/admin/products/$pid/reports/resolve") { bearerAuth(admin); contentType(ContentType.Application.Json); setBody(ResolveReports(ReportStatus.RESOLVED, "korrigiert")) }
        assertTrue(e.client.get("/api/admin/reports?all=true") { bearerAuth(admin) }.body<List<ReportedProduct>>().isEmpty())
        assertTrue(e.client.get("/api/admin/audit") { bearerAuth(admin) }.body<List<AuditEntry>>().any { it.action == "reports-resolved" })
    }

    @Test fun invalidReportsAndUnknownProductsAreRejected() = withApp { e ->
        val t = e.client.register("u@shop.de")
        val pid = e.client.get("/api/offers").body<OffersResponse>().offers.first().productId!!
        val bad = e.client.post("/api/products/$pid/reports") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ReportRequest(ReportType.WRONG_CATEGORY)) }
        assertEquals(HttpStatusCode.BadRequest, bad.status); assertEquals("diet_required", bad.body<ErrorResponse>().code)
        assertEquals(HttpStatusCode.NotFound, e.client.post("/api/products/99999/reports") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ReportRequest(ReportType.WRONG_IMAGE)) }.status)
    }

    @Test fun adminErrorsComeAsCodes() = withApp { e ->
        val admin = e.admin()
        val r = e.client.post("/api/admin/products") { bearerAuth(admin); contentType(ContentType.Application.Json); setBody(NewProduct("X", ean = "123")) }
        assertEquals(HttpStatusCode.BadRequest, r.status); assertEquals("invalid_ean", r.body<ErrorResponse>().code)
        assertEquals(HttpStatusCode.NotFound, e.client.get("/api/admin/products/424242") { bearerAuth(admin) }.status)
    }

    @Test fun adminPageIsServedWithStrictSecurityHeaders() = withApp { e ->
        val r = e.client.get("/admin/")
        assertEquals(HttpStatusCode.OK, r.status)
        val csp = r.headers["Content-Security-Policy"].orEmpty()
        assertTrue("script-src 'self'" in csp && "frame-ancestors 'none'" in csp, csp)
        assertEquals("nosniff", r.headers["X-Content-Type-Options"])
    }

    @Test fun mergeRouteRequiresAdminAndRewiresOffers() = withApp { e ->
        val user = e.client.register("normal@shop.de"); val admin = e.admin()
        val offers = e.client.get("/api/offers").body<OffersResponse>().offers
        val src = offers.first { it.title == "Spaghetti" }.productId!!; val target = offers.first { it.title == "Basmati Reis" }.productId!!
        assertEquals(HttpStatusCode.Forbidden, e.client.post("/api/admin/products/$src/merge") { bearerAuth(user); contentType(ContentType.Application.Json); setBody(MergeRequest(target)) }.status)
        val same = e.client.post("/api/admin/products/$src/merge") { bearerAuth(admin); contentType(ContentType.Application.Json); setBody(MergeRequest(src)) }
        assertEquals(HttpStatusCode.BadRequest, same.status); assertEquals("merge_same", same.body<ErrorResponse>().code)
        val before = e.client.get("/api/admin/products") { bearerAuth(admin) }.body<AdminProductList>().total
        val merged = e.client.post("/api/admin/products/$src/merge") { bearerAuth(admin); contentType(ContentType.Application.Json); setBody(MergeRequest(target)) }.body<AdminProductDetail>()
        assertEquals(target, merged.id); assertTrue(merged.names.any { it.rawName == "Spaghetti" })
        assertEquals(before - 1, e.client.get("/api/admin/products") { bearerAuth(admin) }.body<AdminProductList>().total)
        assertEquals(HttpStatusCode.NotFound, e.client.get("/api/admin/products/$src") { bearerAuth(admin) }.status)
        val after = e.client.get("/api/offers").body<OffersResponse>().offers
        assertEquals(target, after.first { it.title == "Spaghetti" }.productId, "das Spaghetti-Angebot gehört jetzt zum Ziel-Produkt")
        assertTrue(e.client.get("/api/admin/audit") { bearerAuth(admin) }.body<List<AuditEntry>>().any { it.action == "merge" })
        assertTrue(e.client.get("/api/admin/products/$target/duplicates") { bearerAuth(admin) }.status == HttpStatusCode.OK)
    }

    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 0x49, 0x48, 0x44, 0x52, 0, 0, 0, 1, 0, 0, 0, 1)

    @Test fun adminCanUploadOwnImageAndItIsServedSafely() = withApp { e ->
        val admin = e.admin(); val user = e.client.register("normal@shop.de")
        val pid = e.client.get("/api/admin/products?q=Haferdrink") { bearerAuth(admin) }.body<AdminProductList>().items.single().id
        // Nur Admins dürfen hochladen
        assertEquals(HttpStatusCode.Forbidden, e.client.post("/api/admin/products/$pid/images/upload") { bearerAuth(user); contentType(ContentType.Image.PNG); setBody(PNG) }.status)
        assertEquals(HttpStatusCode.Unauthorized, e.client.post("/api/admin/products/$pid/images/upload") { contentType(ContentType.Image.PNG); setBody(PNG) }.status)
        // Kein Bild (Text, SVG mit Skript) wird abgelehnt, egal was der Content-Type behauptet
        for (bad in listOf("hello".toByteArray(), "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".toByteArray()))
            assertEquals(HttpStatusCode.BadRequest, e.client.post("/api/admin/products/$pid/images/upload") { bearerAuth(admin); contentType(ContentType.Image.PNG); setBody(bad) }.status)
        // Zu groß
        val big = e.client.post("/api/admin/products/$pid/images/upload") { bearerAuth(admin); contentType(ContentType.Image.PNG); setBody(PNG + ByteArray(4 * 1024 * 1024)) }
        assertEquals(HttpStatusCode.PayloadTooLarge, big.status, big.bodyAsText())
        // Gültiges PNG
        val d = e.client.post("/api/admin/products/$pid/images/upload?primary=true") { bearerAuth(admin); contentType(ContentType.Image.PNG); setBody(PNG) }.body<AdminProductDetail>()
        val img = d.images.single { it.url.startsWith("/media/") }
        assertTrue(img.primary)
        val served = e.client.get(img.url)
        assertEquals(HttpStatusCode.OK, served.status)
        assertEquals("image/png", served.headers["Content-Type"])
        assertEquals("nosniff", served.headers["X-Content-Type-Options"])
        assertContentEquals(PNG, served.body<ByteArray>())
        assertEquals(HttpStatusCode.NotFound, e.client.get("/media/" + "0".repeat(64)).status)
        assertEquals(HttpStatusCode.NotFound, e.client.get("/media/..%2F..%2Fetc").status)
        // Das Bild erscheint in den öffentlichen Angeboten
        assertTrue(e.client.get("/api/offers").body<OffersResponse>().offers.any { it.imageUrl == img.url })
        // Entfernen löscht auch die Datei
        e.client.delete("/api/admin/images/${img.id}") { bearerAuth(admin) }
        assertEquals(HttpStatusCode.NotFound, e.client.get(img.url).status)
    }

    @Test fun adminApiNeedsAFreshLogin() = withApp { e ->
        val fresh = e.admin()
        assertEquals(HttpStatusCode.OK, e.client.get("/api/admin/products") { bearerAuth(fresh) }.status)
        // Gleiches Konto, aber Token vor 13 Stunden ausgestellt (noch gültig, aber zu alt für die Verwaltung)
        val uid = e.db.findUser("admin@shop.de")!!.id
        val old = com.auth0.jwt.JWT.create().withIssuer("veganmarket").withAudience("veganmarket-app").withSubject(uid.toString()).withClaim("tv", e.db.tokenVersion(uid) ?: 0)
            .withIssuedAt(java.util.Date(System.currentTimeMillis() - 13L * 3600 * 1000)).withExpiresAt(java.util.Date(System.currentTimeMillis() + 3600_000))
            .sign(com.auth0.jwt.algorithms.Algorithm.HMAC256("test"))
        val r = e.client.get("/api/admin/products") { bearerAuth(old) }
        assertEquals(HttpStatusCode.Unauthorized, r.status)
        // Normale Nutzer-Funktionen funktionieren mit dem alten Token weiterhin
        assertEquals(HttpStatusCode.OK, e.client.get("/api/me/profile") { bearerAuth(old) }.status)
    }
}
