package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.server.providers.DemoProvider
import dev.haasele.veganmarket.shared.*
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.*
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import kotlin.test.*

class MfaTest {
    private val SECRET = "test-secret-test-secret-test-secret!"

    private class Mails : Mailer { val sent = java.util.concurrent.CopyOnWriteArrayList<Triple<String, String, String>>()
        override suspend fun send(to: String, subject: String, text: String) { sent += Triple(to, subject, text) } }

    private class Env(val c: HttpClient, val db: Db, val mails: Mails)

    private fun withApp(admins: Set<String> = setOf("admin@shop.de"), block: suspend ApplicationTestBuilder.(Env) -> Unit) = testApplication {
        val db = newTestDb("mfa"); val store = ProductStore(); val mails = Mails()
        val repo = OfferRepository(listOf(DemoProvider()), store = store, imageDelayMs = 0).also { runBlocking { it.refresh() } }
        application { module(ServerConfig(jwtSecret = SECRET, adminEmails = admins, publicUrl = "https://app.example"), repo, db, store, ProductAdmin(store, 3), null, MemoryCache(), mails) }
        block(Env(createClient { install(ContentNegotiation) { json() } }, db, mails))
    }

    private suspend fun HttpClient.json(path: String, body: Any, token: String? = null, method: String = "POST"): HttpResponse =
        request(path) { this.method = io.ktor.http.HttpMethod.parse(method); token?.let { bearerAuth(it) }; contentType(ContentType.Application.Json); setBody(body) }

    private suspend fun HttpClient.register(email: String, pw: String = "passwort123") = json("/api/auth/register", AuthRequest(email, pw)).body<AuthResponse>()
    private fun code(b32: String, stepOffset: Long = 0) = Totp.code(Totp.fromBase32(b32), Totp.step(System.currentTimeMillis()) + stepOffset)

    /** 2FA einrichten wie die App: setup → Code aus dem Geheimnis → enable. */
    private suspend fun HttpClient.enroll(token: String): Pair<TwoFactorEnabled, String> {
        val setup = json("/api/me/2fa/setup", mapOf<String, String>(), token).body<TwoFactorSetup>()
        assertTrue(setup.otpauthUri.startsWith("otpauth://totp/VeganMarket:") && setup.qr.size > 20 && setup.qr.all { it.length == setup.qr.size })
        val r = json("/api/me/2fa/enable", TwoFactorEnableRequest(code(setup.secret)), token)
        assertEquals(HttpStatusCode.OK, r.status)
        return r.body<TwoFactorEnabled>() to setup.secret
    }

    @Test fun totpMatchesRfc6238Vectors() {
        val secret = "12345678901234567890".toByteArray()
        fun six(t: Long) = Totp.code(secret, t / 30)
        assertEquals("287082", six(59)); assertEquals("081804", six(1111111109)); assertEquals("050471", six(1111111111))
        assertEquals("005924", six(1234567890)); assertEquals("279037", six(2000000000))
        assertContentEquals(secret, Totp.fromBase32(Totp.base32(secret)))
        // Wiederverwendung und Zeitfenster
        val now = 1_111_111_109_000L; val step = Totp.step(now)
        assertEquals(step, Totp.verify(secret, "081804", now, 0)); assertNull(Totp.verify(secret, "081804", now, step), "ein Schritt gilt nur einmal")
        assertNull(Totp.verify(secret, "000000", now, 0)); assertNull(Totp.verify(secret, "08180", now, 0)); assertNull(Totp.verify(secret, "abcdef", now, 0))
    }

    @Test fun secretBoxAndRecoveryCodes() {
        val box = SecretBox("a".repeat(40)); val s = box.seal("geheim".toByteArray())
        assertEquals("geheim", box.open(s)?.decodeToString()); assertNull(SecretBox("b".repeat(40)).open(s), "anderer Server-Schlüssel kann nicht entschlüsseln")
        assertNull(box.open(s.dropLast(4) + "AAAA"), "manipulierte Daten werden erkannt")
        val rc = RecoveryCodes("x".repeat(40)); val codes = rc.generate()
        assertEquals(10, codes.size); assertEquals(10, codes.toSet().size); assertTrue(codes.all { Regex("[A-Z2-9]{5}-[A-Z2-9]{5}").matches(it) })
        assertEquals(codes[0], rc.normalize(codes[0].lowercase().replace("-", " "))); assertNull(rc.normalize("zu-kurz"))
        assertNotEquals(rc.hash(codes[0]), rc.hash(codes[1]))
    }

