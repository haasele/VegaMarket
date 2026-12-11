package dev.haasele.veganmarket.shared

import kotlinx.serialization.Serializable

@Serializable
enum class Retailer(val label: String) {
    EDEKA("EDEKA"),
    REWE("REWE"),
    KAUFLAND("Kaufland"),
    PENNY("PENNY"),
    LIDL("Lidl"),
    NETTO("Netto"),
    ALDI_NORD("ALDI Nord"),
    ALDI_SUED("ALDI SÜD"),
}

/** Ernährungs-Einstufung eines Angebots. NON_FOOD = kein Lebensmittel (Waschmittel, Tierfutter, ...). */
@Serializable
enum class Diet { VEGAN, VEGETARIAN, ANIMAL, UNKNOWN, NON_FOOD }

/**
 * ALL:         alles, mit Kennzeichnung
 * VEGETARIAN:  nur vegetarisch + vegan
 * VEGAN:       nur vegan (inkl. "wahrscheinlich vegan"); Hinweis, wie viel ausgeblendet wurde
 * VEGAN_ONLY:  nur sicher vegan; Nicht-Veganes verlässt den Server gar nicht erst, keinerlei Hinweis darauf
 */
@Serializable
enum class ViewMode { ALL, VEGETARIAN, VEGAN, VEGAN_ONLY }

/** Rohangebot, wie es ein Provider (Aggregator / Händlerseite) liefert. */
@Serializable
data class RawOffer(
    val id: String,
    val retailer: Retailer,
    val title: String,
    val description: String? = null,
    val brand: String? = null,
    val priceCents: Int? = null,
    val originalPriceCents: Int? = null,
    val unit: String? = null,
    /** ISO-Datum yyyy-MM-dd */
    val validFrom: String,
    val validTo: String,
    val imageUrl: String? = null,
    /** Kategorie des Providers, falls vorhanden (hilft bei Non-Food-Erkennung). */
    val category: String? = null,
    /** Barcode (EAN-13/EAN-8/UPC-A), falls die Quelle ihn liefert: ermöglicht exakte Zuordnung zu Produktdaten. */
    val ean: String? = null,
)

@Serializable
data class Classification(
    val diet: Diet,
    /** 0.0 .. 1.0 */
    val confidence: Double,
    /** Kurze, für Menschen lesbare Begründung. */
    val reason: String,
)

@Serializable
data class Offer(
    val id: String,
    val retailer: Retailer,
    val title: String,
    val description: String? = null,
    val brand: String? = null,
    val priceCents: Int? = null,
    val originalPriceCents: Int? = null,
    val unit: String? = null,
    val validFrom: String,
    val validTo: String,
    val imageUrl: String? = null,
    val category: String? = null,
    val diet: Diet,
    val confidence: Double,
    val reason: String,
    /** Geprüfte EAN (nur wenn gültig). */
    val ean: String? = null,
    /** Zutatenliste aus dem Produktkatalog (nur bei exakter EAN-Zuordnung), sonst null. */
    val ingredients: String? = null,
    /** Als vollständig/verlässlich markiert? Nur dann stützt sie ein "vegan". */
    val ingredientsReliable: Boolean = false,
    /** Name der Datenquelle für Zutaten/Foto, z. B. "Open Food Facts". */
    val dataSource: String? = null,
    /** Eintrag in der Produktdatenbank (Stammdaten, Preis-Historie, Prüfstatus). */
    val productId: Long? = null,
    /** Einstufung (vegan/vegetarisch/tierisch) wurde unabhängig geprüft und mit Quellen belegt. */
    val dietVerified: Boolean = false,
    /** Foto wurde geprüft (zeigt wirklich dieses Produkt). */
    val imageVerified: Boolean = false,
)

/** Prüfstatus eines Datenfeldes in der Produktdatenbank. */
@Serializable
enum class Verification { UNVERIFIED, VERIFIED, DISPUTED, REJECTED }

@Serializable
data class PricePoint(val retailer: Retailer, val priceCents: Int, val originalPriceCents: Int? = null, val unit: String? = null, val validFrom: String, val validTo: String)

@Serializable
data class ProductImageInfo(val url: String, val source: String, val verification: Verification)

@Serializable
data class EvidenceInfo(val url: String, val quote: String, val quoteFound: Boolean)

@Serializable
data class ProductVerificationInfo(val checkedAt: String, val model: String, val summary: String, val evidence: List<EvidenceInfo> = emptyList())

