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
import kotlin.test.*

class TransferTest {
    @Test fun codeIsSixDigitsOneShotAndExpires() = runBlocking {
        var t = 0L
        val s = TransferStore(MemoryCache(now = { t }), ttlMs = 300_000)
        val code = assertNotNull(s.put(listOf(TransferItem("Milch"), TransferItem("Brot", true))))
        assertTrue(Regex("\\d{6}").matches(code))
        t = 299_000
        assertEquals(listOf("Milch", "Brot"), s.take(code)?.map { it.text })
        assertNull(s.take(code), "einmalig")
        t = 0; val c2 = assertNotNull(s.put(listOf(TransferItem("x")))); t = 300_001
        assertNull(s.take(c2), "nach 5 Minuten abgelaufen")
    }

    @Test fun rejectsBadInput() = runBlocking {
        val s = TransferStore(MemoryCache())
        assertNull(s.put(emptyList()))
        assertNull(s.put(listOf(TransferItem(" "))))
        assertNull(s.put(List(TransferStore.MAX_ITEMS + 1) { TransferItem("a") }))
        assertNull(s.put(listOf(TransferItem("a".repeat(256)))))
        assertNull(s.take("12345")); assertNull(s.take("12345a")); assertNull(s.take("../etc"))
    }

    @Test fun apiRoundTripAndGuessingIsLimited() = testApplication {
        val db = newTestDb("tr"); val store = ProductStore()
        val repo = OfferRepository(listOf(DemoProvider()), store = store, imageDelayMs = 0).also { runBlocking { it.refresh() } }
        application { module(ServerConfig(jwtSecret = "test-secret-test-secret-test-secret!"), repo, db, store, ProductAdmin(store, 3)) }
        val c = createClient { install(ContentNegotiation) { json() } }
        val created = c.post("/api/transfer") { contentType(ContentType.Application.Json); setBody(TransferRequest(listOf(TransferItem("Hafermilch")))) }
        assertEquals(HttpStatusCode.Created, created.status)
        val code = created.body<TransferCreated>().code
        assertEquals(listOf("Hafermilch"), c.get("/api/transfer/$code").body<TransferPayload>().items.map { it.text })
        assertEquals(HttpStatusCode.NotFound, c.get("/api/transfer/$code").status)
        var limited = false
        repeat(15) { if (c.get("/api/transfer/000000").status == HttpStatusCode.TooManyRequests) limited = true }
        assertTrue(limited, "Raten wird je IP gebremst")
    }

    @Test fun shoppingItemsCarryTheCurrentOffer() = testApplication {
        val db = newTestDb("sh"); val store = ProductStore()
        val repo = OfferRepository(listOf(DemoProvider()), store = store, imageDelayMs = 0).also { runBlocking { it.refresh() } }
        application { module(ServerConfig(jwtSecret = "test-secret-test-secret-test-secret!"), repo, db, store, ProductAdmin(store, 3)) }
        val c = createClient { install(ContentNegotiation) { json() } }
        val token = c.post("/api/auth/register") { contentType(ContentType.Application.Json); setBody(AuthRequest("liste@example.com", "passwort123")) }.body<AuthResponse>().token
        val offer = repo.offers.first()
        val added = c.post("/api/me/shopping") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(NewShoppingItem("${offer.title} (x)", offer.id)) }.body<ShoppingItem>()
        assertEquals(offer.title, added.offer?.title)
        c.post("/api/me/shopping") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(NewShoppingItem("Salz", null)) }
        val list = c.get("/api/me/shopping") { bearerAuth(token) }.body<List<ShoppingItem>>()
        assertEquals(offer.id, list.first().offer?.id)
        assertNull(list.last().offer)
    }
}
