package de.prospektkompass.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.prospektkompass.shared.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Zustand der App. Gast: Browsen + Modi (nur für diese Sitzung). Eingeloggt: alles wird gespeichert. */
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
    var error by mutableStateOf<String?>(null)

    var favorites by mutableStateOf<Set<String>>(emptySet()); private set
    val shopping = mutableStateListOf<ShoppingItem>()

    var showLogin by mutableStateOf(false)
    var authError by mutableStateOf<String?>(null); private set

    private var loadJob: Job? = null

    init {
        scope.launch {
            if (token != null) restoreSession()
            reload()
        }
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
                error = "Angebote konnten nicht geladen werden: ${e.message}"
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
        if (!loggedIn) return
        scope.launch { runCatching { api.saveSettings(UserSettings(mode, retailers, showUnclear)) } }
    }

    // ---- Login

    private suspend fun restoreSession() {
        try {
            val s = api.settings()
            applySettings(s)
            loadUserData()
            email = api.profileEmail()
        } catch (_: Exception) {
            // Token abgelaufen/ungültig -> als Gast weitermachen
            token = null; saveToken(null)
        }
    }

    private fun applySettings(s: UserSettings) { mode = s.mode; retailers = s.retailers; showUnclear = s.showUnclear }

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
                loadUserData()
                showLogin = false
                reload()
            } catch (e: Exception) {
                authError = e.message
            }
        }
    }

    fun logout() {
        token = null; saveToken(null); email = null
        favorites = emptySet(); shopping.clear()
        mode = ViewMode.ALL; retailers = emptySet(); showUnclear = false
        reload()
    }

    // ---- Favoriten / Einkaufsliste (nur eingeloggt)

    /** Produktdetails (Prüfstatus, Belege, Preis-Historie); null, wenn nicht ladbar. */
    suspend fun loadProduct(id: Long): ProductDetail? = try { api.product(id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    fun toggleFavorite(offer: Offer) {
        if (!loggedIn) { showLogin = true; return }
        val on = offer.id !in favorites
        favorites = if (on) favorites + offer.id else favorites - offer.id
        scope.launch { runCatching { api.setFavorite(offer.id, on) }.onFailure { error = it.message } }
    }

    fun addToShopping(offer: Offer) {
        if (!loggedIn) { showLogin = true; return }
        scope.launch {
            runCatching { api.addShopping("${offer.title} (${offer.retailer.label})", offer.id) }
                .onSuccess { shopping.add(it) }.onFailure { error = it.message }
        }
    }

    fun addShoppingText(text: String) {
        if (text.isBlank()) return
        scope.launch { runCatching { api.addShopping(text, null) }.onSuccess { shopping.add(it) }.onFailure { error = it.message } }
    }

    fun toggleShopping(item: ShoppingItem) {
        val i = shopping.indexOf(item).takeIf { it >= 0 } ?: return
        shopping[i] = item.copy(done = !item.done)
        scope.launch { runCatching { api.toggleShopping(item.id) } }
    }

    fun deleteShopping(item: ShoppingItem) {
        shopping.remove(item)
        scope.launch { runCatching { api.deleteShopping(item.id) } }
    }
}