    @Test fun userCanEnableTwoFactorAndLoginNeedsSecondStep() = withApp { e ->
        val auth = e.c.register("nutzer@example.com")
        val (enabled, secret) = e.c.enroll(auth.token)
        assertEquals(10, enabled.recoveryCodes.size)
        assertEquals(HttpStatusCode.Unauthorized, e.c.get("/api/me/profile") { bearerAuth(auth.token) }.status, "alte Sitzung wurde beim Aktivieren beendet")

        val login = e.c.json("/api/auth/login", AuthRequest("nutzer@example.com", "passwort123")).body<AuthResponse>()
        assertTrue(login.mfaRequired && login.token.isEmpty() && login.mfaToken != null)
        // Das Zwischen-Token öffnet keine API
        assertEquals(HttpStatusCode.Unauthorized, e.c.get("/api/me/profile") { bearerAuth(login.mfaToken!!) }.status)
        // Falscher Code, dann richtiger (der beim Einrichten benutzte Schritt ist verbraucht, der nächste gilt)
        assertEquals(HttpStatusCode.Unauthorized, e.c.json("/api/auth/mfa", MfaVerifyRequest(login.mfaToken!!, "000000")).status)
        val used = e.c.json("/api/auth/mfa", MfaVerifyRequest(login.mfaToken!!, code(secret)))
        assertEquals(HttpStatusCode.Unauthorized, used.status, "Code aus dem Einrichtungsschritt darf nicht noch einmal gelten")
        val ok = e.c.json("/api/auth/mfa", MfaVerifyRequest(login.mfaToken!!, code(secret, 1)))
        assertEquals(HttpStatusCode.OK, ok.status)
        assertEquals(HttpStatusCode.OK, e.c.get("/api/me/profile") { bearerAuth(ok.body<AuthResponse>().token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, e.c.json("/api/auth/mfa", MfaVerifyRequest(login.mfaToken!!, code(secret, 1))).status, "Wiederverwendung")

        // Wiederherstellungsschlüssel: einmal gültig
        val login2 = e.c.json("/api/auth/login", AuthRequest("nutzer@example.com", "passwort123")).body<AuthResponse>()
        val rk = enabled.recoveryCodes[0].lowercase()
        assertEquals(HttpStatusCode.OK, e.c.json("/api/auth/mfa", MfaVerifyRequest(login2.mfaToken!!, rk)).status)
        assertEquals(HttpStatusCode.Unauthorized, e.c.json("/api/auth/mfa", MfaVerifyRequest(login2.mfaToken!!, rk)).status)
        val viaKey = e.c.json("/api/auth/mfa", MfaVerifyRequest(login2.mfaToken!!, enabled.recoveryCodes[1])).body<AuthResponse>().token
        assertEquals(8, e.c.get("/api/me/2fa") { bearerAuth(viaKey) }.body<TwoFactorStatus>().recoveryCodesLeft, "zwei von zehn Schlüsseln verbraucht")
    }

    @Test fun secondFactorGuessingIsLimited() = withApp { e ->
        val auth = e.c.register("raten@example.com"); e.c.enroll(auth.token)
        val login = e.c.json("/api/auth/login", AuthRequest("raten@example.com", "passwort123")).body<AuthResponse>()
        val codes = (1..8).map { e.c.json("/api/auth/mfa", MfaVerifyRequest(login.mfaToken!!, "11111$it")).status }
        assertTrue(HttpStatusCode.TooManyRequests in codes, "nach wenigen Fehlversuchen wird gesperrt: $codes")
    }

    @Test fun userCanDisableTwoFactorWithPasswordAndCode() = withApp { e ->
        val auth = e.c.register("aus@example.com"); val (enabledAus, secret) = e.c.enroll(auth.token)
        val tok = e.c.json("/api/auth/mfa", MfaVerifyRequest(e.c.json("/api/auth/login", AuthRequest("aus@example.com", "passwort123")).body<AuthResponse>().mfaToken!!, code(secret, 1))).body<AuthResponse>().token
        assertEquals(HttpStatusCode.Forbidden, e.c.json("/api/me/2fa/disable", TwoFactorDisableRequest("falsch-falsch", code(secret, -1)), tok).status)
        val r = e.c.json("/api/me/2fa/disable", TwoFactorDisableRequest("passwort123", enabledAus.recoveryCodes[0]), tok) // (TOTP-Schritte sind in dieser halben Minute verbraucht)
        assertEquals(HttpStatusCode.OK, r.status)
        assertFalse(e.c.json("/api/auth/login", AuthRequest("aus@example.com", "passwort123")).body<AuthResponse>().mfaRequired)
    }

    @Test fun adminNeedsTwoFactorAndCannotDisableIt() = withApp { e ->
        e.db.createUser("admin@shop.de", at.favre.lib.crypto.bcrypt.BCrypt.withDefaults().hashToString(4, "passwort123".toCharArray()))
        val login = e.c.json("/api/auth/login", AuthRequest("admin@shop.de", "passwort123")).body<AuthResponse>()
        assertFalse(login.mfaRequired)
        val blocked = e.c.get("/api/admin/products") { bearerAuth(login.token) }
        assertEquals(HttpStatusCode.Forbidden, blocked.status); assertEquals("mfa_setup_required", blocked.body<ErrorResponse>().code)
        assertTrue(e.c.get("/api/me/2fa") { bearerAuth(login.token) }.body<TwoFactorStatus>().required)
        val (enabled, secret) = e.c.enroll(login.token)
        assertEquals(HttpStatusCode.OK, e.c.get("/api/admin/products") { bearerAuth(enabled.token) }.status, "mit bestätigter Sitzung geht die Verwaltung")
        assertEquals(HttpStatusCode.Forbidden, e.c.json("/api/me/2fa/disable", TwoFactorDisableRequest("passwort123", code(secret, 1)), enabled.token).status)
        // Sitzung ohne 2. Faktor (z. B. vor der Einrichtung ausgestellt, aber gültig) bleibt draußen
        val noMfa = adminTokenFor(e.db, "admin@shop.de", SECRET, mfa = false)
        val r = e.c.get("/api/admin/products") { bearerAuth(noMfa) }
        assertEquals(HttpStatusCode.Unauthorized, r.status); assertEquals("mfa_required", r.body<ErrorResponse>().code)
    }

    @Test fun adminRecoversPasswordWithRecoveryKeyOnly() = withApp { e ->
        e.db.createUser("admin@shop.de", at.favre.lib.crypto.bcrypt.BCrypt.withDefaults().hashToString(4, "passwort123".toCharArray()))
        val first = e.c.json("/api/auth/login", AuthRequest("admin@shop.de", "passwort123")).body<AuthResponse>().token
        val keys = e.c.enroll(first).first.recoveryCodes
        // normale Nutzer können das nicht, falsche Schlüssel auch nicht
        e.c.register("normal@example.com")
        assertEquals(HttpStatusCode.BadRequest, e.c.json("/api/auth/admin-recover", AdminRecoverRequest("normal@example.com", keys[0], "neues-passwort-1")).status)
        assertEquals(HttpStatusCode.BadRequest, e.c.json("/api/auth/admin-recover", AdminRecoverRequest("admin@shop.de", "AAAAA-BBBBB", "neues-passwort-1")).status)
        assertEquals(HttpStatusCode.NoContent, e.c.json("/api/auth/admin-recover", AdminRecoverRequest("admin@shop.de", keys[0], "neues-passwort-1")).status)
        assertEquals(HttpStatusCode.BadRequest, e.c.json("/api/auth/admin-recover", AdminRecoverRequest("admin@shop.de", keys[0], "neues-passwort-2")).status, "Schlüssel nur einmal")
        assertEquals(HttpStatusCode.Unauthorized, e.c.json("/api/auth/login", AuthRequest("admin@shop.de", "passwort123")).status)
        val relog = e.c.json("/api/auth/login", AuthRequest("admin@shop.de", "neues-passwort-1")).body<AuthResponse>()
        assertTrue(relog.mfaRequired, "Nach der Wiederherstellung bleibt die 2FA bestehen")
        assertEquals(HttpStatusCode.OK, e.c.json("/api/auth/mfa", MfaVerifyRequest(relog.mfaToken!!, keys[1])).status, "Anmeldung mit einem weiteren Schlüssel statt Gerät")
        // Brute-Force-Schutz
        val tries = (1..8).map { e.c.json("/api/auth/admin-recover", AdminRecoverRequest("admin@shop.de", "ZZZZZ-ZZZZ$it", "neues-passwort-3")).status }
        assertTrue(HttpStatusCode.TooManyRequests in tries, "$tries")
    }

    @Test fun normalUsersResetPasswordByEmailLinkAdminsDoNot() = withApp { e ->
        e.c.register("vergessen@example.com", "altes-passwort-1")
        val old = e.c.json("/api/auth/login", AuthRequest("vergessen@example.com", "altes-passwort-1")).body<AuthResponse>().token
        e.db.createUser("admin@shop.de", at.favre.lib.crypto.bcrypt.BCrypt.withDefaults().hashToString(4, "passwort123".toCharArray()))
        assertTrue(e.c.get("/api/auth/config").body<AuthConfig>().passwordReset)
        // Gleiche Antwort für bekannte, unbekannte und Admin-Adressen
        for (m in listOf("vergessen@example.com", "gibt-es-nicht@example.com", "admin@shop.de"))
            assertEquals(HttpStatusCode.Accepted, e.c.json("/api/auth/forgot", ForgotPasswordRequest(m, "de")).status)
        Thread.sleep(500)
        assertEquals(listOf("vergessen@example.com"), e.mails.sent.map { it.first }, "nur an das echte normale Konto")
        val body = e.mails.sent.single().third
        val token = Regex("[?]reset=([A-Za-z0-9_-]{43})").find(body)!!.groupValues[1]
        assertTrue(body.contains("https://app.example/?reset="))
        // Schwaches Passwort verbraucht den Link nicht
        assertEquals(HttpStatusCode.BadRequest, e.c.json("/api/auth/reset", ResetPasswordRequest(token, "kurz")).status)
        assertEquals(HttpStatusCode.NoContent, e.c.json("/api/auth/reset", ResetPasswordRequest(token, "ganz-neues-passwort")).status)
        assertEquals(HttpStatusCode.BadRequest, e.c.json("/api/auth/reset", ResetPasswordRequest(token, "noch-ein-passwort")).status, "Link ist einmalig")
        assertEquals(HttpStatusCode.Unauthorized, e.c.get("/api/me/profile") { bearerAuth(old) }.status, "alte Sitzungen sind beendet")
        assertEquals(HttpStatusCode.OK, e.c.json("/api/auth/login", AuthRequest("vergessen@example.com", "ganz-neues-passwort")).status)
        // Abgelaufener und erfundener Link
        val uid = e.db.findUser("vergessen@example.com")!!.id
        e.db.createReset(uid, AuthContextHash.sha256("abgelaufen"), System.currentTimeMillis() - 1000)
        assertEquals(HttpStatusCode.BadRequest, e.c.json("/api/auth/reset", ResetPasswordRequest("abgelaufen", "ganz-neues-passwort-2")).status)
        assertEquals(HttpStatusCode.BadRequest, e.c.json("/api/auth/reset", ResetPasswordRequest("erfunden", "ganz-neues-passwort-2")).status)
    }

    @Test fun passwordResetKeepsTwoFactor() = withApp { e ->
        val a = e.c.register("mit2fa@example.com"); e.c.enroll(a.token)
        e.c.json("/api/auth/forgot", ForgotPasswordRequest("mit2fa@example.com")); Thread.sleep(500)
        val token = Regex("[?]reset=([A-Za-z0-9_-]{43})").find(e.mails.sent.single().third)!!.groupValues[1]
        assertEquals(HttpStatusCode.NoContent, e.c.json("/api/auth/reset", ResetPasswordRequest(token, "neues-passwort-99")).status)
        assertTrue(e.c.json("/api/auth/login", AuthRequest("mit2fa@example.com", "neues-passwort-99")).body<AuthResponse>().mfaRequired, "E-Mail allein umgeht die 2FA nicht")
    }

    @Test fun forgotPasswordIsRateLimited() = withApp { e ->
        val st = (1..8).map { e.c.json("/api/auth/forgot", ForgotPasswordRequest("x$it@example.com")).status }
        assertTrue(HttpStatusCode.TooManyRequests in st, "$st")
    }

    @Test fun smtpMailerDeliversMail() = runBlocking<Unit> {
        val srv = ServerSocket(0); val got = java.util.concurrent.LinkedBlockingQueue<String>()
        val t = Thread {
            srv.accept().use { s ->
                val r = s.getInputStream().bufferedReader(); val w = s.getOutputStream().bufferedWriter()
                fun say(x: String) { w.write(x + "\r\n"); w.flush() }
                say("220 test ESMTP")
                var inData = false; val data = StringBuilder()
                while (true) {
                    val line = r.readLine() ?: break
                    if (inData) { if (line == ".") { inData = false; got.add(data.toString()); say("250 queued") } else data.appendLine(line); continue }
                    when {
                        line.startsWith("EHLO") || line.startsWith("HELO") -> say("250 localhost")
                        line.startsWith("DATA") -> { say("354 go"); inData = true }
                        line.startsWith("QUIT") -> { say("221 bye"); break }
                        else -> say("250 ok")
                    }
                }
            }
        }.also { it.isDaemon = true; it.start() }
        SmtpMailer("127.0.0.1", srv.localPort, null, null, "no-reply@veganmarket.example", "none").send("nutzer@example.com", "Betreff mit Ümlaut", "Hallo\nLink: https://x/?reset=abc")
        val mail = got.poll(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertTrue(mail.contains("To: nutzer@example.com") && mail.contains("From: no-reply@veganmarket.example") && mail.contains("Link: https://x/?reset=abc"), mail)
        assertFailsWith<IllegalArgumentException> { SmtpMailer("127.0.0.1", 1, null, null, "a@b.c", "none").send("a@b.c\r\nBcc: evil@x.y", "s", "t") }
    }
}

/** Nur für Tests: gleicher SHA-256 wie im Server. */
private object AuthContextHash { fun sha256(s: String) = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }
