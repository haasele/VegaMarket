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
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ApiTest {
    private fun withApp(block: suspend io.ktor.server.testing.ApplicationTestBuilder.(io.ktor.client.HttpClient) -> Unit) = testApplication {
        val repo = OfferRepository(listOf(DemoProvider())).also { runBlocking { it.refresh() } }
        val db = Db("jdbc:sqlite:" + java.io.File.createTempFile("pk-test", ".db").also { it.deleteOnExit() }.absolutePath)
        application { module(ServerConfig(jwtSecret = "test"), repo, db) }
        val client = createClient { install(ContentNegotiation) { json() } }
        block(client)
    }

    @Test
    fun veganOnlyNeverContainsNonVegan() = withApp { client ->
        val r: OffersResponse = client.get("/api/offers?mode=VEGAN_ONLY").body()
        assertTrue(r.offers.isNotEmpty())
        assertTrue(r.offers.all { it.diet == Diet.VEGAN && it.confidence >= ModeFilter.STRICT_CONFIDENCE })
        assertEquals(0, r.hiddenCount)
    }

    @Test
    fun guestCannotUseFavorites() = withApp { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/me/favorites").status)
    }

    @Test
    fun registerLoginAndPersist() = withApp { client ->
        val auth: AuthResponse = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json); setBody(AuthRequest("a@b.de", "passwort123"))
        }.body()
        client.put("/api/me/settings") {
            bearerAuth(auth.token); contentType(ContentType.Application.Json)
            setBody(UserSettings(mode = ViewMode.VEGAN, retailers = setOf(Retailer.LIDL)))
        }
        val s: UserSettings = client.get("/api/me/settings") { bearerAuth(auth.token) }.body()
        assertEquals(ViewMode.VEGAN, s.mode)
        assertEquals(setOf(Retailer.LIDL), s.retailers)

        val dup = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json); setBody(AuthRequest("a@b.de", "passwort123"))
        }
        assertEquals(HttpStatusCode.Conflict, dup.status)
        val bad = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json); setBody(AuthRequest("a@b.de", "falsch"))
        }
        assertEquals(HttpStatusCode.Unauthorized, bad.status)
    }
}
