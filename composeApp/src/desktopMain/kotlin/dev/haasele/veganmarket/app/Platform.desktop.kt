package dev.haasele.veganmarket.app

import java.util.prefs.Preferences

private val prefs: Preferences = Preferences.userRoot().node("veganmarket").also { new ->
    // Einmalig die Einstellungen (Login, Gast-Einstellungen, Sprache) aus der Zeit vor der Umbenennung übernehmen
    if (new.keys().isEmpty() && Preferences.userRoot().nodeExists("prospekt-kompass")) {
        val old = Preferences.userRoot().node("prospekt-kompass")
        old.keys().forEach { k -> old.get(k, null)?.let { new.put(k, it) } }
        old.removeNode()
    }
}

actual fun apiBaseUrl(): String = System.getenv("API_URL") ?: "http://localhost:8081"

actual fun loadToken(): String? = prefs.get("token", null)

actual fun saveToken(token: String?) {
    if (token == null) prefs.remove("token") else prefs.put("token", token)
}

actual fun deviceLanguage(): String = java.util.Locale.getDefault().language.lowercase()

actual fun loadPref(key: String): String? = prefs.get("pref.$key", null)

actual fun savePref(key: String, value: String?) {
    if (value == null) prefs.remove("pref.$key") else prefs.put("pref.$key", value)
}

actual fun applyDocumentLanguage(code: String) { }
