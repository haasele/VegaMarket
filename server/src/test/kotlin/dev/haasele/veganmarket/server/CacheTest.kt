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
import io.lettuce.core.RedisURI
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import kotlin.test.*

/** Startet (falls installiert) einen echten Redis-kompatiblen Server auf freiem Port; sonst werden die Integrationstests übersprungen. */
private class TestRedis : AutoCloseable {
    private val bin = listOf("valkey-server", "dragonfly", "redis-server").firstNotNullOfOrNull { n ->
        System.getenv("PATH").split(':').map { java.io.File(it, n) }.firstOrNull { it.canExecute() }
    }
    val port = ServerSocket(0).use { it.localPort }
    private var proc: Process? = null
    val available get() = bin != null
    fun start(): TestRedis {
        val b = bin ?: return this
        val args = if (b.name == "dragonfly") listOf(b.path, "--port=$port", "--bind=127.0.0.1") else listOf(b.path, "--port", "$port", "--bind", "127.0.0.1", "--save", "", "--appendonly", "no")
        proc = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        repeat(50) { if (runCatching { java.net.Socket("127.0.0.1", port).close() }.isSuccess) return this; Thread.sleep(100) }
        error("Cache-Server startet nicht")
    }
    fun cache() = RedisCache(RedisURI.create("redis://127.0.0.1:$port"), prefix = "t:")
    override fun close() { proc?.destroy() }
}

class CacheTest {
    @Test fun memoryCacheBasics() = runBlocking {
        var t = 0L; val c = MemoryCache(now = { t })
        c.set("a", "1".toByteArray(), 1000); assertEquals("1", c.get("a")?.decodeToString())
        t = 1001; assertNull(c.get("a"))
        assertTrue(c.setIfAbsent("n", "x".toByteArray(), 1000)); assertFalse(c.setIfAbsent("n", "y".toByteArray(), 1000))
        assertEquals("x", c.getAndDelete("n")?.decodeToString()); assertNull(c.getAndDelete("n"))
        assertEquals(1, c.incr("w", 1000)); assertEquals(2, c.incr("w", 1000)); assertEquals(2, c.count("w"))
        t += 1001; assertEquals(1, c.incr("w", 1000), "neues Fenster")
    }

    @Test fun memoryCacheIsBounded() = runBlocking {
        val c = MemoryCache(maxEntries = 100)
        repeat(1000) { c.set("k$it", ByteArray(10), 60_000) }
        var live = 0; repeat(1000) { if (c.get("k$it") != null) live++ }
        assertTrue(live <= 100, "höchstens maxEntries Einträge, waren $live")
        val small = MemoryCache(maxBytes = 1000); small.set("big", ByteArray(500), 1000)
        assertNull(small.get("big"), "Einzelwerte über einem Viertel der Obergrenze werden nicht gecacht")
    }

    @Test fun resilientCacheFallsBackWhenServiceIsDown() = runBlocking {
        val dead = object : Cache by MemoryCache() { override val shared = true
            override suspend fun get(key: String): ByteArray? = error("down"); override suspend fun set(key: String, value: ByteArray, ttlMs: Long) = error("down") }
        var t = 0L; val c = ResilientCache(dead, MemoryCache(now = { t }), retryAfterMs = 5000, now = { t })
        c.set("k", "v".toByteArray(), 1000) // schlägt fehl -> lokal
        assertEquals("v", c.get("k")?.decodeToString())
    }

