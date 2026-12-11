package dev.haasele.veganmarket.server

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import dev.haasele.veganmarket.server.providers.DemoProvider
import dev.haasele.veganmarket.shared.*
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.*
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Date
import kotlin.test.*

class SecurityApiTest {
    private class Env(val client: io.ktor.client.HttpClient, val db: Db)

    private fun withApp(config: ServerConfig = ServerConfig(jwtSecret = "test-secret-test-secret-test-secret!"), block: suspend ApplicationTestBuilder.(Env) -> Unit) = testApplication {
        val db = newTestDb("sec"); val store = ProductStore()
        val repo = OfferRepository(listOf(DemoProvider()), store = store, imageDelayMs = 0).also { runBlocking { it.refresh() } }
        application { module(config, repo, db, store, ProductAdmin(store, 3)) }
        block(Env(createClient { install(ContentNegotiation) { json() } }, db))
    }

    private suspend fun io.ktor.client.HttpClient.register(email: String, pw: String = "passwort123"): HttpResponse =
        post("/api/auth/register") { contentType(ContentType.Application.Json); setBody(AuthRequest(email, pw)) }
    private suspend fun io.ktor.client.HttpClient.login(email: String, pw: String, ip: String? = null): HttpResponse =
        post("/api/auth/login") { contentType(ContentType.Application.Json); ip?.let { header("X-Forwarded-For", it) }; setBody(AuthRequest(email, pw)) }
    private suspend fun io.ktor.client.HttpClient.token(email: String, pw: String = "passwort123") = register(email, pw).body<AuthResponse>().token
    private suspend fun io.ktor.client.HttpClient.profile(t: String) = get("/api/me/profile") { bearerAuth(t) }.status

    // ------------------------------------------------------------------ Header / Eingabegrenzen

    @Test fun securityHeadersAreSentAndHstsFollowsConfig() = withApp(ServerConfig(jwtSecret = "x".repeat(40), hsts = true)) { e ->
        val r = e.client.get("/api/health")
        assertEquals("nosniff", r.headers["X-Content-Type-Options"]); assertEquals("DENY", r.headers["X-Frame-Options"])
        assertEquals("no-referrer", r.headers["Referrer-Policy"]); assertEquals("same-origin", r.headers["Cross-Origin-Opener-Policy"])
        assertTrue(r.headers["Strict-Transport-Security"]!!.contains("max-age=31536000"))
        assertTrue(r.headers["Permissions-Policy"]!!.contains("camera=()"))
    }

    @Test fun noHstsInDevelopment() = withApp(ServerConfig(jwtSecret = "x".repeat(40), hsts = false)) { e ->
        assertNull(e.client.get("/api/health").headers["Strict-Transport-Security"])
    }

    @Test fun accountResponsesAreNotCacheable() = withApp { e ->
        val t = e.client.token("a@shop.de")
        assertEquals("no-store", e.client.get("/api/me/profile") { bearerAuth(t) }.headers["Cache-Control"])
    }

    @Test fun malformedJsonIsA400NotA500() = withApp { e ->
        val r = e.client.post("/api/auth/login") { contentType(ContentType.Application.Json); setBody("{kaputt") }
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertFalse(r.bodyAsText().contains("Exception"), "keine internen Details")
    }

    @Test fun oversizedBodiesAreRejected() = withApp { e ->
        val r = e.client.post("/api/auth/login") { contentType(ContentType.Application.Json); setBody("{\"email\":\"" + "a".repeat(200_000) + "\",\"password\":\"x\"}") }
        assertEquals(HttpStatusCode.PayloadTooLarge, r.status)
    }

    // ------------------------------------------------------------------ Passwörter / Konten

    @Test fun passwordLengthIsEnforcedBothWays() = withApp { e ->
        assertEquals("password_short", e.client.register("a@shop.de", "kurz").body<ErrorResponse>().code)
        assertEquals("password_long", e.client.register("b@shop.de", "x".repeat(73)).body<ErrorResponse>().code)
        assertEquals(HttpStatusCode.OK, e.client.register("c@shop.de", "x".repeat(72)).status)
    }

    @Test fun emailFormatIsValidated() = withApp(ServerConfig(jwtSecret = "x".repeat(40), limits = RateLimits(registrationsPerIpPerHour = 100))) { e ->
        listOf("kaputt", "a@b", "@shop.de", "a b@shop.de", "a@@shop.de", "a@shop").forEach {
            assertEquals(HttpStatusCode.BadRequest, e.client.register(it).status, it)
        }
    }

