package dev.haasele.veganmarket.shared

import kotlinx.serialization.Serializable

@Serializable
data class AdminProductSummary(
    val id: Long, val ean: String? = null, val name: String, val brand: String? = null,
    val diet: Diet, val dietVerification: Verification, val archived: Boolean,
    val openReports: Int, val imageUrl: String? = null,
)

@Serializable
data class AdminProductList(val items: List<AdminProductSummary>, val total: Int, val page: Int, val pageSize: Int)

@Serializable data class AdminImage(val id: Long, val url: String, val source: String, val verification: Verification, val primary: Boolean)
@Serializable data class AdminName(val normName: String, val rawName: String, val source: String)
@Serializable data class AdminPrice(val id: Long, val retailer: Retailer, val priceCents: Int, val originalPriceCents: Int? = null, val unit: String? = null, val validFrom: String, val validTo: String, val locked: Boolean = false)
@Serializable data class AdminRun(val at: String, val model: String, val status: String, val summary: String? = null)

/** Alles zu einem Produkt für die Bearbeitung im Admin-Panel. */
@Serializable
data class AdminProductDetail(
    val id: Long, val ean: String? = null, val name: String, val brand: String? = null, val category: String? = null,
    val archived: Boolean,
    val diet: Diet, val dietConfidence: Double, val dietReason: String, val dietVerification: Verification, val dietVerifiedBy: String? = null,
    val ingredients: String? = null, val ingredientsSource: String? = null, val ingredientsVerification: Verification,
    val images: List<AdminImage>, val names: List<AdminName>, val prices: List<AdminPrice>,
    val runs: List<AdminRun>, val evidence: List<EvidenceInfo> = emptyList(), val verificationSummary: String? = null,
    val reports: List<ReportInfo> = emptyList(),
    /** Weitere EANs, die nach einem Zusammenführen ebenfalls zu diesem Produkt gehören. */
    val otherEans: List<String> = emptyList(),
)

/** Felder, die der Admin ändern darf; null = unverändert. Leerer String bei brand/category/ingredients = löschen. */
@Serializable
data class ProductEdit(
    val name: String? = null, val brand: String? = null, val ean: String? = null, val category: String? = null,
    val diet: Diet? = null, val dietReason: String? = null, val ingredients: String? = null,
)

@Serializable
data class NewProduct(
    val name: String, val brand: String? = null, val ean: String? = null, val category: String? = null,
    val diet: Diet = Diet.UNKNOWN, val ingredients: String? = null, val imageUrl: String? = null,
)

@Serializable data class NewImage(val url: String, val primary: Boolean = false, val verification: Verification = Verification.VERIFIED)
/** Dieses Produkt (Duplikat) in [targetId] zusammenführen: alle Daten wandern ins Ziel, dieses Produkt verschwindet. */
@Serializable data class MergeRequest(val targetId: Long)
@Serializable data class NewName(val name: String)
@Serializable data class PriceEdit(val priceCents: Int? = null, val originalPriceCents: Int? = null, val unit: String? = null, val validFrom: String? = null, val validTo: String? = null)
@Serializable data class NewPrice(val retailer: Retailer, val priceCents: Int, val originalPriceCents: Int? = null, val unit: String? = null, val validFrom: String, val validTo: String)

/** Manuelle Prüfung: field = "diet" | "ingredients"; Bilder werden einzeln über die Bild-Route geprüft. */
@Serializable data class SetVerification(val field: String, val status: Verification)
@Serializable data class ImageVerification(val status: Verification)
@Serializable data class ResolveReports(val status: ReportStatus, val note: String? = null)

@Serializable data class AdminMe(val email: String, val aiAvailable: Boolean, val reportThreshold: Int)
@Serializable data class AuditEntry(val at: String, val admin: String, val action: String, val productId: Long? = null, val details: String? = null)
