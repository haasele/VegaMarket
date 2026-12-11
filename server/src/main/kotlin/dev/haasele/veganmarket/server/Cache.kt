package dev.haasele.veganmarket.server

import io.lettuce.core.ClientOptions
import io.lettuce.core.RedisClient
import io.lettuce.core.RedisURI
import io.lettuce.core.ScriptOutputType
import io.lettuce.core.SocketOptions
import io.lettuce.core.SetArgs
import io.lettuce.core.TimeoutOptions
import io.lettuce.core.codec.ByteArrayCodec
import io.lettuce.core.codec.RedisCodec
import io.lettuce.core.codec.StringCodec
import io.lettuce.core.api.async.RedisAsyncCommands
import kotlinx.coroutines.future.await
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Schlüssel-Wert-Cache mit Ablaufzeit. Zwei Betriebsarten:
 *  - [MemoryCache]: im Prozess (Standard, kein Zusatzdienst; je Instanz getrennt)
 *  - [RedisCache]: jeder Redis-kompatible Dienst (DragonflyDB, Valkey, KeyDB, Redis) über das RESP-Protokoll, von mehreren Instanzen geteilt
 * Verwendet nur Befehle, die alle kennen: GET, SET (NX/PX), GETDEL, DEL, PTTL und ein kleines Lua-Skript (EVAL).
 */
interface Cache {
    /** Wird der Zustand von mehreren Server-Instanzen geteilt? (Dann lohnt es sich, z. B. Rate-Limits hierhin zu legen.) */
    val shared: Boolean
    suspend fun get(key: String): ByteArray?
    suspend fun set(key: String, value: ByteArray, ttlMs: Long)
    suspend fun delete(key: String)
    /** Lesen und löschen in einem Schritt (einmalig abholbare Werte). */
    suspend fun getAndDelete(key: String): ByteArray?
    /** Nur setzen, wenn der Schlüssel frei ist. @return true, wenn gesetzt. */
    suspend fun setIfAbsent(key: String, value: ByteArray, ttlMs: Long): Boolean
    /** Zähler im festen Zeitfenster: erhöht um 1 (beim ersten Mal startet das Fenster) und liefert den neuen Stand. */
    suspend fun incr(key: String, windowMs: Long): Long
    /** Aktueller Zählerstand ohne zu erhöhen (0, wenn es keinen gibt). */
    suspend fun count(key: String): Long
    /** Restlaufzeit in ms (-1, wenn es den Schlüssel nicht gibt). */
    suspend fun ttlMs(key: String): Long
    fun close() {}
}

/** Cache im Arbeitsspeicher mit Obergrenzen (Einträge und Bytes); verdrängt bei Bedarf zuerst Abgelaufenes, dann das, was am frühesten abläuft. */
class MemoryCache(
    private val maxEntries: Int = 20_000,
    private val maxBytes: Long = 128L * 1024 * 1024,
    private val now: () -> Long = System::currentTimeMillis,
) : Cache {
    override val shared = false
    private class E(val v: ByteArray, val exp: Long)
    private class Counter(var n: Long, val exp: Long)
    private val m = ConcurrentHashMap<String, E>()
    private val counters = ConcurrentHashMap<String, Counter>()
    private val bytes = AtomicLong()

    private fun live(e: E?) = e != null && e.exp > now()

    override suspend fun get(key: String): ByteArray? { val e = m[key]; return if (live(e)) e!!.v else { if (e != null) remove(key, e); null } }

    private fun remove(key: String, e: E) { if (m.remove(key, e)) bytes.addAndGet(-e.v.size.toLong()) }

    override suspend fun set(key: String, value: ByteArray, ttlMs: Long) {
        if (value.size > maxBytes / 4) return // einzelne Riesen-Werte nicht cachen
        val old = m.put(key, E(value, now() + ttlMs)); if (old != null) bytes.addAndGet(-old.v.size.toLong())
        bytes.addAndGet(value.size.toLong())
        if (m.size > maxEntries || bytes.get() > maxBytes) evict()
    }

    @Synchronized private fun evict() {
        val t = now()
        m.entries.removeIf { (k, e) -> (e.exp <= t).also { if (it) bytes.addAndGet(-e.v.size.toLong()) } }
        counters.entries.removeIf { it.value.exp <= t }
        if (m.size <= maxEntries * 9 / 10 && bytes.get() <= maxBytes * 9 / 10) return
        for ((k, e) in m.entries.sortedBy { it.value.exp }) {
            if (m.size <= maxEntries * 8 / 10 && bytes.get() <= maxBytes * 8 / 10) break
            remove(k, e)
        }
    }

    override suspend fun delete(key: String) { m.remove(key)?.let { bytes.addAndGet(-it.v.size.toLong()) }; counters.remove(key) }

    override suspend fun getAndDelete(key: String): ByteArray? { val e = m.remove(key) ?: return null; bytes.addAndGet(-e.v.size.toLong()); return if (e.exp > now()) e.v else null }

    override suspend fun setIfAbsent(key: String, value: ByteArray, ttlMs: Long): Boolean {
        var set = false
        val t = now()
        val added = m.compute(key) { _, old -> if (old != null && old.exp > t) old else { set = true; E(value, t + ttlMs) } }
        if (set) { bytes.addAndGet(value.size.toLong()); if (m.size > maxEntries || bytes.get() > maxBytes) evict() }
        return set && added != null
    }

    override suspend fun incr(key: String, windowMs: Long): Long {
        val t = now()
        val c = counters.compute(key) { _, old -> if (old == null || old.exp <= t) Counter(1, t + windowMs) else old.also { it.n++ } }!!
        if (counters.size > maxEntries) evict()
        return c.n
    }

    override suspend fun count(key: String): Long = counters[key]?.takeIf { it.exp > now() }?.n ?: 0
    override suspend fun ttlMs(key: String): Long = (counters[key]?.exp ?: m[key]?.exp)?.let { it - now() }?.takeIf { it > 0 } ?: -1
}

