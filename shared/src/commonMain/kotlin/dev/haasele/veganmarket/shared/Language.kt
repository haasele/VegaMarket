package dev.haasele.veganmarket.shared

/** Nutzerwahl der Sprache. SYSTEM = Gerätesprache. */
enum class LanguagePref { SYSTEM, EN, DE }

/**
 * Englisch ist Standard und Rückfall. Deutsch wird nur genutzt, wenn das Gerät Deutsch meldet
 * (Sprachcode "de", auch "de-AT", "de_CH" …) – oder wenn der Nutzer es ausdrücklich wählt.
 */
fun resolveLang(pref: LanguagePref, deviceLanguage: String?): Lang = when (pref) {
    LanguagePref.EN -> Lang.EN
    LanguagePref.DE -> Lang.DE
    LanguagePref.SYSTEM -> {
        val code = deviceLanguage.orEmpty().trim().lowercase()
        if (code == "de" || code.startsWith("de-") || code.startsWith("de_")) Lang.DE else Lang.EN
    }
}
