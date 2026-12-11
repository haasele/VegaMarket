package dev.haasele.veganmarket.server

import com.auth0.jwt.interfaces.DecodedJWT
import dev.haasele.veganmarket.shared.*
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private val secLog = LoggerFactory.getLogger("security")

/**
 * Zwei-Faktor-Anmeldung (TOTP), Wiederherstellungsschlüssel und Passwort-Zurücksetzen.
 *  - Jedes Konto kann TOTP aktivieren. Admin-Konten *müssen* (Admin-API verlangt eine mit 2FA bestätigte Sitzung).
 *  - Normale Nutzer setzen ihr Passwort per E-Mail-Link zurück. Admins nicht: sie nutzen einen ihrer Wiederherstellungsschlüssel.
 */
class AuthContext(
    val db: Db, val config: ServerConfig, val mailer: Mailer?, cache: Cache, serverSecret: String, val scope: CoroutineScope,
    val issueToken: (uid: Long, version: Int, mfa: Boolean) -> String,
    val issueMfaToken: (uid: Long, version: Int) -> String,
    val readMfaToken: (String) -> DecodedJWT?,
    val hashPassword: suspend (String) -> String,
    val verifyPassword: suspend (String, String) -> Boolean,
    val now: () -> Long = System::currentTimeMillis,
) {
    val box = SecretBox(serverSecret)
    val recovery = RecoveryCodes(serverSecret)
    private val random = SecureRandom()

    val mfaIp = makeLimiter(cache, "mfa-ip", 20, 10 * 60_000)
    val mfaUser = makeLimiter(cache, "mfa-user", 6, 10 * 60_000)
    val forgotIp = makeLimiter(cache, "forgot-ip", 5, 3_600_000)
    val forgotMail = makeLimiter(cache, "forgot-mail", 3, 3_600_000)
    val resetIp = makeLimiter(cache, "reset-ip", 10, 3_600_000)
    val recoverIp = makeLimiter(cache, "recover-ip", 5, 3_600_000)
    val recoverMail = makeLimiter(cache, "recover-mail", 5, 3_600_000)

    val passwordResetAvailable get() = mailer != null && config.publicUrl != null
    fun isAdmin(email: String) = email.lowercase() in config.adminEmails

    /** Prüft einen zweiten Faktor: 6-stelliger TOTP-Code (nur einmal je 30-s-Schritt) oder ein Wiederherstellungsschlüssel (einmalig). */
    fun checkSecondFactor(uid: Long, input: String): Boolean {
        val state = db.totp(uid) ?: return false
        if (state.enabled) {
            val secret = state.sealedSecret?.let(box::open)
            if (secret != null) Totp.verify(secret, input, now(), state.lastStep)?.let { step -> if (db.claimTotpStep(uid, step)) return true }
        }
        val code = recovery.normalize(input) ?: return false
        return state.enabled && db.consumeRecoveryCode(uid, recovery.hash(code), now())
    }

    fun newResetToken(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
    fun sha256(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

private fun err(code: String, msg: String) = ErrorResponse(msg, code)

/** Öffentliche Routen unter /api/auth. */
fun Route.authExtraRoutes(ctx: AuthContext, ip: (ApplicationCall) -> String, tooMany: suspend (ApplicationCall, Long) -> Unit) {
    get("/config") { call.respond(AuthConfig(passwordReset = ctx.passwordResetAvailable)) }

    // Zweiter Schritt der Anmeldung
    post("/mfa") {
        val addr = ip(call)
        if (ctx.mfaIp.isLimited(addr)) return@post tooMany(call, ctx.mfaIp.retryAfterSeconds(addr))
        val req = call.receive<MfaVerifyRequest>()
        val jwt = ctx.readMfaToken(req.mfaToken.take(2000)) ?: return@post call.respond(HttpStatusCode.Unauthorized, err("invalid_mfa_token", "Sign in again"))
        val uid = jwt.subject.toLongOrNull() ?: return@post call.respond(HttpStatusCode.Unauthorized, err("invalid_mfa_token", "Sign in again"))
        val version = jwt.getClaim("tv").asInt()
        if (ctx.db.tokenVersion(uid) != version) return@post call.respond(HttpStatusCode.Unauthorized, err("invalid_mfa_token", "Sign in again"))
        if (ctx.mfaUser.isLimited("u$uid")) return@post tooMany(call, ctx.mfaUser.retryAfterSeconds("u$uid"))
        if (!ctx.checkSecondFactor(uid, req.code.take(40))) {
            ctx.mfaIp.tryAcquire(addr); ctx.mfaUser.tryAcquire("u$uid")
            secLog.warn("2FA-Code falsch ip={} konto={}", addr, ProductAdmin.maskEmail(ctx.db.userEmail(uid) ?: "?"))
            return@post call.respond(HttpStatusCode.Unauthorized, err("invalid_code", "Wrong code"))
        }
        ctx.mfaUser.reset("u$uid")
        call.respond(AuthResponse(ctx.issueToken(uid, version, true), ctx.db.userEmail(uid) ?: ""))
    }

    // Passwort vergessen (nur normale Nutzer). Antwort immer gleich und sofort: verrät nicht, ob es das Konto gibt.
    post("/forgot") {
        val addr = ip(call)
        if (!ctx.passwordResetAvailable) return@post call.respond(HttpStatusCode.ServiceUnavailable, err("reset_unavailable", "Password reset is not available"))
        if (!ctx.forgotIp.tryAcquire(addr)) return@post tooMany(call, ctx.forgotIp.retryAfterSeconds(addr))
        val req = call.receive<ForgotPasswordRequest>()
        val email = req.email.trim().lowercase().take(254)
        val allowed = ctx.forgotMail.tryAcquire(email)
        if (allowed && !ctx.isAdmin(email)) {
            val de = req.lang == "de"
            ctx.scope.launch {
                try {
                    val user = ctx.db.findUser(email) ?: return@launch
                    val token = ctx.newResetToken()
                    ctx.db.createReset(user.id, ctx.sha256(token), ctx.now() + 30 * 60_000)
                    val link = ctx.config.publicUrl!!.trimEnd('/') + "/?reset=" + token
                    ctx.mailer!!.send(email,
                        if (de) "VeganMarket – Passwort zurücksetzen" else "VeganMarket – reset your password",
                        if (de) "Hallo,\n\nüber diesen Link kannst du ein neues Passwort festlegen (30 Minuten gültig, einmal verwendbar):\n\n$link\n\nIn der App: „Passwort vergessen?“ → „Ich habe einen Code“ und diesen Code eingeben:\n$token\n\nWenn du das nicht angefordert hast, ignoriere diese E-Mail – dein Passwort bleibt unverändert.\n"
                        else "Hello,\n\nuse this link to set a new password (valid for 30 minutes, single use):\n\n$link\n\nIn the app: \"Forgot password?\" → \"I have a code\" and enter this code:\n$token\n\nIf you didn't request this, ignore this email – your password stays unchanged.\n")
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { secLog.warn("Zurücksetzen-Mail nicht gesendet: {}", e.toString()) }
            }
        }
        call.respond(HttpStatusCode.Accepted, mapOf("status" to "ok"))
    }

    post("/reset") {
        val addr = ip(call)
        if (!ctx.resetIp.tryAcquire(addr)) return@post tooMany(call, ctx.resetIp.retryAfterSeconds(addr))
        val req = call.receive<ResetPasswordRequest>()
        PasswordPolicy.validate(req.password)?.let { code -> return@post call.respond(HttpStatusCode.BadRequest, err(code, "Invalid password")) }
        val uid = ctx.db.takeReset(ctx.sha256(req.token.trim().take(200)), ctx.now()) ?: return@post call.respond(HttpStatusCode.BadRequest, err("invalid_reset_token", "Link invalid or expired"))
        val email = ctx.db.userEmail(uid) ?: return@post call.respond(HttpStatusCode.BadRequest, err("invalid_reset_token", "Link invalid or expired"))
        if (ctx.isAdmin(email)) return@post call.respond(HttpStatusCode.BadRequest, err("invalid_reset_token", "Link invalid or expired"))
        ctx.db.setPassword(uid, ctx.hashPassword(req.password)) // alle bestehenden Sitzungen werden ungültig; 2FA bleibt bestehen
        secLog.info("Passwort per E-Mail-Link zurückgesetzt konto={}", ProductAdmin.maskEmail(email))
        call.respond(HttpStatusCode.NoContent)
    }

    // Admin: Passwort mit Wiederherstellungsschlüssel zurücksetzen
    post("/admin-recover") {
        val addr = ip(call)
        val req = call.receive<AdminRecoverRequest>()
        val email = req.email.trim().lowercase().take(254)
        if (ctx.recoverIp.isLimited(addr)) return@post tooMany(call, ctx.recoverIp.retryAfterSeconds(addr))
        if (ctx.recoverMail.isLimited(email)) return@post tooMany(call, ctx.recoverMail.retryAfterSeconds(email))
        PasswordPolicy.validate(req.password)?.let { code -> return@post call.respond(HttpStatusCode.BadRequest, err(code, "Invalid password")) }
        val user = if (ctx.isAdmin(email)) ctx.db.findUser(email) else null
        val code = ctx.recovery.normalize(req.recoveryCode)
        val ok = user != null && code != null && ctx.db.totp(user.id)?.enabled == true && ctx.db.consumeRecoveryCode(user.id, ctx.recovery.hash(code), ctx.now())
        if (!ok) {
            ctx.recoverIp.tryAcquire(addr); ctx.recoverMail.tryAcquire(email)
            secLog.warn("Admin-Wiederherstellung fehlgeschlagen ip={} konto={}", addr, ProductAdmin.maskEmail(email))
            return@post call.respond(HttpStatusCode.BadRequest, err("invalid_recovery", "Recovery key invalid"))
        }
        ctx.db.setPassword(user!!.id, ctx.hashPassword(req.password))
        secLog.warn("ADMIN-Passwort mit Wiederherstellungsschlüssel zurückgesetzt konto={} verbleibende Schlüssel={}", ProductAdmin.maskEmail(email), ctx.db.recoveryCodesLeft(user.id))
        call.respond(HttpStatusCode.NoContent)
    }
}

/** Angemeldet: 2FA verwalten (/api/me/2fa/…). */
fun Route.twoFactorRoutes(ctx: AuthContext, tooMany: suspend (ApplicationCall, Long) -> Unit) {
    fun ApplicationCall.uid() = principal<JWTPrincipal>()!!.payload.subject.toLong()
    fun ApplicationCall.mfaClaim() = principal<JWTPrincipal>()!!.payload.getClaim("mfa").asBoolean() == true

    get("/2fa") {
        val uid = call.uid(); val email = ctx.db.userEmail(uid) ?: ""
        val st = ctx.db.totp(uid)
        call.respond(TwoFactorStatus(st?.enabled == true, if (st?.enabled == true) ctx.db.recoveryCodesLeft(uid) else 0, ctx.isAdmin(email)))
    }

    post("/2fa/setup") {
        val uid = call.uid()
        if (ctx.mfaUser.isLimited("u$uid")) return@post tooMany(call, ctx.mfaUser.retryAfterSeconds("u$uid"))
        if (ctx.db.totp(uid)?.enabled == true) return@post call.respond(HttpStatusCode.Conflict, err("mfa_already_enabled", "2FA is already enabled"))
        val secret = Totp.newSecret()
        ctx.db.setPendingTotp(uid, ctx.box.seal(secret))
        val b32 = Totp.base32(secret)
        val uri = Totp.otpauthUri("VeganMarket", ctx.db.userEmail(uid) ?: "account", b32)
        call.respond(TwoFactorSetup(b32, uri, Totp.qrRows(uri)))
    }

    post("/2fa/enable") {
        val uid = call.uid()
        if (ctx.mfaUser.isLimited("u$uid")) return@post tooMany(call, ctx.mfaUser.retryAfterSeconds("u$uid"))
        val st = ctx.db.totp(uid)
        val sealed = st?.sealedSecret
        if (st == null || st.enabled || sealed == null) return@post call.respond(HttpStatusCode.Conflict, err("mfa_setup_missing", "Start the setup first"))
        val secret = ctx.box.open(sealed) ?: return@post call.respond(HttpStatusCode.Conflict, err("mfa_setup_missing", "Start the setup first"))
        val step = Totp.verify(secret, call.receive<TwoFactorEnableRequest>().code.take(20), ctx.now(), st.lastStep)
        if (step == null) { ctx.mfaUser.tryAcquire("u$uid"); return@post call.respond(HttpStatusCode.BadRequest, err("invalid_code", "Wrong code")) }
        val codes = ctx.recovery.generate()
        ctx.db.enableTotp(uid, step, codes.map { ctx.recovery.hash(it) })
        val version = ctx.db.bumpTokenVersion(uid) // andere Geräte müssen sich neu (mit 2FA) anmelden
        secLog.info("2FA aktiviert konto={}", ProductAdmin.maskEmail(ctx.db.userEmail(uid) ?: "?"))
        call.respond(TwoFactorEnabled(codes, ctx.issueToken(uid, version, true)))
    }

    post("/2fa/disable") {
        val uid = call.uid(); val email = ctx.db.userEmail(uid) ?: ""
        if (ctx.isAdmin(email)) return@post call.respond(HttpStatusCode.Forbidden, err("mfa_required_for_admin", "2FA cannot be disabled for administrators"))
        if (ctx.mfaUser.isLimited("u$uid")) return@post tooMany(call, ctx.mfaUser.retryAfterSeconds("u$uid"))
        val r = call.receive<TwoFactorDisableRequest>()
        val user = ctx.db.findUser(email)
        if (user == null || !ctx.verifyPassword(r.password.take(256), user.passwordHash) || !ctx.checkSecondFactor(uid, r.code.take(40))) {
            ctx.mfaUser.tryAcquire("u$uid"); return@post call.respond(HttpStatusCode.Forbidden, err("bad_credentials", "Wrong password or code"))
        }
        ctx.db.disableTotp(uid)
        call.respond(AuthResponse(ctx.issueToken(uid, ctx.db.bumpTokenVersion(uid), false), email))
    }

    post("/2fa/recovery") {
        val uid = call.uid(); val email = ctx.db.userEmail(uid) ?: ""
        if (ctx.mfaUser.isLimited("u$uid")) return@post tooMany(call, ctx.mfaUser.retryAfterSeconds("u$uid"))
        if (ctx.db.totp(uid)?.enabled != true) return@post call.respond(HttpStatusCode.Conflict, err("mfa_not_enabled", "2FA is not enabled"))
        val r = call.receive<TwoFactorRecoveryRequest>()
        val user = ctx.db.findUser(email)
        if (user == null || !ctx.verifyPassword(r.password.take(256), user.passwordHash) || !ctx.checkSecondFactor(uid, r.code.take(40))) {
            ctx.mfaUser.tryAcquire("u$uid"); return@post call.respond(HttpStatusCode.Forbidden, err("bad_credentials", "Wrong password or code"))
        }
        val codes = ctx.recovery.generate()
        ctx.db.replaceRecoveryCodes(uid, codes.map { ctx.recovery.hash(it) })
        call.respond(TwoFactorEnabled(codes, ctx.issueToken(uid, ctx.db.tokenVersion(uid) ?: 0, true)))
    }
}
