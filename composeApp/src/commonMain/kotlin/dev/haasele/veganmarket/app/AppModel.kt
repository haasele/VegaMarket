package dev.haasele.veganmarket.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.haasele.veganmarket.shared.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Zustand der App. Gast: Einstellungen nur lokal auf diesem Gerät. Eingeloggt: Einstellungen, Favoriten und Liste werden
 * auf dem Server gespeichert und mit allen Geräten synchronisiert. Sprache und Tour-Status sind immer gerätelokal.
 */
class AppModel(private val scope: CoroutineScope) {
    private var token: String? = loadToken()
    private val api = Api(apiBaseUrl()) { token }

    var email by mutableStateOf<String?>(null); private set
    val loggedIn get() = email != null

    var mode by mutableStateOf(ViewMode.ALL); private set
    var retailers by mutableStateOf<Set<Retailer>>(emptySet()); private set
    var showUnclear by mutableStateOf(false); private set
    var query by mutableStateOf(""); private set

    var offers by mutableStateOf<List<Offer>>(emptyList()); private set
    var hiddenCount by mutableStateOf(0); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<UiError?>(null)

    // ---- Sprache, Willkommens-Tour, Einstellungen (gerätelokal)
    var languagePref by mutableStateOf(runCatching { LanguagePref.valueOf(loadPref("lang") ?: "SYSTEM") }.getOrDefault(LanguagePref.SYSTEM)); private set
    /** Englisch ist Standard; Deutsch nur, wenn das Gerät Deutsch meldet (oder explizit gewählt). */
    val lang: Lang get() = resolveLang(languagePref, deviceLanguage())
    var onboarded by mutableStateOf(loadPref("onboarded") == "1"); private set
    var showSettings by mutableStateOf(false)

    var favorites by mutableStateOf<Set<String>>(emptySet()); private set
    val shopping = mutableStateListOf<ShoppingItem>()

    /** Anzeige: Angebote nach Händler gruppieren (gerätelokal) und Ansicht der Einkaufsliste. */
    var groupByStore by mutableStateOf(loadPref("groupByStore") == "1"); private set
    var shoppingView by mutableStateOf(runCatching { ShoppingView.valueOf(loadPref("shoppingView") ?: "LIST") }.getOrDefault(ShoppingView.LIST)); private set
    fun changeGroupByStore(v: Boolean) { groupByStore = v; savePref("groupByStore", if (v) "1" else "0") }
    fun changeShoppingView(v: ShoppingView) { shoppingView = v; savePref("shoppingView", v.name) }
    fun clearStores() { retailers = emptySet(); persistSettings(); reload() }
    fun setStores(set: Set<Retailer>) { retailers = set; persistSettings(); reload() }

    var showLogin by mutableStateOf(false)
    var authError by mutableStateOf<UiError?>(null); private set

    private var loadJob: Job? = null

    init {
        scope.launch {
            if (token != null) restoreSession() else loadLocalSettings()
            reload()
        }
    }

    private fun uiError(e: Throwable): UiError {
        // Token widerrufen/abgelaufen (z. B. Passwort woanders geändert): lokal abmelden statt ständig Fehler zu zeigen
        if (e is ApiException && e.status == 401 && token != null) { token = null; saveToken(null); email = null; favorites = emptySet(); shopping.clear(); loadLocalSettings() }
        return if (e is ApiException) UiError(UiError.Kind.API, e.code, e.message) else UiError(UiError.Kind.GENERIC, detail = e.message)
    }

    // ---- Angebote

    private fun reload(debounceMs: Long = 0) {
        loadJob?.cancel()
        loadJob = scope.launch {
            if (debounceMs > 0) delay(debounceMs)
            loading = true
            try {
                val r = api.offers(mode, retailers, query, showUnclear)
                offers = r.offers
                hiddenCount = r.hiddenCount
                error = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = UiError(UiError.Kind.LOAD_OFFERS, detail = e.message)
            } finally {
                loading = false
            }
        }
    }

    fun changeMode(m: ViewMode) { mode = m; persistSettings(); reload() }
    fun toggleRetailer(r: Retailer) { retailers = if (r in retailers) retailers - r else retailers + r; persistSettings(); reload() }
    fun changeShowUnclear(v: Boolean) { showUnclear = v; persistSettings(); reload() }
    fun changeQuery(q: String) { query = q; reload(debounceMs = 300) }

