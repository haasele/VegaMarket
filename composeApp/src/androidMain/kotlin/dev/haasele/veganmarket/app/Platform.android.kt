package dev.haasele.veganmarket.app

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dev.haasele.veganmarket.BuildConfig
import java.util.Locale

/** Anwendungs-Kontext für die plattformabhängigen Funktionen (wird in [MainActivity] gesetzt). */
object AndroidAppContext {
    private lateinit var app: Context
    fun init(context: Context) { app = context.applicationContext }
    val context: Context get() = app
}

/** Server-Adresse: Debug = Entwicklungsrechner (10.0.2.2), Release = per -PapiBaseUrl festgelegte HTTPS-Adresse. */
actual fun apiBaseUrl(): String = BuildConfig.API_BASE_URL.trimEnd('/')

actual fun deviceLanguage(): String = Locale.getDefault().language.lowercase()

private val prefs: SharedPreferences by lazy { AndroidAppContext.context.getSharedPreferences("veganmarket", Context.MODE_PRIVATE) }

actual fun loadPref(key: String): String? = prefs.getString("pref.$key", null)

actual fun savePref(key: String, value: String?) {
    prefs.edit().apply { if (value == null) remove("pref.$key") else putString("pref.$key", value) }.apply()
}

/** Das Anmelde-Token liegt verschlüsselt (AES-256, Schlüssel im Android Keystore). Ist der Keystore nicht nutzbar, wird es nicht gespeichert (nie im Klartext). */
private val securePrefs: SharedPreferences? by lazy {
    runCatching {
        val ctx = AndroidAppContext.context
        EncryptedSharedPreferences.create(
            ctx, "veganmarket_secure", MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrNull()
}

actual fun loadToken(): String? = runCatching { securePrefs?.getString("token", null) }.getOrNull()

actual fun saveToken(token: String?) {
    runCatching { securePrefs?.edit()?.apply { if (token == null) remove("token") else putString("token", token) }?.apply() }
}

actual fun applyDocumentLanguage(code: String) { /* nur Web */ }

actual fun saveTextFile(name: String, text: String): String? = runCatching {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"; putExtra(android.content.Intent.EXTRA_SUBJECT, name); putExtra(android.content.Intent.EXTRA_TEXT, text)
    }
    AndroidAppContext.context.startActivity(android.content.Intent.createChooser(send, name).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    name
}.getOrNull()

actual fun initialResetToken(): String? = null
