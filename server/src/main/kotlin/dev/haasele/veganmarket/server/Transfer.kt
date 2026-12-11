package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.TransferItem
import dev.haasele.veganmarket.shared.TransferPayload
import kotlinx.serialization.json.Json
import java.security.SecureRandom

/**
 * Kurzzeitige Übergabe einer Einkaufsliste an ein anderes Gerät (ohne Konto): 6-stelliger Zufallscode, 5 Minuten gültig,
 * einmal abholbar. Liegt im [Cache] (mit Redis-kompatiblem Dienst gilt der Code auf jeder Instanz); die Abfrage ist je IP und
 * global gegen Raten begrenzt (siehe Application.kt).
 */
class TransferStore(private val cache: Cache, private val ttlMs: Long = 5 * 60_000L) {
    private val random = SecureRandom()
    private val json = Json
    val ttlSeconds: Int get() = (ttlMs / 1000).toInt()

    /** @return den Code, oder null bei ungültigen Daten. */
    suspend fun put(items: List<TransferItem>): String? {
        if (items.isEmpty() || items.size > MAX_ITEMS || items.any { it.text.isBlank() || it.text.length > MAX_TEXT }) return null
        val bytes = json.encodeToString(TransferPayload.serializer(), TransferPayload(items.map { TransferItem(it.text.trim(), it.done) })).toByteArray()
        repeat(20) {
            val code = "%06d".format(random.nextInt(1_000_000))
            if (cache.setIfAbsent("transfer:$code", bytes, ttlMs)) return code
        }
        return null
    }

    /** Holt die Liste ab und löscht sie (einmalig). */
    suspend fun take(code: String): List<TransferItem>? {
        if (code.length != 6 || !code.all { it in '0'..'9' }) return null
        val b = cache.getAndDelete("transfer:$code") ?: return null
        return runCatching { json.decodeFromString(TransferPayload.serializer(), b.toString(Charsets.UTF_8)).items }.getOrNull()
    }

    companion object { const val MAX_ITEMS = 200; const val MAX_TEXT = 255 }
}
