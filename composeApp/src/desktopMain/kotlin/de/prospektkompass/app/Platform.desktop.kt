package de.prospektkompass.app

import java.util.prefs.Preferences

private val prefs = Preferences.userRoot().node("prospekt-kompass")

actual fun apiBaseUrl(): String = System.getenv("API_URL") ?: "http://localhost:8081"

actual fun loadToken(): String? = prefs.get("token", null)

actual fun saveToken(token: String?) {
    if (token == null) prefs.remove("token") else prefs.put("token", token)
}