    private fun persistSettings() {
        if (loggedIn) scope.launch { runCatching { api.saveSettings(UserSettings(mode, retailers, showUnclear, onboarded)) } }
        else saveLocalSettings()
    }

    /** Gast: Einstellungen nur auf diesem Gerät. */
    private fun saveLocalSettings() {
        savePref("mode", mode.name); savePref("retailers", retailers.joinToString(",") { it.name }); savePref("unclear", if (showUnclear) "1" else "0")
    }

    private fun loadLocalSettings() {
        mode = runCatching { ViewMode.valueOf(loadPref("mode") ?: "ALL") }.getOrDefault(ViewMode.ALL)
        retailers = (loadPref("retailers") ?: "").split(',').mapNotNull { runCatching { Retailer.valueOf(it) }.getOrNull() }.toSet()
        showUnclear = loadPref("unclear") == "1"
        loadLocalLists()
    }

    // ---- Gast: Favoriten und Einkaufsliste liegen nur auf diesem Gerät
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun loadLocalLists() {
        favorites = (loadPref("favs") ?: "").split(',').filter { it.isNotBlank() }.toSet()
        shopping.clear()
        runCatching { json.decodeFromString<List<ShoppingItem>>(loadPref("shopping") ?: "[]") }.getOrNull()?.let { shopping.addAll(it) }
    }

