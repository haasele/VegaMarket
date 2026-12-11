package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.Offer

/** Für Tests: ingest, das nicht archiviert/gelöscht sein darf. */
fun ProductStore.must(o: Offer): Offer = ingest(o) ?: error("Angebot wurde nicht ausgeliefert (archiviert/gelöscht?)")

fun newTestDb(prefix: String = "tdb"): Db =
    Db("jdbc:sqlite:" + java.io.File.createTempFile(prefix.padEnd(3, 'x'), ".db").also { it.deleteOnExit() }.absolutePath)

/** Tests: Admin-Konto mit eingerichteter 2FA und ein mit dem zweiten Faktor bestätigtes Token (wie nach vollständiger Anmeldung). */
fun adminTokenFor(db: Db, email: String, serverSecret: String, mfa: Boolean = true, issuedAtMs: Long = System.currentTimeMillis()): String {
    val e = email.lowercase()
    val uid = db.findUser(e)?.id ?: db.createUser(e, at.favre.lib.crypto.bcrypt.BCrypt.withDefaults().hashToString(4, "passwort123".toCharArray()))!!
    if (db.totp(uid)?.enabled != true) { db.setPendingTotp(uid, SecretBox(serverSecret).seal(Totp.newSecret())); db.enableTotp(uid, 0, emptyList()) }
    return com.auth0.jwt.JWT.create().withIssuer("veganmarket").withAudience("veganmarket-app").withSubject(uid.toString())
        .withClaim("tv", db.tokenVersion(uid) ?: 0).withClaim("mfa", mfa).withIssuedAt(java.util.Date(issuedAtMs))
        .withExpiresAt(java.util.Date(System.currentTimeMillis() + 3_600_000)).sign(com.auth0.jwt.algorithms.Algorithm.HMAC256(serverSecret))
}
