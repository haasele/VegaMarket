package dev.haasele.veganmarket.shared

/** Barcode-Hilfen. Gültig sind EAN-13, EAN-8 und UPC-A (12-stellig, wird als EAN-13 mit führender 0 geführt). */
object Ean {
    /** @return normalisierte Ziffernfolge (8 oder 13 Stellen) mit korrekter Prüfziffer, sonst null. */
    fun normalize(raw: String?): String? {
        val d = raw?.filter { it.isDigit() } ?: return null
        val code = when (d.length) {
            8, 13 -> d
            12 -> "0$d"
            14 -> if (d.startsWith("0")) d.drop(1) else return null // GTIN-14 mit Indikator 0
            else -> return null
        }
        return code.takeIf(::checksumOk)
    }

    /** GS1-Prüfziffer (Modulo 10, Gewichte 3/1 von rechts). */
    fun checksumOk(code: String): Boolean {
        if (code.length != 8 && code.length != 13 || !code.all { it.isDigit() }) return false
        val digits = code.map { it - '0' }
        val sum = digits.dropLast(1).reversed().mapIndexed { i, v -> if (i % 2 == 0) v * 3 else v }.sum()
        return (10 - sum % 10) % 10 == digits.last()
    }
}
