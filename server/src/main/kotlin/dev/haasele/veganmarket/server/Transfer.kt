package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.TransferItem
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Kurzzeitige Übergabe einer Einkaufsliste an ein anderes Gerät (ohne Konto): 6-stelliger Zufallscode, 5 Minuten gültig,
 * einmal abholbar. Nur im Arbeitsspeicher; die Abfrage ist je IP und global gegen Raten begrenzt (siehe Application.kt).
 */
class TransferStore(private val ttlMs: Long = 5 * 60_000L, private val now: () -> Long = System::currentTimeMillis, private val maxLive: Int = 2_000) {
    private class Entry(val items: List<TransferItem>, val expires: Long)

    private val entries = ConcurrentHashMap<String, Entry>()
    private val random = SecureRandom()
    val ttlSeconds: Int get() = (ttlMs / 1000).toInt()

    /** @return den Code, oder null bei ungültigen Daten/zu vielen gleichzeitigen Übergaben. */
    @Synchronized
    fun put(items: List<TransferItem>): String? {
        purge()
        if (items.isEmpty() || items.size > MAX_ITEMS || items.any { it.text.isBlank() || it.text.length > MAX_TEXT }) return null
        if (entries.size >= maxLive) return null
        repeat(20) {
            val code = "%06d".format(random.nextInt(1_000_000))
            if (entries.putIfAbsent(code, Entry(items.map { TransferItem(it.text.trim(), it.done) }, now() + ttlMs)) == null) return code
        }
        return null
    }

    /** Holt die Liste ab und löscht sie (einmalig). */
    fun take(code: String): List<TransferItem>? {
        if (code.length != 6 || !code.all { it in '0'..'9' }) return null
        val e = entries.remove(code) ?: return null
        return if (e.expires > now()) e.items else null
    }

    private fun purge() { val t = now(); entries.entries.removeIf { it.value.expires <= t } }

    companion object { const val MAX_ITEMS = 200; const val MAX_TEXT = 255 }
}
