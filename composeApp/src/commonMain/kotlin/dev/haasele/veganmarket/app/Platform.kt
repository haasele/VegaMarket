package dev.haasele.veganmarket.app

/** Basis-URL des Servers. Web: gleiche Origin (Produktion) bzw. localhost:8081 (Entwicklung). */
expect fun apiBaseUrl(): String

/** Login-Token dauerhaft ablegen (Web: localStorage, Desktop: Preferences). */
expect fun loadToken(): String?

expect fun saveToken(token: String?)

/** Primäre Sprache des Geräts/Browsers als Sprachcode ("de", "en", "fr" …). */
expect fun deviceLanguage(): String

/** Lokale Einstellungen auf diesem Gerät (Gast-Modus, Sprache, Tour-Status). */
expect fun loadPref(key: String): String?

expect fun savePref(key: String, value: String?)

/** Setzt die Sprache des Dokuments (Web: <html lang>, wichtig für Screenreader/Rechtschreibung); Desktop: nichts. */
expect fun applyDocumentLanguage(code: String)
