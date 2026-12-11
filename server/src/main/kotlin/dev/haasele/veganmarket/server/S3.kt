package dev.haasele.veganmarket.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.security.MessageDigest
import java.time.Duration
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Ablage für Produktbilder. Austauschbar (S3/MinIO oder für Tests im Speicher). */
interface ObjectStore {
    /** Legt das Objekt ab (überschreibt gleichen Schlüssel; Schlüssel sind inhaltsadressiert, also gleicher Inhalt). */
    suspend fun put(key: String, bytes: ByteArray, contentType: String)
    suspend fun exists(key: String): Boolean
    /** Adresse, unter der Nutzer das Objekt direkt abrufen (über den Reverse-Proxy, nie über diese Anwendung). */
    fun publicUrl(key: String): String
}

/** AWS Signature Version 4 (nur was für S3-kompatible Speicher gebraucht wird). Getrennt, damit es gegen die veröffentlichten AWS-Testwerte prüfbar ist. */
class SigV4(private val accessKey: String, private val secretKey: String, private val region: String, private val service: String = "s3") {
    private fun hmac(key: ByteArray, data: String): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data.toByteArray(Charsets.UTF_8)) }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /** @param headers alle zu signierenden Header (Namen beliebig geschrieben; mindestens host, x-amz-date, x-amz-content-sha256). */
    fun signature(method: String, canonicalUri: String, canonicalQuery: String, headers: Map<String, String>, payloadHash: String, amzDate: String): Pair<String, String> {
        val h = headers.map { (k, v) -> k.lowercase() to v.trim().replace(Regex("\\s+"), " ") }.sortedBy { it.first }
        val signed = h.joinToString(";") { it.first }
        val canonical = listOf(method, canonicalUri, canonicalQuery, h.joinToString("") { "${it.first}:${it.second}\n" }, signed, payloadHash).joinToString("\n")
        val date = amzDate.substring(0, 8)
        val scope = "$date/$region/$service/aws4_request"
        val toSign = "AWS4-HMAC-SHA256\n$amzDate\n$scope\n" + hex(MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8)))
        val key = hmac(hmac(hmac(hmac(("AWS4$secretKey").toByteArray(Charsets.UTF_8), date), region), service), "aws4_request")
        return hex(hmac(key, toSign)) to signed
    }

    fun authorization(method: String, canonicalUri: String, canonicalQuery: String, headers: Map<String, String>, payloadHash: String, amzDate: String): String {
        val (sig, signed) = signature(method, canonicalUri, canonicalQuery, headers, payloadHash, amzDate)
        return "AWS4-HMAC-SHA256 Credential=$accessKey/${amzDate.substring(0, 8)}/$region/$service/aws4_request, SignedHeaders=$signed, Signature=$sig"
    }

    companion object {
        /** RFC-3986-Kodierung wie S3 sie verlangt ("/" bleibt in Pfaden erhalten). */
        fun encode(s: String, keepSlash: Boolean = true): String = buildString {
            for (b in s.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt().toChar()
                if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' || c == '~' || (keepSlash && c == '/')) append(c)
                else append("%%%02X".format(b.toInt() and 0xFF))
            }
        }
        val AMZ_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
        fun sha256Hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    }
}