    @Test fun unknownUserAndWrongPasswordLookIdentical() = withApp { e ->
        e.client.token("known@shop.de")
        val a = e.client.login("known@shop.de", "falsches-passwort"); val b = e.client.login("unknown@shop.de", "falsches-passwort")
        assertEquals(a.status, b.status); assertEquals(a.bodyAsText(), b.bodyAsText())
    }

    @Test fun adminAddressesCannotBeClaimedPublicly() = withApp(ServerConfig(jwtSecret = "x".repeat(40), adminEmails = setOf("admin@shop.de"))) { e ->
        val r = e.client.register("Admin@Shop.de")
        assertEquals(HttpStatusCode.Conflict, r.status); assertEquals("email_taken", r.body<ErrorResponse>().code, "gleiche Antwort wie bei normalem 'vergeben'")
        assertNull(e.db.findUser("admin@shop.de"))
    }

    @Test fun adminBootstrapCreatesTheAccountOnlyWithAStrongInitialPassword() = withApp { e ->
        val weak = ServerConfig(jwtSecret = "x".repeat(40), adminEmails = setOf("admin@shop.de"), adminInitialPassword = "kurz")
        bootstrapAdmins(e.db, weak); assertNull(e.db.findUser("admin@shop.de"))
        val ok = ServerConfig(jwtSecret = "x".repeat(40), adminEmails = setOf("admin@shop.de"), adminInitialPassword = "ein-gutes-passwort")
        bootstrapAdmins(e.db, ok); assertNotNull(e.db.findUser("admin@shop.de"))
        val before = e.db.findUser("admin@shop.de")!!.passwordHash
        bootstrapAdmins(e.db, ServerConfig(jwtSecret = "x".repeat(40), adminEmails = setOf("admin@shop.de"), adminInitialPassword = "ganz-anderes-passwort"))
        assertEquals(before, e.db.findUser("admin@shop.de")!!.passwordHash, "ein vorhandenes Konto wird nie überschrieben")
    }

    // ------------------------------------------------------------------ Brute-Force / Limits

    @Test fun repeatedFailuresLockTheAccountEvenForTheRightPassword() = withApp(ServerConfig(jwtSecret = "x".repeat(40), limits = RateLimits(loginFailuresPerEmail = 3, loginFailuresPerIp = 100))) { e ->
        e.client.token("victim@shop.de")
        repeat(3) { assertEquals(HttpStatusCode.Unauthorized, e.client.login("victim@shop.de", "falsch$it").status) }
        val locked = e.client.login("victim@shop.de", "passwort123")
        assertEquals(HttpStatusCode.TooManyRequests, locked.status); assertEquals("too_many_requests", locked.body<ErrorResponse>().code)
        assertNotNull(locked.headers["Retry-After"])
    }

    @Test fun successfulLoginsDoNotCountAndResetTheCounter() = withApp(ServerConfig(jwtSecret = "x".repeat(40), limits = RateLimits(loginFailuresPerEmail = 3, loginFailuresPerIp = 100))) { e ->
        e.client.token("user@shop.de")
        repeat(2) { e.client.login("user@shop.de", "falsch") }
        assertEquals(HttpStatusCode.OK, e.client.login("user@shop.de", "passwort123").status)
        repeat(2) { e.client.login("user@shop.de", "falsch") } // Zähler wurde zurückgesetzt: 2 weitere Fehlversuche sind wieder erlaubt
        assertEquals(HttpStatusCode.OK, e.client.login("user@shop.de", "passwort123").status)
    }

    @Test fun ipBasedFailureLimitStopsCredentialStuffingAcrossAccounts() = withApp(ServerConfig(jwtSecret = "x".repeat(40), limits = RateLimits(loginFailuresPerIp = 4, loginFailuresPerEmail = 100))) { e ->
        repeat(4) { assertEquals(HttpStatusCode.Unauthorized, e.client.login("nobody$it@shop.de", "x").status) }
        assertEquals(HttpStatusCode.TooManyRequests, e.client.login("nobody99@shop.de", "x").status)
    }

