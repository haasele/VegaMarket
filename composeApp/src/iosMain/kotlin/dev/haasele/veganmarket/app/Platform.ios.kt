@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.haasele.veganmarket.app

// ACHTUNG: Diese Datei wurde auf einem Linux-Rechner geschrieben und konnte dort NICHT kompiliert werden
// (Kotlin/Native-iOS braucht einen Mac mit Xcode). Bitte auf dem Mac bauen und Compilerfehler melden/beheben.

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSLocale
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.preferredLanguages
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/** Server-Adresse aus der Info.plist (Schlüssel API_BASE_URL, gesetzt über iosApp/project.yml). */
actual fun apiBaseUrl(): String =
    (NSBundle.mainBundle.objectForInfoDictionaryKey("API_BASE_URL") as? String)?.trimEnd('/')?.takeIf { it.startsWith("https://") }
        ?: "https://invalid.example" // ohne gültige HTTPS-Adresse bewusst unbenutzbar statt falsch

actual fun deviceLanguage(): String =
    (NSLocale.preferredLanguages.firstOrNull() as? String)?.substringBefore('-')?.lowercase() ?: "en"

private val defaults get() = NSUserDefaults.standardUserDefaults

actual fun loadPref(key: String): String? = defaults.stringForKey("pref.$key")

actual fun savePref(key: String, value: String?) {
    if (value == null) defaults.removeObjectForKey("pref.$key") else defaults.setObject(value, "pref.$key")
}

actual fun applyDocumentLanguage(code: String) { /* nur Web */ }

// ---- Anmelde-Token im Schlüsselbund (Keychain), nicht in UserDefaults

private const val KEYCHAIN_SERVICE = "dev.haasele.veganmarket"
private const val KEYCHAIN_ACCOUNT = "token"

/** Baut ein Keychain-Abfrage-Dictionary (Klasse, Service, Konto + [extra]) und gibt es nach [block] frei. */
private fun <T> withQuery(extra: List<Pair<Any?, Any?>> = emptyList(), block: (CFDictionaryRef?) -> T): T {
    val dict = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
    val service = CFBridgingRetain(KEYCHAIN_SERVICE)
    val account = CFBridgingRetain(KEYCHAIN_ACCOUNT)
    try {
        CFDictionaryAddValue(dict, kSecClass, kSecClassGenericPassword)
        CFDictionaryAddValue(dict, kSecAttrService, service)
        CFDictionaryAddValue(dict, kSecAttrAccount, account)
        extra.forEach { (k, v) -> CFDictionaryAddValue(dict, k as kotlinx.cinterop.COpaquePointer?, v as kotlinx.cinterop.COpaquePointer?) }
        return block(dict)
    } finally {
        CFRelease(dict); CFRelease(service); CFRelease(account)
    }
}

actual fun loadToken(): String? = memScoped {
    withQuery(listOf(kSecReturnData to kCFBooleanTrue, kSecMatchLimit to kSecMatchLimitOne)) { query ->
        val result = alloc<CFTypeRefVar>()
        if (SecItemCopyMatching(query, result.ptr) != errSecSuccess) return@withQuery null
        val data = CFBridgingRelease(result.value) as? NSData ?: return@withQuery null
        NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
    }
}

actual fun saveToken(token: String?) {
    withQuery { query -> SecItemDelete(query) } // vorhandenen Eintrag entfernen (Update = löschen + neu anlegen)
    if (token == null) return
    val data = (token as NSString).dataUsingEncoding(NSUTF8StringEncoding) ?: return
    val dataRef = CFBridgingRetain(data)
    try {
        withQuery(listOf(kSecValueData to dataRef, kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)) { query ->
            SecItemAdd(query, null)
        }
    } finally {
        CFRelease(dataRef)
    }
}

actual fun saveTextFile(name: String, text: String): String? = null

actual fun initialResetToken(): String? = null