/** Schlanker S3-Client (Pfad-Stil) für MinIO und andere S3-kompatible Speicher. Nur PUT/HEAD auf Objekte und Bucket-Grundlagen. */
class S3Client(
    endpoint: String, private val bucket: String, accessKey: String, secretKey: String, private val region: String = "us-east-1",
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(Duration.ofSeconds(5)).callTimeout(Duration.ofSeconds(30)).build(),
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now(ZoneOffset.UTC) },
) {
    private val base = endpoint.trimEnd('/')
    private val uri = URI(base)
    private val hostHeader = uri.host + if (uri.port != -1 && !((uri.scheme == "http" && uri.port == 80) || (uri.scheme == "https" && uri.port == 443))) ":${uri.port}" else ""
    private val signer = SigV4(accessKey, secretKey, region)

    private fun call(method: String, path: String, query: String = "", body: ByteArray? = null, contentType: String? = null, extra: Map<String, String> = emptyMap()): Pair<Int, String> {
        val now = clock().withZoneSameInstant(ZoneOffset.UTC)
        val amz = SigV4.AMZ_DATE.format(now)
        val payloadHash = SigV4.sha256Hex(body ?: ByteArray(0))
        val signedHeaders = mapOf("host" to hostHeader, "x-amz-content-sha256" to payloadHash, "x-amz-date" to amz)
        val auth = signer.authorization(method, path, query, signedHeaders, payloadHash, amz)
        val rb = Request.Builder().url(base + path + if (query.isEmpty()) "" else "?$query")
            .header("x-amz-date", amz).header("x-amz-content-sha256", payloadHash).header("Authorization", auth)
        extra.forEach { (k, v) -> rb.header(k, v) }
        val reqBody = body?.toRequestBody(contentType?.toMediaTypeOrNull())
        rb.method(method, reqBody ?: if (method == "PUT" || method == "POST") ByteArray(0).toRequestBody(null) else null)
        http.newCall(rb.build()).execute().use { return it.code to (it.body?.string()?.take(500).orEmpty()) }
    }

    private fun objectPath(key: String) = "/" + SigV4.encode(bucket, false) + "/" + SigV4.encode(key)

    suspend fun putObject(key: String, bytes: ByteArray, contentType: String) = withContext(Dispatchers.IO) {
        val (code, msg) = call("PUT", objectPath(key), body = bytes, contentType = contentType, extra = mapOf("Cache-Control" to "public, max-age=31536000, immutable"))
        check(code in 200..299) { "S3 PUT $key: HTTP $code $msg" }
    }

    suspend fun headObject(key: String): Boolean = withContext(Dispatchers.IO) {
        val (code, _) = call("HEAD", objectPath(key))
        when (code) { 200 -> true; 404 -> false; else -> error("S3 HEAD $key: HTTP $code") }
    }

    /** Legt den Bucket an, falls er fehlt, und erlaubt anonymes Lesen des Ordners img (Nutzer laden Bilder direkt, nie über die Anwendung). */
    suspend fun ensureBucket(publicRead: Boolean) = withContext(Dispatchers.IO) {
        val path = "/" + SigV4.encode(bucket, false)
        if (call("HEAD", path).first == 404) {
            val cfg = if (region == "us-east-1") null else "<CreateBucketConfiguration xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\"><LocationConstraint>$region</LocationConstraint></CreateBucketConfiguration>".toByteArray()
            val (code, msg) = call("PUT", path, body = cfg, contentType = "application/xml")
            check(code in 200..299 || code == 409) { "S3 Bucket anlegen: HTTP $code $msg" }
        }
        if (publicRead) {
            val policy = """{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"AWS":["*"]},"Action":["s3:GetObject"],"Resource":["arn:aws:s3:::$bucket/img/*"]}]}"""
            val (code, msg) = call("PUT", path, query = "policy=", body = policy.toByteArray(), contentType = "application/json")
            // 403: der Zugangsschlüssel darf keine Richtlinien setzen – dann wurde sie beim Einrichten des Speichers (mc anonymous) gesetzt
            check(code in 200..299 || code == 403) { "S3 Bucket-Richtlinie: HTTP $code $msg" }
        }
    }
}

class S3ObjectStore(private val client: S3Client, publicBase: String) : ObjectStore {
    private val base = publicBase.trimEnd('/')
    override suspend fun put(key: String, bytes: ByteArray, contentType: String) = client.putObject(key, bytes, contentType)
    override suspend fun exists(key: String) = client.headObject(key)
    override fun publicUrl(key: String) = "$base/$key"
}

/** Für Tests: Objekte im Speicher. */
class MemoryObjectStore(private val publicBase: String = "https://media.test") : ObjectStore {
    val objects = java.util.concurrent.ConcurrentHashMap<String, Pair<String, ByteArray>>()
    override suspend fun put(key: String, bytes: ByteArray, contentType: String) { objects[key] = contentType to bytes }
    override suspend fun exists(key: String) = objects.containsKey(key)
    override fun publicUrl(key: String) = "$publicBase/$key"
}

fun interface ImageFetcher { suspend fun fetch(url: String): Pair<ByteArray, String>? }

