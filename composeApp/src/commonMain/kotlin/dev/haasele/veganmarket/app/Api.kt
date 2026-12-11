package dev.haasele.veganmarket.app

import dev.haasele.veganmarket.shared.*
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.*
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

class ApiException(message: String, val code: String? = null, val status: Int = 0) : Exception(message)

class Api(private val baseUrl: String, private val token: () -> String?) {
    private val http = HttpClient {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; encodeDefaults = true }) }
    }

    private fun HttpRequestBuilder.auth() {
        token()?.let { bearerAuth(it) }
        contentType(ContentType.Application.Json)
    }

    private suspend fun HttpResponse.check(): HttpResponse {
        if (!status.isSuccess()) {
            val err = runCatching { body<ErrorResponse>() }.getOrNull()
            throw ApiException(err?.error ?: "HTTP ${status.value}", err?.code, status.value)
        }
        return this
    }

    suspend fun offers(mode: ViewMode, retailers: Set<Retailer>, query: String, showUnclear: Boolean): OffersResponse =
        http.get("$baseUrl/api/offers") {
            parameter("mode", mode.name)
            if (retailers.isNotEmpty()) parameter("retailers", retailers.joinToString(",") { it.name })
            if (query.isNotBlank()) parameter("q", query)
            parameter("showUnclear", showUnclear)
        }.check().body()

    suspend fun product(id: Long): ProductDetail = http.get("$baseUrl/api/products/$id").check().body()

    /** @return true, wenn eine frühere Meldung aktualisiert wurde (201 = neu, 200 = aktualisiert). */
    suspend fun report(productId: Long, r: ReportRequest): Boolean =
        http.post("$baseUrl/api/products/$productId/reports") { auth(); setBody(r) }.check().status.value == 200

    /** Passwort ändern: alle anderen Geräte werden abgemeldet, dieses bekommt ein neues Token. */
    suspend fun changePassword(current: String, new: String): AuthResponse =
        http.post("$baseUrl/api/me/password") { auth(); setBody(ChangePasswordRequest(current, new)) }.check().body()

    suspend fun logoutEverywhere() { http.post("$baseUrl/api/me/logout-all") { auth() }.check() }

    suspend fun deleteAccount(password: String) { http.delete("$baseUrl/api/me") { auth(); setBody(DeleteAccountRequest(password)) }.check() }

    suspend fun login(email: String, password: String): AuthResponse =
        http.post("$baseUrl/api/auth/login") { contentType(ContentType.Application.Json); setBody(AuthRequest(email, password)) }.check().body()

    suspend fun register(email: String, password: String): AuthResponse =
        http.post("$baseUrl/api/auth/register") { contentType(ContentType.Application.Json); setBody(AuthRequest(email, password)) }.check().body()

    suspend fun profileEmail(): String = http.get("$baseUrl/api/me/profile") { auth() }.check().body<Map<String, String>>()["email"].orEmpty()
    suspend fun settings(): UserSettings = http.get("$baseUrl/api/me/settings") { auth() }.check().body()
    suspend fun saveSettings(s: UserSettings) { http.put("$baseUrl/api/me/settings") { auth(); setBody(s) }.check() }

    suspend fun favorites(): Set<String> = http.get("$baseUrl/api/me/favorites") { auth() }.check().body()
    suspend fun setFavorite(offerId: String, on: Boolean) {
        val url = "$baseUrl/api/me/favorites/$offerId"
        (if (on) http.put(url) { auth() } else http.delete(url) { auth() }).check()
    }

    suspend fun shopping(): List<ShoppingItem> = http.get("$baseUrl/api/me/shopping") { auth() }.check().body()
    suspend fun addShopping(text: String, offerId: String?): ShoppingItem =
        http.post("$baseUrl/api/me/shopping") { auth(); setBody(NewShoppingItem(text, offerId)) }.check().body()
    suspend fun toggleShopping(id: Long) { http.post("$baseUrl/api/me/shopping/$id/toggle") { auth() }.check() }
    suspend fun deleteShopping(id: Long) { http.delete("$baseUrl/api/me/shopping/$id") { auth() }.check() }

    suspend fun authConfig(): AuthConfig = http.get("$baseUrl/api/auth/config").check().body()
    suspend fun mfa(mfaToken: String, code: String): AuthResponse =
        http.post("$baseUrl/api/auth/mfa") { contentType(ContentType.Application.Json); setBody(MfaVerifyRequest(mfaToken, code)) }.check().body()
    suspend fun forgot(email: String, lang: String) { http.post("$baseUrl/api/auth/forgot") { contentType(ContentType.Application.Json); setBody(ForgotPasswordRequest(email, lang)) }.check() }
    suspend fun reset(token: String, password: String) { http.post("$baseUrl/api/auth/reset") { contentType(ContentType.Application.Json); setBody(ResetPasswordRequest(token, password)) }.check() }
    suspend fun twoFactorStatus(): TwoFactorStatus = http.get("$baseUrl/api/me/2fa") { auth() }.check().body()
    suspend fun twoFactorSetup(): TwoFactorSetup = http.post("$baseUrl/api/me/2fa/setup") { auth(); setBody(emptyMap<String, String>()) }.check().body()
    suspend fun twoFactorEnable(code: String): TwoFactorEnabled = http.post("$baseUrl/api/me/2fa/enable") { auth(); setBody(TwoFactorEnableRequest(code)) }.check().body()
    suspend fun twoFactorDisable(password: String, code: String): AuthResponse = http.post("$baseUrl/api/me/2fa/disable") { auth(); setBody(TwoFactorDisableRequest(password, code)) }.check().body()
    suspend fun twoFactorRecovery(password: String, code: String): TwoFactorEnabled = http.post("$baseUrl/api/me/2fa/recovery") { auth(); setBody(TwoFactorRecoveryRequest(password, code)) }.check().body()

    suspend fun createTransfer(items: List<TransferItem>): TransferCreated =
        http.post("$baseUrl/api/transfer") { contentType(ContentType.Application.Json); setBody(TransferRequest(items)) }.check().body()
    suspend fun pickupTransfer(code: String): TransferPayload =
        http.get("$baseUrl/api/transfer/${code.filter { it.isDigit() }}").check().body()
}