    @Test fun registrationsAreLimitedPerIp() = withApp(ServerConfig(jwtSecret = "x".repeat(40), limits = RateLimits(registrationsPerIpPerHour = 2))) { e ->
        assertEquals(HttpStatusCode.OK, e.client.register("r1@shop.de").status); assertEquals(HttpStatusCode.OK, e.client.register("r2@shop.de").status)
        assertEquals(HttpStatusCode.TooManyRequests, e.client.register("r3@shop.de").status)
    }

    @Test fun generalApiLimitPerIp() = withApp(ServerConfig(jwtSecret = "x".repeat(40), limits = RateLimits(apiPerIpPerMinute = 5))) { e ->
        repeat(5) { assertEquals(HttpStatusCode.OK, e.client.get("/api/health").status) }
        val r = e.client.get("/api/health"); assertEquals(HttpStatusCode.TooManyRequests, r.status); assertNotNull(r.headers["Retry-After"])
    }

    @Test fun forwardedForIsIgnoredUnlessTheProxyIsTrusted() {
        // Ohne TRUST_PROXY zählt die Verbindungs-IP: wechselnde X-Forwarded-For-Werte umgehen das Limit NICHT
        withApp(ServerConfig(jwtSecret = "x".repeat(40), trustProxy = false, limits = RateLimits(loginFailuresPerIp = 3, loginFailuresPerEmail = 100))) { e ->
            repeat(3) { assertEquals(HttpStatusCode.Unauthorized, e.client.login("n$it@shop.de", "x", ip = "9.9.9.$it").status) }
            assertEquals(HttpStatusCode.TooManyRequests, e.client.login("n9@shop.de", "x", ip = "9.9.9.200").status)
        }
        // Mit TRUST_PROXY zählt der vom Proxy gesetzte Wert: verschiedene Clients haben getrennte Limits
        withApp(ServerConfig(jwtSecret = "x".repeat(40), trustProxy = true, limits = RateLimits(loginFailuresPerIp = 3, loginFailuresPerEmail = 100))) { e ->
            repeat(3) { assertEquals(HttpStatusCode.Unauthorized, e.client.login("n$it@shop.de", "x", ip = "1.1.1.1").status) }
            assertEquals(HttpStatusCode.TooManyRequests, e.client.login("n9@shop.de", "x", ip = "1.1.1.1").status)
            assertEquals(HttpStatusCode.Unauthorized, e.client.login("n9@shop.de", "x", ip = "2.2.2.2").status)
        }
    }

    // ------------------------------------------------------------------ Tokens