/** Cache in einem Redis-kompatiblen Dienst (Lettuce, RESP). Schlüssel bekommen ein Präfix, damit sich mehrere Anwendungen eine Instanz teilen können. */
class RedisCache(uri: RedisURI, private val prefix: String = "vm:", commandTimeoutMs: Long = 400) : Cache {
    override val shared = true
    private val client: RedisClient = RedisClient.create()
    private val conn = run {
        client.options = ClientOptions.builder()
            .autoReconnect(true)
            // Nicht erreichbar: sofort Fehler statt Warteschlange (der Aufrufer weicht auf den lokalen Cache aus)
            .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
            .timeoutOptions(TimeoutOptions.enabled(Duration.ofMillis(commandTimeoutMs)))
            .socketOptions(SocketOptions.builder().connectTimeout(Duration.ofSeconds(2)).keepAlive(true).build())
            .build()
        client.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE), uri)
    }
    private val cmd: RedisAsyncCommands<String, ByteArray> = conn.async()

    private fun k(key: String) = prefix + key

    override suspend fun get(key: String): ByteArray? = cmd.get(k(key)).await()
    override suspend fun set(key: String, value: ByteArray, ttlMs: Long) { cmd.set(k(key), value, SetArgs.Builder.px(ttlMs)).await() }
    override suspend fun delete(key: String) { cmd.del(k(key)).await() }
    override suspend fun getAndDelete(key: String): ByteArray? = cmd.getdel(k(key)).await()
    override suspend fun setIfAbsent(key: String, value: ByteArray, ttlMs: Long): Boolean = cmd.set(k(key), value, SetArgs.Builder.nx().px(ttlMs)).await() == "OK"

    // Atomar: erhöhen und beim ersten Treffer (oder fehlendem Ablauf) die Fensterdauer setzen – so bleibt nie ein Zähler ohne Ablauf zurück.
    override suspend fun incr(key: String, windowMs: Long): Long =
        cmd.eval<Long>(INCR_SCRIPT, ScriptOutputType.INTEGER, arrayOf(k(key)), windowMs.toString().toByteArray()).await()

    override suspend fun count(key: String): Long = get(key)?.toString(Charsets.UTF_8)?.toLongOrNull() ?: 0
    override suspend fun ttlMs(key: String): Long = cmd.pttl(k(key)).await().takeIf { it >= 0 } ?: -1
    suspend fun ping(): Boolean = cmd.ping().await() == "PONG"

    override fun close() { runCatching { conn.close() }; runCatching { client.shutdown() } }

    private companion object {
        const val INCR_SCRIPT = "local c = redis.call('INCR', KEYS[1]) if c == 1 or redis.call('PTTL', KEYS[1]) < 0 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end return c"
    }
}

