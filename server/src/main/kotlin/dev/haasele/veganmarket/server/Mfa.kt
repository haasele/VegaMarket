package dev.haasele.veganmarket.server

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** TOTP nach RFC 6238 (HMAC-SHA1, 30 s, 6 Stellen) – kompatibel zu Google Authenticator, Aegis, 2FAS, Bitwarden, 1Password … */
object Totp {
    private const val STEP_SECONDS = 30L
    private val random = SecureRandom()
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun newSecret(): ByteArray = ByteArray(20).also(random::nextBytes)

    fun base32(b: ByteArray): String = buildString {
        var buffer = 0; var bits = 0
        for (x in b) { buffer = (buffer shl 8) or (x.toInt() and 0xFF); bits += 8; while (bits >= 5) { append(ALPHABET[(buffer shr (bits - 5)) and 31]); bits -= 5 } }
        if (bits > 0) append(ALPHABET[(buffer shl (5 - bits)) and 31])
    }

    fun fromBase32(s: String): ByteArray {
        val out = java.io.ByteArrayOutputStream(); var buffer = 0; var bits = 0
        for (c in s.uppercase().filter { it != ' ' && it != '=' }) {
            val v = ALPHABET.indexOf(c); require(v >= 0) { "ungültiges Base32-Zeichen" }
            buffer = (buffer shl 5) or v; bits += 5
            if (bits >= 8) { out.write((buffer shr (bits - 8)) and 0xFF); bits -= 8 }
        }
        return out.toByteArray()
    }

    fun step(nowMs: Long) = nowMs / 1000 / STEP_SECONDS

    fun code(secret: ByteArray, step: Long): String {
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(secret, "HmacSHA1")) }
        val h = mac.doFinal(java.nio.ByteBuffer.allocate(8).putLong(step).array())
        val o = h[h.size - 1].toInt() and 0x0F
        val bin = ((h[o].toInt() and 0x7F) shl 24) or ((h[o + 1].toInt() and 0xFF) shl 16) or ((h[o + 2].toInt() and 0xFF) shl 8) or (h[o + 3].toInt() and 0xFF)
        return (bin % 1_000_000).toString().padStart(6, '0')
    }

    /**
     * Prüft einen Code im Fenster ±1 Schritt (Uhrabweichung). Ein Schritt darf nur einmal verwendet werden: [lastUsedStep] schützt vor Wiederverwendung.
     * @return der verwendete Schritt, sonst null
     */
    fun verify(secret: ByteArray, input: String, nowMs: Long, lastUsedStep: Long): Long? {
        val digits = input.filter { it.isDigit() }
        if (digits.length != 6 || input.any { !it.isDigit() && it != ' ' && it != '-' }) return null
        val now = step(nowMs)
        var hit: Long? = null
        for (s in now - 1..now + 1) { // alle Schritte prüfen (gleiche Laufzeit)
            if (MessageDigest.isEqual(code(secret, s).toByteArray(), digits.toByteArray()) && s > lastUsedStep && hit == null) hit = s
        }
        return hit
    }

    fun otpauthUri(issuer: String, account: String, secretBase32: String): String {
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        return "otpauth://totp/${enc(issuer)}:${enc(account)}?secret=$secretBase32&issuer=${enc(issuer)}&algorithm=SHA1&digits=6&period=30"
    }

    /** QR-Code als Zeilen aus '0'/'1' (ein Modul je Zeichen). */
    fun qrRows(content: String): List<String> {
        val m = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
        return (0 until m.height).map { y -> (0 until m.width).joinToString("") { x -> if (m.get(x, y)) "1" else "0" } }
    }
}

/** Verschlüsselt das TOTP-Geheimnis in der Datenbank (AES-256-GCM); der Schlüssel wird aus dem Server-Geheimnis abgeleitet, steht also nie neben den Daten. */
class SecretBox(serverSecret: String) {
    private val key = SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(("veganmarket-secretbox-v1|$serverSecret").toByteArray()), "AES")
    private val random = SecureRandom()

    fun seal(plain: ByteArray): String {
        val iv = ByteArray(12).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        return Base64.getEncoder().encodeToString(iv + c.doFinal(plain))
    }

    fun open(sealed: String): ByteArray? = runCatching {
        val b = Base64.getDecoder().decode(sealed)
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, b.copyOfRange(0, 12))) }.doFinal(b, 12, b.size - 12)
    }.getOrNull()
}

/** Wiederherstellungsschlüssel: zufällig (50 Bit), nur als HMAC gespeichert, je Schlüssel einmal einlösbar. */
class RecoveryCodes(serverSecret: String) {
    private val random = SecureRandom()
    private val mac = SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(("veganmarket-recovery-v1|$serverSecret").toByteArray()), "HmacSHA256")
    private val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // ohne 0/O/1/I

    fun generate(n: Int = COUNT): List<String> = List(n) {
        val c = CharArray(10) { alphabet[random.nextInt(alphabet.length)] }
        String(c, 0, 5) + "-" + String(c, 5, 5)
    }

    /** Eingaben wie "abcde 12345" oder "ABCDE-12345" werden vereinheitlicht. */
    fun normalize(input: String): String? {
        val s = input.uppercase().filter { it.isLetterOrDigit() }
        return if (s.length == 10 && s.all { it in alphabet }) s.substring(0, 5) + "-" + s.substring(5) else null
    }

    fun hash(code: String): String = Mac.getInstance("HmacSHA256").apply { init(mac) }.doFinal(code.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object { const val COUNT = 10 }
}