    @Test fun tokensWithWrongAudienceIssuerOrWithoutVersionAreRejected() = withApp(ServerConfig(jwtSecret = "s".repeat(40))) { e ->
        val t = e.client.token("a@shop.de"); val uid = JWT.decode(t).subject
        val alg = Algorithm.HMAC256("s".repeat(40))
        fun forged(block: com.auth0.jwt.JWTCreator.Builder.() -> Unit) = JWT.create().withSubject(uid).withExpiresAt(Date(System.currentTimeMillis() + 60_000)).apply(block).sign(alg)
        assertEquals(HttpStatusCode.OK, e.client.profile(t))
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile(forged { withIssuer("veganmarket"); withClaim("tv", 0) }), "ohne Audience")
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile(forged { withIssuer("fremd"); withAudience("veganmarket-app"); withClaim("tv", 0) }), "falscher Aussteller")
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile(forged { withIssuer("veganmarket"); withAudience("veganmarket-app") }), "ohne Token-Version")
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile(forged { withIssuer("veganmarket"); withAudience("veganmarket-app"); withClaim("tv", 7) }), "falsche Version")
        val wrongKey = JWT.create().withIssuer("veganmarket").withAudience("veganmarket-app").withSubject(uid).withClaim("tv", 0).sign(Algorithm.HMAC256("anderer-schluessel-anderer-schluessel"))
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile(wrongKey))
        val none = JWT.create().withIssuer("veganmarket").withAudience("veganmarket-app").withSubject(uid).withClaim("tv", 0).sign(Algorithm.none())
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile(none), "alg=none wird abgelehnt")
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile("kein.jwt.token"))
    }

    @Test fun tokensExpireAfterFourteenDays() = withApp { e ->
        val exp = JWT.decode(e.client.token("a@shop.de")).expiresAt.time - System.currentTimeMillis()
        assertTrue(exp in (13L * 24 * 3600 * 1000)..(14L * 24 * 3600 * 1000 + 60_000), "Ablauf ca. 14 Tage, war ${exp / 3_600_000} h")
    }

    @Test fun changingThePasswordRevokesOtherSessionsAndKeepsThisOne() = withApp { e ->
        val old = e.client.token("a@shop.de")
        val bad = e.client.post("/api/me/password") { bearerAuth(old); contentType(ContentType.Application.Json); setBody(ChangePasswordRequest("falsch", "neues-passwort-1")) }
        assertEquals(HttpStatusCode.Forbidden, bad.status); assertEquals(HttpStatusCode.OK, e.client.profile(old))
        val weak = e.client.post("/api/me/password") { bearerAuth(old); contentType(ContentType.Application.Json); setBody(ChangePasswordRequest("passwort123", "kurz")) }
        assertEquals("password_short", weak.body<ErrorResponse>().code)
        val ok = e.client.post("/api/me/password") { bearerAuth(old); contentType(ContentType.Application.Json); setBody(ChangePasswordRequest("passwort123", "neues-passwort-1")) }
        assertEquals(HttpStatusCode.OK, ok.status)
        val fresh = ok.body<AuthResponse>().token
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile(old), "alte Sitzungen sind sofort ungültig")
        assertEquals(HttpStatusCode.OK, e.client.profile(fresh))
        assertEquals(HttpStatusCode.Unauthorized, e.client.login("a@shop.de", "passwort123").status, "altes Passwort gilt nicht mehr")
        assertEquals(HttpStatusCode.OK, e.client.login("a@shop.de", "neues-passwort-1").status)
    }

    @Test fun logoutEverywhereRevokesAllTokens() = withApp { e ->
        val t = e.client.token("a@shop.de"); val second = e.client.login("a@shop.de", "passwort123").body<AuthResponse>().token
        assertEquals(HttpStatusCode.NoContent, e.client.post("/api/me/logout-all") { bearerAuth(t) }.status)
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile(t)); assertEquals(HttpStatusCode.Unauthorized, e.client.profile(second))
        assertEquals(HttpStatusCode.OK, e.client.profile(e.client.login("a@shop.de", "passwort123").body<AuthResponse>().token))
    }

    @Test fun deletingTheAccountRemovesAllPersonalData() = withApp { e ->
        val t = e.client.token("gone@shop.de"); val uid = JWT.decode(t).subject.toLong()
        val offers = e.client.get("/api/offers").body<OffersResponse>().offers; val o = offers.first()
        e.client.put("/api/me/favorites/${o.id}") { bearerAuth(t) }
        e.client.post("/api/me/shopping") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(NewShoppingItem("Milch")) }
        e.client.post("/api/products/${o.productId}/reports") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(ReportRequest(ReportType.WRONG_IMAGE)) }
        val wrong = e.client.delete("/api/me") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(DeleteAccountRequest("falsch")) }
        assertEquals(HttpStatusCode.Forbidden, wrong.status); assertNotNull(e.db.userEmail(uid))
        assertEquals(HttpStatusCode.NoContent, e.client.delete("/api/me") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(DeleteAccountRequest("passwort123")) }.status)
        assertNull(e.db.userEmail(uid)); assertTrue(e.db.favorites(uid).isEmpty()); assertTrue(e.db.shopping(uid).isEmpty())
        assertEquals(HttpStatusCode.Unauthorized, e.client.profile(t), "das Token ist nach dem Löschen wertlos")
        assertEquals(HttpStatusCode.Unauthorized, e.client.login("gone@shop.de", "passwort123").status)
    }

    // ------------------------------------------------------------------ Zugriffsschutz / Eingaben

    @Test fun usersCannotTouchOtherUsersShoppingItems() = withApp { e ->
        val a = e.client.token("a@shop.de"); val b = e.client.token("b@shop.de")
        val item = e.client.post("/api/me/shopping") { bearerAuth(a); contentType(ContentType.Application.Json); setBody(NewShoppingItem("Geheim")) }.body<ShoppingItem>()
        assertEquals(HttpStatusCode.NotFound, e.client.post("/api/me/shopping/${item.id}/toggle") { bearerAuth(b) }.status)
        e.client.delete("/api/me/shopping/${item.id}") { bearerAuth(b) }
        assertEquals(1, e.client.get("/api/me/shopping") { bearerAuth(a) }.body<List<ShoppingItem>>().size, "B konnte das Element von A nicht löschen")
        assertTrue(e.client.get("/api/me/shopping") { bearerAuth(b) }.body<List<ShoppingItem>>().isEmpty())
    }

    @Test fun inputLengthsAndListSizesAreCapped() = withApp { e ->
        val t = e.client.token("a@shop.de")
        assertEquals(HttpStatusCode.BadRequest, e.client.put("/api/me/favorites/${"x".repeat(101)}") { bearerAuth(t) }.status)
        assertEquals(HttpStatusCode.BadRequest, e.client.post("/api/me/shopping") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(NewShoppingItem("y".repeat(256))) }.status)
        assertEquals(HttpStatusCode.BadRequest, e.client.post("/api/me/shopping") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(NewShoppingItem("ok", offerId = "z".repeat(101))) }.status)
        val uid = JWT.decode(t).subject.toLong()
        repeat(Db.MAX_SHOPPING) { assertNotNull(e.db.addShopping(uid, "i$it", null)) }
        assertEquals(HttpStatusCode.Conflict, e.client.post("/api/me/shopping") { bearerAuth(t); contentType(ContentType.Application.Json); setBody(NewShoppingItem("zu viel")) }.status)
    }

    @Test fun anonymousUsersCannotReachAccountOrAdminEndpoints() = withApp { e ->
        listOf("/api/me/profile", "/api/me/settings", "/api/me/favorites", "/api/me/shopping", "/api/admin/products", "/api/admin/reports", "/api/admin/audit").forEach {
            assertEquals(HttpStatusCode.Unauthorized, e.client.get(it).status, it)
        }
        assertEquals(HttpStatusCode.Unauthorized, e.client.delete("/api/me") { contentType(ContentType.Application.Json); setBody(DeleteAccountRequest("x")) }.status)
    }

    @Test fun searchTermsAreTruncated() = withApp { e ->
        assertEquals(HttpStatusCode.OK, e.client.get("/api/offers?q=" + "a".repeat(5000)).status)
    }

    // ------------------------------------------------------------------ Auslieferung der Web-App

    @Test fun webAppIsServedWithCspAndWithoutPathTraversal() {
        val dir = java.nio.file.Files.createTempDirectory("webapp").toFile().also { it.deleteOnExit() }
        File(dir, "index.html").writeText("<html>APP</html>"); File(dir, "app.js").writeText("//js"); File(dir, "app.js.map").writeText("{\"sources\":[]}")
        val secret = File(dir.parentFile, "geheim-${System.nanoTime()}.txt").also { it.writeText("GEHEIM"); it.deleteOnExit() }
        withApp(ServerConfig(jwtSecret = "x".repeat(40), webDir = dir.absolutePath)) { e ->
            val root = e.client.get("/")
            assertEquals(HttpStatusCode.OK, root.status); assertTrue(root.bodyAsText().contains("APP"))
            val csp = root.headers["Content-Security-Policy"].orEmpty()
            assertTrue("script-src 'self' 'wasm-unsafe-eval'" in csp && "frame-ancestors 'none'" in csp && "object-src 'none'" in csp, csp)
            assertEquals(HttpStatusCode.OK, e.client.get("/app.js").status)
            assertEquals(HttpStatusCode.NotFound, e.client.get("/app.js.map").status, "Source-Maps werden nicht ausgeliefert")
            assertEquals("OK", "OK".takeIf { e.client.get("/api/health").status == HttpStatusCode.OK }, "API bleibt erreichbar")
            for (p in listOf("/../${secret.name}", "/%2e%2e/${secret.name}", "/..%2f${secret.name}", "/%2e%2e%2f${secret.name}")) {
                val r = e.client.get(p)
                assertFalse(r.bodyAsText().contains("GEHEIM"), "Path-Traversal über $p")
            }
        }
    }

    @Test fun adminPageKeepsItsOwnStrictPolicy() = withApp { e ->
        val csp = e.client.get("/admin/").headers["Content-Security-Policy"].orEmpty()
        assertTrue("script-src 'self'" in csp && "default-src 'none'" in csp && "unsafe-inline" !in csp, csp)
    }

    @Test fun wrongContentTypeIsAClientErrorAndNoVersionBanner() = withApp { e ->
        val r = e.client.post("/api/auth/login") { contentType(ContentType.Text.Plain); setBody("x") }
        assertEquals(HttpStatusCode.UnsupportedMediaType, r.status)
        assertEquals("veganmarket", e.client.get("/api/health").headers["Server"])
    }
}
