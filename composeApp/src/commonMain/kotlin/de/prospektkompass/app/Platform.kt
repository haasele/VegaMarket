package de.prospektkompass.app

/** Basis-URL des Servers. Web: gleiche Origin (Produktion) bzw. localhost:8081 (Entwicklung). */
expect fun apiBaseUrl(): String

/** Login-Token dauerhaft ablegen (Web: localStorage, Desktop: Preferences). */
expect fun loadToken(): String?

expect fun saveToken(token: String?)
