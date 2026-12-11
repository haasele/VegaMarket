package dev.haasele.veganmarket.server

import java.net.InetAddress
import kotlin.test.*

class SecurityTest {
    // ---- RateLimiter
    @Test fun limiterAllowsUpToTheLimitThenBlocksUntilTheWindowPasses() {
        var t = 0L
        val l = RateLimiter(3, 1000) { t }
        assertTrue(l.tryAcquire("a")); assertTrue(l.tryAcquire("a")); assertTrue(l.tryAcquire("a"))
        assertFalse(l.tryAcquire("a"))
        assertTrue(l.tryAcquire("b"), "andere Schlüssel sind unabhängig")
        assertTrue(l.retryAfterSeconds("a") in 1..1)
        t = 1001; assertTrue(l.tryAcquire("a"), "nach dem Zeitfenster wieder frei")
    }

    @Test fun isLimitedDoesNotConsumeAndResetClears() {
        val l = RateLimiter(2, 60_000)
        repeat(5) { assertFalse(l.isLimited("k")) } // prüfen verbraucht nichts
        l.tryAcquire("k"); l.tryAcquire("k")
        assertTrue(l.isLimited("k")); l.reset("k"); assertFalse(l.isLimited("k"))
    }

    @Test fun limiterIsThreadSafe() {
        val l = RateLimiter(100, 60_000)
        val ok = java.util.concurrent.atomic.AtomicInteger()
        (1..8).map { Thread { repeat(50) { if (l.tryAcquire("x")) ok.incrementAndGet() } }.also { it.start() } }.forEach { it.join() }
        assertEquals(100, ok.get(), "genau das Limit, auch bei paralleler Nutzung")
    }

    // ---- Passwort
    @Test fun passwordPolicy() {
        assertEquals("password_short", PasswordPolicy.validate("kurz"))
        assertNull(PasswordPolicy.validate("12345678"))
        assertNull(PasswordPolicy.validate("a".repeat(72)))
        assertEquals("password_long", PasswordPolicy.validate("a".repeat(73)))
        assertEquals("password_long", PasswordPolicy.validate("ü".repeat(37)), "72 Bytes, nicht Zeichen, zählen (bcrypt schneidet sonst still ab)")
    }

    // ---- SSRF
    private fun pub(ip: String) = SsrfGuard.isPublic(InetAddress.getByName(ip))

    @Test fun privateAndSpecialAddressesAreBlocked() {
        listOf(
            "127.0.0.1", "127.1.2.3", "10.0.0.5", "172.16.0.1", "172.31.255.255", "192.168.1.1", "169.254.169.254", "0.0.0.0", "0.1.2.3",
            "100.64.0.1", "100.127.255.254", "192.0.0.1", "192.0.2.5", "198.18.0.1", "198.19.255.255", "198.51.100.7", "203.0.113.9",
            "224.0.0.1", "240.0.0.1", "255.255.255.255",
            "::1", "::", "fe80::1", "fc00::1", "fd12:3456::1", "ff02::1", "2001:db8::1", "::ffff:127.0.0.1", "::ffff:10.0.0.1", "::ffff:169.254.169.254",
            "64:ff9b::7f00:1", "2002:7f00:1::1", "100::1",
        ).forEach { assertFalse(pub(it), "$it müsste gesperrt sein") }
    }

    @Test fun publicAddressesAreAllowed() {
        listOf("8.8.8.8", "1.1.1.1", "93.184.216.34", "172.32.0.1", "100.63.255.255", "100.128.0.1", "198.20.0.1", "2606:4700:4700::1111", "2a00:1450:4001::200e").forEach {
            assertTrue(pub(it), "$it müsste erlaubt sein")
        }
    }