/** Fällt bei Ausfall des geteilten Cache für kurze Zeit auf einen lokalen zurück (Cache-Ausfall darf die Anwendung nie lahmlegen). */
class ResilientCache(private val primary: Cache, private val fallback: Cache = MemoryCache(), private val retryAfterMs: Long = 10_000, private val now: () -> Long = System::currentTimeMillis) : Cache {
    private val log = LoggerFactory.getLogger(ResilientCache::class.java)
    @Volatile private var downUntil = 0L
    override val shared get() = primary.shared

    private suspend fun <T> run(op: suspend (Cache) -> T): T {
        if (now() < downUntil) return op(fallback)
        return try { op(primary) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            if (now() >= downUntil) log.warn("Cache nicht erreichbar, weiche für {} s auf lokalen Speicher aus: {}", retryAfterMs / 1000, e.toString())
            downUntil = now() + retryAfterMs
            op(fallback)
        }
    }

    override suspend fun get(key: String) = run { it.get(key) }
    override suspend fun set(key: String, value: ByteArray, ttlMs: Long) = run { it.set(key, value, ttlMs) }
    override suspend fun delete(key: String) = run { it.delete(key) }
    override suspend fun getAndDelete(key: String) = run { it.getAndDelete(key) }
    override suspend fun setIfAbsent(key: String, value: ByteArray, ttlMs: Long) = run { it.setIfAbsent(key, value, ttlMs) }
    override suspend fun incr(key: String, windowMs: Long) = run { it.incr(key, windowMs) }
    override suspend fun count(key: String) = run { it.count(key) }
    override suspend fun ttlMs(key: String) = run { it.ttlMs(key) }
    override fun close() { primary.close(); fallback.close() }
}

object CacheFactory {
    /**
     * CACHE_URL leer: lokaler Speicher. Sonst `redis://[:passwort@]host:port` oder `rediss://…` (TLS) – DragonflyDB, Valkey, KeyDB und Redis sprechen dasselbe Protokoll.
     * CACHE_PASSWORD überschreibt ein Passwort aus der URL (so landet es nicht in Logs/Prozessliste der URL).
     */
    fun create(url: String?, password: String? = null, prefix: String = "vm:"): Cache {
        if (url.isNullOrBlank()) return MemoryCache()
        return try {
            val uri = RedisURI.create(url)
            if (!password.isNullOrEmpty()) uri.setPassword(password.toCharArray())
            val c = RedisCache(uri, prefix)
            kotlinx.coroutines.runBlocking { check(c.ping()) { "PING fehlgeschlagen" } }
            println("Cache: ${uri.host}:${uri.port}${if (uri.isSsl) " (TLS)" else ""} (Redis-Protokoll)")
            ResilientCache(c)
        } catch (e: Exception) {
            println("WARNUNG: Cache ${redact(url)} nicht erreichbar (${e.javaClass.simpleName}) – nutze lokalen Speicher (Neustart nötig, um den Cache zu verbinden).")
            MemoryCache()
        }
    }

    private fun redact(url: String) = url.replace(Regex("//[^@/]*@"), "//***@")
}

// ------------------------------------------------------------------ Rate-Limits

/** Begrenzer mit gemeinsamer Schnittstelle: lokal (gleitendes Fenster) oder über den geteilten Cache (festes Fenster, gilt für alle Instanzen). */
interface Limiter {
    suspend fun tryAcquire(key: String): Boolean
    suspend fun isLimited(key: String): Boolean
    suspend fun retryAfterSeconds(key: String): Long
    suspend fun reset(key: String)
}

class LocalLimiter(private val rl: RateLimiter) : Limiter {
    override suspend fun tryAcquire(key: String) = rl.tryAcquire(key)
    override suspend fun isLimited(key: String) = rl.isLimited(key)
    override suspend fun retryAfterSeconds(key: String) = rl.retryAfterSeconds(key)
    override suspend fun reset(key: String) = rl.reset(key)
}

class CacheLimiter(private val cache: Cache, private val name: String, private val limit: Int, private val windowMs: Long) : Limiter {
    private fun k(key: String) = "rl:$name:$key"
    override suspend fun tryAcquire(key: String) = cache.incr(k(key), windowMs) <= limit
    override suspend fun isLimited(key: String) = cache.count(k(key)) >= limit
    override suspend fun retryAfterSeconds(key: String) = (cache.ttlMs(k(key)).coerceAtLeast(1000) / 1000)
    override suspend fun reset(key: String) = cache.delete(k(key))
}

fun makeLimiter(cache: Cache, name: String, limit: Int, windowMs: Long): Limiter =
    if (cache.shared) CacheLimiter(cache, name, limit, windowMs) else LocalLimiter(RateLimiter(limit, windowMs))
