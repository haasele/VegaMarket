package dev.haasele.veganmarket.server

import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

/**
 * Gleitendes Zeitfenster je Schlüssel (IP, E-Mail, Nutzer). Im Speicher, ausreichend für eine einzelne Server-Instanz;
 * bei mehreren Instanzen müsste der Zähler geteilt werden (z. B. Redis).
 */
class RateLimiter(private val limit: Int, private val windowMs: Long, private val now: () -> Long = System::currentTimeMillis) {
    private val hits = ConcurrentHashMap<String, ArrayDeque<Long>>()

    /** @return true, wenn die Anfrage zählt und erlaubt ist; false, wenn das Limit erreicht ist. */
    fun tryAcquire(key: String): Boolean {
        val t = now()
        val q = hits.computeIfAbsent(key) { ArrayDeque() }
        synchronized(q) {
            while (q.isNotEmpty() && t - q.first() >= windowMs) q.removeFirst()
            if (q.size >= limit) return false
            q.addLast(t)
        }
        if (hits.size > 50_000) cleanup(t) // Speicher begrenzen (Schlüssel-Flut)
        return true
    }

    /** Ist das Limit erreicht, ohne die Anfrage zu zählen? (für "nur Fehlversuche zählen") */
    fun isLimited(key: String): Boolean {
        val q = hits[key] ?: return false
        val t = now()
        synchronized(q) { while (q.isNotEmpty() && t - q.first() >= windowMs) q.removeFirst(); return q.size >= limit }
    }

    /** Sekunden, bis wieder Platz ist (für Retry-After). */
    fun retryAfterSeconds(key: String): Long {
        val q = hits[key] ?: return 1
        synchronized(q) { val first = q.firstOrNull() ?: return 1; return ((windowMs - (now() - first)) / 1000).coerceAtLeast(1) }
    }

    fun reset(key: String) { hits.remove(key) }

    private fun cleanup(t: Long) = hits.entries.removeIf { (_, q) -> synchronized(q) { q.isEmpty() || t - q.last() >= windowMs } }
}

/** IP des Clients. Hinter einem Reverse-Proxy (TRUST_PROXY=true) zählt der letzte X-Forwarded-For-Eintrag (vom Proxy angehängt), sonst die Verbindung. */
fun ApplicationCall.clientIp(trustProxy: Boolean): String {
    if (trustProxy) request.headers["X-Forwarded-For"]?.split(',')?.lastOrNull()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 64 }?.let { return rateKey(it) }
    return rateKey(request.origin.remoteAddress)
}

/**
 * Schlüssel für Rate-Limits: IPv4 unverändert, IPv6 auf das /64-Präfix gekürzt (ein Anschluss bekommt meist ein ganzes /64 –
 * sonst könnte ein Angreifer mit Milliarden Adressen jedes Limit umgehen).
 */
fun rateKey(ip: String): String {
    if (':' !in ip) return ip
    val groups = ip.substringBefore('%').lowercase()
    // IPv4-in-IPv6 (::ffff:1.2.3.4) wie IPv4 behandeln
    Regex("^(?:::ffff:|::)(\\d+\\.\\d+\\.\\d+\\.\\d+)$").find(groups)?.let { return it.groupValues[1] }
    val parts = groups.split("::")
    val head = parts[0].split(':').filter { it.isNotEmpty() }
    val tail = if (parts.size > 1) parts[1].split(':').filter { it.isNotEmpty() } else emptyList()
    val full = if (parts.size > 1) head + List((8 - head.size - tail.size).coerceAtLeast(0)) { "0" } + tail else head
    if (full.size != 8) return ip // ungewöhnliches Format: unverändert lassen
    return full.take(4).joinToString(":") { it.trimStart('0').ifEmpty { "0" } } + "::/64"
}

object PasswordPolicy {
    const val MIN_CHARS = 8
    /** bcrypt verarbeitet nur die ersten 72 Bytes – längere Passwörter würden stillschweigend abgeschnitten. */
    const val MAX_BYTES = 72

    /** @return null, wenn gültig, sonst ein Fehlercode. */
    fun validate(pw: String): String? = when {
        pw.length < MIN_CHARS -> "password_short"
        pw.toByteArray(StandardCharsets.UTF_8).size > MAX_BYTES -> "password_long"
        else -> null
    }
}

/** Schutz vor Server-Side Request Forgery: nur öffentliche Ziele (die URLs kommen von einer KI und aus Webseiten). */
object SsrfGuard {
    private fun v4(a: Inet4Address): Boolean {
        val b = a.address.map { it.toInt() and 0xff }
        val (x, y) = b[0] to b[1]
        return when {
            a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress -> false
            x == 0 -> false                                   // 0.0.0.0/8
            x == 100 && y in 64..127 -> false                 // 100.64.0.0/10 (CGNAT)
            x == 192 && y == 0 && b[2] == 0 -> false          // 192.0.0.0/24
            x == 192 && y == 0 && b[2] == 2 -> false          // 192.0.2.0/24 (Doku)
            x == 198 && y in 18..19 -> false                  // 198.18.0.0/15 (Benchmark)
            x == 198 && y == 51 && b[2] == 100 -> false       // 198.51.100.0/24
            x == 203 && y == 0 && b[2] == 113 -> false        // 203.0.113.0/24
            x >= 240 -> false                                 // 240.0.0.0/4 reserviert, Broadcast
            else -> true
        }
    }

