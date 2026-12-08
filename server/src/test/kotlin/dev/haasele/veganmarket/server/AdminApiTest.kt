package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.server.providers.DemoProvider
import dev.haasele.veganmarket.shared.*
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.*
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
}