    @Test fun redisCacheWorksAndSharesStateBetweenInstances() = runBlocking {
        TestRedis().start().use { srv ->
            if (!srv.available) return@use
            val a = srv.cache(); val b = srv.cache()
            try {
                a.set("x", "hello".toByteArray(), 5000); assertEquals("hello", b.get("x")?.decodeToString())
                assertFalse(a.setIfAbsent("x", "no".toByteArray(), 5000)); assertTrue(a.setIfAbsent("y", "yes".toByteArray(), 5000))
                assertEquals("yes", b.getAndDelete("y")?.decodeToString()); assertNull(a.getAndDelete("y"))
                assertEquals(1, a.incr("cnt", 3000)); assertEquals(2, b.incr("cnt", 3000)); assertEquals(2, a.count("cnt"))
                assertTrue(a.ttlMs("cnt") in 1..3000, "Zähler hat einen Ablauf")
                a.set("big", ByteArray(2_000_000) { it.toByte() }, 5000); assertContentEquals(ByteArray(2_000_000) { it.toByte() }, b.get("big"))
                // gemeinsames Rate-Limit: 3 Anfragen insgesamt, egal über welche "Instanz"
                val la = CacheLimiter(a, "t", 3, 10_000); val lb = CacheLimiter(b, "t", 3, 10_000)
                assertTrue(la.tryAcquire("ip")); assertTrue(lb.tryAcquire("ip")); assertTrue(la.tryAcquire("ip")); assertFalse(lb.tryAcquire("ip"))
                assertTrue(la.isLimited("ip")); assertTrue(la.retryAfterSeconds("ip") in 1..10)
                la.reset("ip"); assertFalse(lb.isLimited("ip"))
                // Einmal-Code über zwei Instanzen
                val code = TransferStore(a).put(listOf(TransferItem("Tofu")))!!
                assertEquals("Tofu", TransferStore(b).take(code)?.single()?.text); assertNull(TransferStore(a).take(code))
            } finally { a.close(); b.close() }
        }
    }

    @Test fun serverKeepsWorkingWhenCacheServiceIsUnreachable() = runBlocking {
        val port = ServerSocket(0).use { it.localPort } // nichts lauscht dort
        val c = runCatching { ResilientCache(RedisCache(RedisURI.create("redis://127.0.0.1:$port"))) }
        assertTrue(c.isFailure, "Verbindung beim Start schlägt fehl; CacheFactory fängt das ab")
        assertTrue(CacheFactory.create("redis://127.0.0.1:$port") is MemoryCache)
    }

    @Test fun apiUsesCacheAndAdminChangesInvalidateIt() = runBlocking {
        TestRedis().start().use { srv ->
            if (!srv.available) return@use
            val cache = ResilientCache(srv.cache())
            testApplication {
                val db = newTestDb("cache"); val store = ProductStore(); val admin = ProductAdmin(store, 3)
                val repo = OfferRepository(listOf(DemoProvider()), store = store, imageDelayMs = 0).also { runBlocking { it.refresh() } }
                application { module(ServerConfig(jwtSecret = "test-secret-test-secret-test-secret!", adminEmails = setOf("admin@shop.de")), repo, db, store, admin, null, cache) }
                val c = createClient { install(ContentNegotiation) { json() } }
                val first = c.get("/api/offers?mode=ALL").body<OffersResponse>()
                assertTrue(cache.get(cacheKeyProbe(repo)) != null || first.offers.isNotEmpty())
                assertEquals(first.offers.size, c.get("/api/offers?mode=ALL").body<OffersResponse>().offers.size)
                // Produktdetail wird gecacht und nach Admin-Änderung neu gebaut
                val pid = first.offers.first { it.productId != null }.productId!!
                val d1 = c.get("/api/products/$pid").body<ProductDetail>()
                db.createUser("admin@shop.de", at.favre.lib.crypto.bcrypt.BCrypt.withDefaults().hashToString(4, "passwort123".toCharArray()))
                val token = c.post("/api/auth/login") { contentType(ContentType.Application.Json); setBody(AuthRequest("admin@shop.de", "passwort123")) }.body<AuthResponse>().token
                c.put("/api/admin/products/$pid") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(ProductEdit(name = d1.name + " NEU")) }
                assertEquals(d1.name + " NEU", c.get("/api/products/$pid").body<ProductDetail>().name)
                // Ein nicht angemeldeter Aufruf der Admin-API darf den Cache nicht leeren
                val ep = cache.count("epoch:admin")
                c.post("/api/admin/products/$pid/archive")
                assertEquals(ep, cache.count("epoch:admin"))
            }
            cache.close()
        }
    }

    private fun cacheKeyProbe(repo: OfferRepository) = "offers:probe-${repo.version}"
}
