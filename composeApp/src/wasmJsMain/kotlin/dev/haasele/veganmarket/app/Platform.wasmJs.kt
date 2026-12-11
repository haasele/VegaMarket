package dev.haasele.veganmarket.app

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

actual fun deviceLanguage(): String = try { window.navigator.language.substringBefore('-').lowercase() } catch (_: Throwable) { "en" }

actual fun loadPref(key: String): String? = try { localStorage.getItem("pref.$key") } catch (_: Throwable) { null }

actual fun savePref(key: String, value: String?) {
    try { if (value == null) localStorage.removeItem("pref.$key") else localStorage.setItem("pref.$key", value) } catch (_: Throwable) { }
}

actual fun applyDocumentLanguage(code: String) { try { kotlinx.browser.document.documentElement?.setAttribute("lang", code) } catch (_: Throwable) { } }

@JsFun("""(name, text) => {
  const url = URL.createObjectURL(new Blob([text], { type: 'text/plain;charset=utf-8' }));
  const a = document.createElement('a'); a.href = url; a.download = name; document.body.appendChild(a); a.click();
  setTimeout(() => { URL.revokeObjectURL(url); a.remove(); }, 1000);
}""")
private external fun jsDownload(name: String, text: String)

actual fun saveTextFile(name: String, text: String): String? = try { jsDownload(name, text); name } catch (_: Throwable) { null }

actual fun initialResetToken(): String? = try {
    val q = window.location.search.removePrefix("?").split('&').firstOrNull { it.startsWith("reset=") }?.removePrefix("reset=")?.takeIf { it.length in 20..100 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } }
    if (q != null) window.history.replaceState(null, "", window.location.pathname) // Code nicht in der Adresszeile/Chronik stehen lassen
    q
} catch (_: Throwable) { null }