    private fun saveLocalLists() {
        if (loggedIn) return
        savePref("favs", favorites.joinToString(","))
        savePref("shopping", json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ShoppingItem.serializer()), shopping.toList()))
    }

    private fun nextLocalId() = (shopping.minOfOrNull { it.id } ?: 0L).coerceAtMost(0L) - 1

    /** Beim Anmelden: lokale Gast-Daten ins Konto übernehmen (statt sie zu verlieren). */
    private suspend fun migrateGuestData() {
        val favs = (loadPref("favs") ?: "").split(',').filter { it.isNotBlank() }
        val items = runCatching { json.decodeFromString<List<ShoppingItem>>(loadPref("shopping") ?: "[]") }.getOrDefault(emptyList())
        favs.take(200).forEach { runCatching { api.setFavorite(it, true) } }
        items.take(200).forEach { runCatching { api.addShopping(it.text, it.offerId) } }
        savePref("favs", null); savePref("shopping", null)
    }

    fun changeLanguage(p: LanguagePref) { languagePref = p; savePref("lang", p.name) }

    /** Tour abgeschlossen: gewählte Ernährungsweise übernehmen und merken (bei Konto auch auf dem Server). */
    fun completeOnboarding(chosen: ViewMode) {
        mode = chosen; onboarded = true; savePref("onboarded", "1")
        persistSettings(); reload()
    }

    fun replayTour() { showSettings = false; onboarded = false }

    // ---- Login

    private suspend fun restoreSession() {
        try {
            val s = api.settings()
            applySettings(s)
            loadUserData()
            email = api.profileEmail()
        } catch (_: Exception) {
            // Token abgelaufen/ungültig -> als Gast weitermachen
            token = null; saveToken(null); loadLocalSettings()
        }
    }

    private fun applySettings(s: UserSettings) {
        mode = s.mode; retailers = s.retailers; showUnclear = s.showUnclear
        // Konto kennt die Tour schon (anderes Gerät): hier nicht erneut zeigen
        if (s.onboarded && !onboarded) { onboarded = true; savePref("onboarded", "1") }
    }

    private suspend fun loadUserData() {
        favorites = api.favorites()
        shopping.clear(); shopping.addAll(api.shopping())
    }

    fun authenticate(email: String, password: String, register: Boolean) {
        scope.launch {
            authError = null
            try {
                val r = if (register) api.register(email, password) else api.login(email, password)
                token = r.token; saveToken(r.token)
                this@AppModel.email = r.email
                if (register) persistSettings() else applySettings(api.settings())
                migrateGuestData()
                loadUserData()
                showLogin = false
                reload()
            } catch (e: Exception) {
                authError = uiError(e)
            }
        }
    }

    /** @return null bei Erfolg, sonst der Fehler. */
    suspend fun changePassword(current: String, new: String): UiError? = try {
        val r = api.changePassword(current, new); token = r.token; saveToken(r.token); null
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { uiError(e) }

    /** Auf allen Geräten abmelden (auch hier). */
    fun logoutEverywhere() { scope.launch { runCatching { api.logoutEverywhere() }; logout() } }

    /** Konto endgültig löschen (mit Passwort bestätigt). @return null bei Erfolg. */
    suspend fun deleteAccount(password: String): UiError? = try {
        api.deleteAccount(password); logout(); showSettings = false; null
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { uiError(e) }

    fun logout() {
        token = null; saveToken(null); email = null
        favorites = emptySet(); shopping.clear()
        loadLocalSettings() // zurück zu den lokalen Gast-Einstellungen dieses Geräts
        reload()
    }

    // ---- Favoriten / Einkaufsliste (nur eingeloggt)

    /** Produktdetails (Prüfstatus, Belege, Preis-Historie); null, wenn nicht ladbar. */
    suspend fun loadProduct(id: Long): ProductDetail? = try { api.product(id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    /** Meldung senden. @return null bei Erfolg (zweiter Wert: bestehende Meldung aktualisiert), sonst der Fehler. */
    suspend fun report(productId: Long, r: ReportRequest): Pair<Boolean, UiError?> = try {
        api.report(productId, r) to null
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false to uiError(e) }

    fun toggleFavorite(offer: Offer) {
        val on = offer.id !in favorites
        favorites = if (on) favorites + offer.id else favorites - offer.id
        if (!loggedIn) { saveLocalLists(); return }
        scope.launch { runCatching { api.setFavorite(offer.id, on) }.onFailure { error = uiError(it) } }
    }

    fun addToShopping(offer: Offer) {
        val text = "${offer.title} (${offer.retailer.label})"
        if (!loggedIn) { shopping.add(ShoppingItem(nextLocalId(), text, offer.id, false, offer)); saveLocalLists(); return }
        scope.launch {
            runCatching { api.addShopping(text, offer.id) }
                .onSuccess { shopping.add(it) }.onFailure { error = uiError(it) }
        }
    }

    fun addShoppingText(text: String) {
        if (text.isBlank()) return
        if (!loggedIn) { shopping.add(ShoppingItem(nextLocalId(), text.trim().take(255), null, false)); saveLocalLists(); return }
        scope.launch { runCatching { api.addShopping(text, null) }.onSuccess { shopping.add(it) }.onFailure { error = uiError(it) } }
    }

    fun toggleShopping(item: ShoppingItem) {
        val i = shopping.indexOf(item).takeIf { it >= 0 } ?: return
        shopping[i] = item.copy(done = !item.done)
        if (!loggedIn) { saveLocalLists(); return }
        scope.launch { runCatching { api.toggleShopping(item.id) } }
    }

    fun deleteShopping(item: ShoppingItem) {
        shopping.remove(item)
        if (!loggedIn) { saveLocalLists(); return }
        scope.launch { runCatching { api.deleteShopping(item.id) } }
    }

    /** Erledigte Einträge entfernen. */
    fun clearDone() { shopping.filter { it.done }.forEach(::deleteShopping) }

    // ---- Übergabe an ein anderes Gerät (6-stelliger Code, 5 Minuten gültig)

    suspend fun sendToPhone(): Pair<TransferCreated?, UiError?> = try {
        api.createTransfer(shopping.map { TransferItem(it.text, it.done) }) to null
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null to uiError(e) }

    /** Liste per Code abholen und der eigenen Liste hinzufügen. @return Anzahl übernommener Einträge oder Fehler. */
    suspend fun receiveList(code: String): Pair<Int, UiError?> = try {
        val items = api.pickupTransfer(code.trim()).items
        items.forEach { t ->
            if (!loggedIn) shopping.add(ShoppingItem(nextLocalId(), t.text, null, t.done))
            else runCatching { api.addShopping(t.text, null) }.onSuccess { shopping.add(it.copy(done = false)) }
        }
        saveLocalLists()
        items.size to null
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { 0 to uiError(e) }

    /** Alle Angebote als Klartext (für Export). */
    fun exportText(header: String, doneMark: String, openMark: String): String =
        header + "\n\n" + shopping.joinToString("\n") { (if (it.done) doneMark else openMark) + " " + it.text }
}

enum class ShoppingView { LIST, COMPACT, TILES }