/** Alles, was die Datenbank zu einem Produkt weiß – inkl. Prüfstatus je Feld und Preis-Historie. */
@Serializable
data class ProductDetail(
    val id: Long,
    val ean: String? = null,
    val name: String,
    val brand: String? = null,
    val alternativeNames: List<String> = emptyList(),
    val images: List<ProductImageInfo> = emptyList(),
    val ingredients: String? = null,
    val ingredientsVerification: Verification = Verification.UNVERIFIED,
    val diet: Diet,
    val dietConfidence: Double,
    val dietReason: String,
    val dietVerification: Verification = Verification.UNVERIFIED,
    /** Wer/was die Einstufung bestätigt hat, z. B. "Vegan-Siegel + Zutatenanalyse" oder der Modellname. */
    val dietVerifiedBy: String? = null,
    val verification: ProductVerificationInfo? = null,
    val priceHistory: List<PricePoint> = emptyList(),
)

@Serializable
data class OffersResponse(
    val offers: List<Offer>,
    /** Anzahl ausgeblendeter Angebote; im Modus VEGAN_ONLY immer 0 (bewusst nicht verraten). */
    val hiddenCount: Int,
    val generatedAt: String,
)

@Serializable
data class AuthRequest(val email: String, val password: String)

@Serializable
data class AuthResponse(
    val token: String, val email: String,
    /** Konto hat 2FA: [token] ist leer, mit [mfaToken] und dem Code geht es bei /api/auth/mfa weiter (5 Minuten gültig). */
    val mfaRequired: Boolean = false, val mfaToken: String? = null,
)

@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

/** Konto löschen: zur Sicherheit mit Passwort bestätigen. */
@Serializable
data class DeleteAccountRequest(val password: String)

@Serializable
data class UserSettings(
    val mode: ViewMode = ViewMode.ALL,
    val retailers: Set<Retailer> = emptySet(),
    val showUnclear: Boolean = false,
    /** Willkommens-Tour wurde bereits durchlaufen (damit sie auf weiteren Geräten desselben Kontos nicht erneut erscheint). */
    val onboarded: Boolean = false,
)

@Serializable
data class ShoppingItem(
    val id: Long,
    val text: String,
    val offerId: String? = null,
    val done: Boolean = false,
    /** Aktuelles Angebot zum Eintrag (Foto, Preis, Händler), sofern noch im Prospekt; bei Gästen als lokaler Schnappschuss. */
    val offer: Offer? = null,
)

/** "An mein Handy senden": Gast-Liste kurz auf dem Server ablegen und mit einem 6-stelligen Code auf einem anderen Gerät abholen. */
@Serializable
data class TransferItem(val text: String, val done: Boolean = false)

@Serializable
data class TransferRequest(val items: List<TransferItem>)

@Serializable
data class TransferCreated(val code: String, val expiresInSeconds: Int)

@Serializable
data class TransferPayload(val items: List<TransferItem>)

@Serializable
data class NewShoppingItem(val text: String, val offerId: String? = null)

@Serializable
/** [code] ist ein sprachneutraler Fehlercode (die App übersetzt ihn); [error] ist ein englischer Ersatztext. */
data class ErrorResponse(val error: String, val code: String? = null)


// ---- Zwei-Faktor-Anmeldung (TOTP), Wiederherstellung, Passwort zurücksetzen

@Serializable data class MfaVerifyRequest(val mfaToken: String, val code: String)
@Serializable data class ForgotPasswordRequest(val email: String, val lang: String? = null)
@Serializable data class ResetPasswordRequest(val token: String, val password: String)
/** Admin-Konto: Passwort mit einem Wiederherstellungsschlüssel zurücksetzen (die normale E-Mail-Wiederherstellung gibt es für Admins nicht). */
@Serializable data class AdminRecoverRequest(val email: String, val recoveryCode: String, val password: String)
@Serializable data class AuthConfig(val passwordReset: Boolean)

@Serializable data class TwoFactorStatus(val enabled: Boolean, val recoveryCodesLeft: Int, val required: Boolean)
/** [qr]: Zeilen aus '0'/'1' (ein Modul je Zeichen, ohne Rand) – die Oberfläche zeichnet das Bild selbst. */
@Serializable data class TwoFactorSetup(val secret: String, val otpauthUri: String, val qr: List<String>)
@Serializable data class TwoFactorEnableRequest(val code: String)
/** Wiederherstellungsschlüssel werden nur dieses eine Mal angezeigt. [token] ist die neue, mit 2FA bestätigte Sitzung. */
@Serializable data class TwoFactorEnabled(val recoveryCodes: List<String>, val token: String)
@Serializable data class TwoFactorDisableRequest(val password: String, val code: String)
@Serializable data class TwoFactorRecoveryRequest(val password: String, val code: String)
