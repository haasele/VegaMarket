package de.prospektkompass.app

import java.util.prefs.Preferences

private val prefs = Preferences.userRoot().node("prospekt-kompass")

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
