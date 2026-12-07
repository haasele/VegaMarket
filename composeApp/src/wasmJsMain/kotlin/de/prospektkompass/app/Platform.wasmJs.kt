package de.prospektkompass.app

import kotlinx.browser.localStorage
import kotlinx.browser.window

actual fun apiBaseUrl(): String =
    if (window.location.hostname == "localhost") "http://localhost:8081" else window.location.origin

actual fun loadToken(): String? = try { localStorage.getItem("token") } catch (_: Throwable) { null }

actual fun saveToken(token: String?) {
    try {
        if (token == null) localStorage.removeItem("token") else localStorage.setItem("token", token)
    } catch (_: Throwable) {
        // localStorage kann blockiert sein (Privatmodus); dann bleibt der Login nur für diese Sitzung.
    }
}