    @Test fun urlsAreCheckedFormally() {
        assertTrue(SsrfGuard.isAllowedUrl("https://www.example.com/produkt?x=1"))
        listOf(
            "http://example.com/", "ftp://example.com/", "file:///etc/passwd", "javascript:alert(1)", "https://user:pw@example.com/", "https://example.com:8443/",
            "https://localhost/", "https://LOCALHOST/", "https://foo.localhost/", "https://printer.local/", "https://db.internal/",
            "https://127.0.0.1/", "https://[::1]/", "https://169.254.169.254/latest/meta-data/", "https://10.1.2.3/", "https://0x7f.1/", "https://2130706433/", "https://017700000001/",
            "https://[fd00::1]/", "", "not a url", "https://" + "a".repeat(2000) + ".com/",
        ).forEach { assertFalse(SsrfGuard.isAllowedUrl(it), "$it müsste abgelehnt werden") }
    }

    @Test fun fetcherNeverReachesPrivateTargets() = kotlinx.coroutines.runBlocking {
        val f = SafePageFetcher()
        assertNull(f.fetch("https://127.0.0.1/"))
        assertNull(f.fetch("https://localhost/"))
        assertNull(f.fetch("http://example.com/"))
        assertNull(f.fetch("https://169.254.169.254/latest/meta-data/"))
    }

    // ---- Konfiguration
    private fun cfg(secret: String, cors: List<String> = listOf("https://app.example.com")) =
        ServerConfig(jwtSecret = secret, corsOrigins = cors, adminEmails = setOf("a@b.de"), trustProxy = true)

    @Test fun productionConfigRejectsDefaultAndShortSecrets() {
        assertTrue(ConfigCheck.problems(cfg(ConfigCheck.DEV_SECRET)).any { "JWT_SECRET" in it })
        assertTrue(ConfigCheck.problems(cfg("kurz")).any { "zu kurz" in it })
        assertTrue(ConfigCheck.problems(cfg("x".repeat(32), listOf("http://app.example.com"))).any { "CORS" in it })
        assertTrue(ConfigCheck.problems(cfg("x".repeat(32))).isEmpty())
    }

    @Test fun warningsHintAtProxyAndAdmin() {
        val w = ConfigCheck.warnings(ServerConfig(jwtSecret = "x".repeat(32), adminEmails = emptySet(), trustProxy = false, corsOrigins = listOf("http://localhost:8080")))
        assertTrue(w.any { "ADMIN_EMAILS" in it }); assertTrue(w.any { "TRUST_PROXY" in it }); assertTrue(w.any { "localhost" in it })
    }

    @Test fun databaseFileIsRestrictedToTheServerUser() {
        val f = java.io.File.createTempFile("perm", ".db").also { it.deleteOnExit() }
        java.nio.file.Files.setPosixFilePermissions(f.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"))
        restrictDbFilePermissions("jdbc:sqlite:" + f.absolutePath)
        assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(f.toPath())))
        restrictDbFilePermissions("jdbc:sqlite::memory:"); restrictDbFilePermissions("jdbc:postgresql://x/y") // andere URLs: keine Wirkung, kein Fehler
    }

    @Test fun ipv6AddressesShareOneLimitPerSlash64() {
        assertEquals("203.0.113.9", rateKey("203.0.113.9"))
        assertEquals("203.0.113.9", rateKey("::ffff:203.0.113.9"))
        val a = rateKey("2001:db8:1234:5678:aaaa:bbbb:cccc:dddd")
        assertEquals(a, rateKey("2001:0db8:1234:5678::1"))
        assertEquals(a, rateKey("2001:DB8:1234:5678:0:0:0:ffff"))
        assertNotEquals(a, rateKey("2001:db8:1234:5679::1"))
        assertEquals("2001:db8:0:0::/64", rateKey("2001:db8::1"))
    }

    @Test fun cacheConfigWarnings() {
        fun w(url: String?, pw: String? = null) = ConfigCheck.warnings(ServerConfig(jwtSecret = "x".repeat(40), cacheUrl = url, cachePassword = pw))
        assertTrue(w("redis://cache:6379").any { it.contains("ohne Passwort") })
        assertTrue(w("redis://cache:6379", "pw").none { it.contains("CACHE_URL") })
        assertTrue(w("redis://cache.example.com:6379", "pw").any { it.contains("unverschlüsselt") })
        assertTrue(w("rediss://cache.example.com:6379", "pw").none { it.contains("CACHE_URL") })
        assertTrue(w(null).none { it.contains("CACHE_URL") })
    }
}