/** Holt Bilder von fremden Servern (SSRF-sicher wie [SafePageFetcher]): nur https/443, nur öffentliche Ziele, höchstens 5 MB, nur echte Rasterbilder. */
class SafeImageFetcher : ImageFetcher {
    private val dns = object : okhttp3.Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> {
            val all = okhttp3.Dns.SYSTEM.lookup(hostname)
            if (all.isEmpty() || all.any { !SsrfGuard.isPublic(it) }) throw java.net.UnknownHostException("Ziel nicht öffentlich: $hostname")
            return all
        }
    }
    private val client = OkHttpClient.Builder().dns(dns).followRedirects(false).followSslRedirects(false)
        .connectTimeout(Duration.ofSeconds(8)).readTimeout(Duration.ofSeconds(15)).callTimeout(Duration.ofSeconds(25)).build()

    override suspend fun fetch(url: String): Pair<ByteArray, String>? = withContext(Dispatchers.IO) {
        var current = url
        repeat(4) {
            if (!SsrfGuard.isAllowedUrl(current)) return@withContext null
            val req = Request.Builder().url(current).header("User-Agent", "VeganMarket-ImageMirror/1.0").header("Accept", "image/*").get().build()
            val resp = try { client.newCall(req).execute() } catch (e: java.io.IOException) { return@withContext null }
            resp.use { r ->
                if (r.code in 300..399) {
                    val loc = r.header("Location") ?: return@withContext null
                    current = try { URI(current).resolve(loc).toString() } catch (e: Exception) { return@withContext null }
                    return@repeat
                }
                if (!r.isSuccessful) return@withContext null
                val body = r.body ?: return@withContext null
                if (body.contentLength() > MAX_BYTES) return@withContext null
                val src = body.source(); src.request(MAX_BYTES + 1)
                if (src.buffer.size > MAX_BYTES) return@withContext null
                val bytes = src.buffer.readByteArray()
                val type = ProductAdmin.sniffImageType(bytes) ?: return@withContext null
                return@withContext bytes to type
            }
        }
        null
    }

    companion object { const val MAX_BYTES = 5L * 1024 * 1024 }
}

/**
 * Kopiert Produktfotos einmal in den eigenen Bildspeicher. Danach laden Nutzer sie ausschließlich von dort –
 * die Quelle (Open Food Facts) wird nur von diesem Dienst und nur einmal je Bild angefragt, gedrosselt.
 */
class ImageMirror(
    private val store: ProductStore, private val objects: ObjectStore, private val fetcher: ImageFetcher,
    private val onChange: () -> Unit, private val delayBetweenMs: Long = 1_000, private val batch: Int = 20,
) {
    private val log = org.slf4j.LoggerFactory.getLogger(ImageMirror::class.java)

    /** @return Anzahl neu gespiegelter Bilder. */
    suspend fun runOnce(): Int {
        var done = 0
        for ((id, url) in store.pendingMirror(batch)) {
            val got = try { fetcher.fetch(url) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            if (got == null) { store.markMirrorFailed(id); log.info("Bild nicht übernommen (Fehlversuch gespeichert): {}", url.take(120)); kotlinx.coroutines.delay(delayBetweenMs); continue }
            val (bytes, type) = got
            val key = "img/${SigV4.sha256Hex(bytes)}.${extension(type)}"
            try {
                if (!objects.exists(key)) objects.put(key, bytes, type)
                store.markMirrored(id, objects.publicUrl(key)); done++
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                log.warn("Bildspeicher nicht erreichbar: {}", e.toString()); return done // später erneut, ohne Fehlversuch zu zählen
            }
            kotlinx.coroutines.delay(delayBetweenMs) // Quelle schonen
        }
        if (done > 0) onChange()
        return done
    }

    fun start(scope: kotlinx.coroutines.CoroutineScope, everyMs: Long = 20_000): kotlinx.coroutines.Job = scope.launch {
        while (true) { try { runOnce() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { log.warn("Bild-Spiegelung: {}", e.toString()) }; kotlinx.coroutines.delay(everyMs) }
    }

    companion object { fun extension(type: String) = when (type) { "image/png" -> "png"; "image/jpeg" -> "jpg"; "image/gif" -> "gif"; "image/webp" -> "webp"; else -> "bin" } }
}