    private fun v6(a: Inet6Address): Boolean {
        val b = a.address.map { it.toInt() and 0xff }
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return false
        if ((b[0] and 0xfe) == 0xfc) return false                                  // fc00::/7 Unique Local
        if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x0d && b[3] == 0xb8) return false // 2001:db8::/32
        if (b[0] == 0x01 && b.subList(1, 8).all { it == 0 }) return false          // 100::/64
        fun embedded(from: Int) = InetAddress.getByAddress(byteArrayOf(b[from].toByte(), b[from + 1].toByte(), b[from + 2].toByte(), b[from + 3].toByte())) as Inet4Address
        if (b[0] == 0x00 && b[1] == 0x64 && b[2] == 0xff && b[3] == 0x9b && b.subList(4, 12).all { it == 0 }) return v4(embedded(12)) // NAT64
        if (b[0] == 0x20 && b[1] == 0x02) return v4(embedded(2))                    // 6to4
        if (b.subList(0, 12).all { it == 0 }) return v4(embedded(12))               // IPv4-kompatibel
        return true
    }

    fun isPublic(a: InetAddress): Boolean = when (a) { is Inet4Address -> v4(a); is Inet6Address -> v6(a); else -> false }

    /** Formale Prüfung der URL ohne Netzwerkzugriff: https, Standardport, keine Zugangsdaten in der URL, IP-Literale nur öffentlich. */
    fun isAllowedUrl(url: String): Boolean = try {
        val u = URI.create(url)
        val host = u.host
        u.scheme == "https" && host != null && u.userInfo == null && (u.port == -1 || u.port == 443) && url.length <= 2000 &&
            host.lowercase() != "localhost" && !host.endsWith(".local") && !host.endsWith(".internal") && !host.endsWith(".localhost") &&
            (!looksLikeIpLiteral(host) || isPublic(InetAddress.getByName(host.removePrefix("[").removeSuffix("]"))))
    } catch (e: Exception) { false }

    private fun looksLikeIpLiteral(h: String) = h.startsWith("[") || h.contains(':') || h.all { it.isDigit() || it == '.' } ||
        Regex("^(0x[0-9a-f]+|\\d+)(\\.(0x[0-9a-f]+|\\d+))*$", RegexOption.IGNORE_CASE).matches(h) // auch "0x7f.1", "2130706433"
}

/** Prüfung der Konfiguration vor dem Start im Produktionsmodus. */
object ConfigCheck {
    const val DEV_SECRET = "dev-only-secret-change-me"

    /** @return harte Fehler (Start verweigern) – leer, wenn alles in Ordnung ist. */
    fun problems(config: ServerConfig): List<String> = buildList {
        if (config.jwtSecret == DEV_SECRET) add("JWT_SECRET ist nicht gesetzt (Standardwert ist öffentlich bekannt).")
        else if (config.jwtSecret.length < 32) add("JWT_SECRET ist zu kurz (mindestens 32 Zeichen, z. B. `openssl rand -base64 48`).")
        if (config.corsOrigins.any { it.startsWith("http://") && !it.contains("localhost") }) add("CORS_ORIGINS enthält eine unverschlüsselte http-Adresse.")
        if ((System.getenv("SMTP_HOST") != null || System.getenv("MAIL_MODE") != null) && config.publicUrl == null) add("PUBLIC_URL fehlt: ohne sie können keine Links für 'Passwort vergessen' gebildet werden.")
        if (config.publicUrl != null && !config.publicUrl.startsWith("https://")) add("PUBLIC_URL muss https:// sein.")
        if (System.getenv("MAIL_MODE") == "log") add("MAIL_MODE=log schreibt Zurücksetzen-Links ins Log – nur für die Entwicklung.")
        val s3 = listOf(config.s3Endpoint, config.s3Bucket, config.s3AccessKey, config.s3SecretKey, config.mediaPublicUrl)
        if (s3.any { it != null } && s3.any { it == null }) add("Bildspeicher unvollständig konfiguriert: S3_ENDPOINT, S3_BUCKET, S3_ACCESS_KEY, S3_SECRET_KEY und MEDIA_PUBLIC_URL gehören zusammen.")
        if (config.mediaPublicUrl != null && !config.mediaPublicUrl.startsWith("https://")) add("MEDIA_PUBLIC_URL muss https:// sein (sonst Mixed Content in der Web-App).")
    }

    /** @return Hinweise, die den Start nicht verhindern. */
    fun warnings(config: ServerConfig): List<String> = buildList {
        if (config.adminEmails.isEmpty()) add("ADMIN_EMAILS ist leer: das Admin-Panel ist gesperrt.")
        if (!config.trustProxy) add("TRUST_PROXY=false: Rate-Limits zählen die Verbindungs-IP. Hinter einem Reverse-Proxy TRUST_PROXY=true setzen, sonst teilen sich alle Nutzer ein Limit.")
        if (config.corsOrigins.any { it.contains("localhost") }) add("CORS_ORIGINS enthält localhost (nur für Entwicklung).")
        config.cacheUrl?.let { url ->
            val host = Regex("^rediss?://(?:[^@/]*@)?([^:/]+)").find(url)?.groupValues?.get(1).orEmpty()
            val local = host == "localhost" || host.startsWith("127.") || host == "::1" || !host.contains('.')  // Compose-/Cluster-Namen ("cache") gelten als intern
            if (config.cachePassword == null && !url.contains("@")) add("CACHE_URL ohne Passwort (CACHE_PASSWORD): der Cache enthält Rate-Limit-Zähler und Übergabecodes und darf nie ohne Authentifizierung erreichbar sein.")
            if (url.startsWith("redis://") && !local) add("CACHE_URL nutzt unverschlüsseltes redis:// zu einem externen Host – rediss:// (TLS) verwenden oder nur im privaten Netz betreiben.")
        }
    }
}
