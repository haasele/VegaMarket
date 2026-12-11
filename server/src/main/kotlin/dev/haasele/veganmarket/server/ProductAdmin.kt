package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.exceptions.ExposedSQLException
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greaterEq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.SqlExpressionBuilder.like
import org.jetbrains.exposed.sql.SqlExpressionBuilder.neq
import org.jetbrains.exposed.sql.transactions.transaction
import java.time.Instant
import java.time.LocalDate

/** Nutzer-Meldungen zu Produkten. */
object ProductReports : Table("product_report") {
    val id = long("id").autoIncrement()
    val productId = long("product_id").references(ProductTable.id)
    val userId = long("user_id")
    val reporter = varchar("reporter", 120)
    val type = varchar("type", 24)
    val suggestedDiet = varchar("suggested_diet", 16).nullable()
    val suggestedPriceCents = integer("suggested_price_cents").nullable()
    val text = text("text").nullable()
    val status = varchar("status", 12).default(ReportStatus.OPEN.name)
    val createdAt = varchar("created_at", 40)
    val resolvedAt = varchar("resolved_at", 40).nullable()
    val resolutionNote = text("resolution_note").nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Protokoll aller Admin-Änderungen. */
object AdminAuditLog : Table("admin_audit") {
    val id = long("id").autoIncrement()
    val at = varchar("at", 40)
    val admin = varchar("admin", 254)
    val action = varchar("action", 48)
    val productId = long("product_id").nullable()
    val details = text("details").nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Fehler mit Code und HTTP-Status, den die Routen in eine Antwort übersetzen. */
class AdminException(val code: String, val status: Int = 400) : Exception(code)

sealed interface ReportResult {
    data object Created : ReportResult
    data object Updated : ReportResult
    data object NotFound : ReportResult
    data object RateLimited : ReportResult
    data class Invalid(val code: String) : ReportResult
}

/**
 * Produkte verwalten (Admin) und Nutzer-Meldungen sammeln. Eine Meldung zählt je Person nur einmal pro Typ; ein Produkt
 * landet in der Admin-Warteschlange, sobald [reportThreshold] verschiedene Personen offene Meldungen abgegeben haben.
 */
class ProductAdmin(private val store: ProductStore, val reportThreshold: Int = ReportRules.DEFAULT_THRESHOLD, private val objects: ObjectStore? = null) {
    private fun now() = Instant.now().toString()
    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        const val MAX_REPORTS_PER_DAY = 30
        fun maskEmail(e: String): String {
            val at = e.indexOf('@'); if (at <= 0) return "***"
            return e.take(1) + "***" + e.substring(at)
        }
        private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
        const val MAX_UPLOAD_BYTES = 3 * 1024 * 1024
        private val MEDIA = Regex("/media/[0-9a-f]{64}")
        private fun checkHttps(url: String): String {
            val u = url.trim()
            // Entweder eine https-Adresse oder ein bereits hochgeladenes Bild dieses Servers
            if (MEDIA.matches(u)) { if (UploadedImages.selectAll().where { UploadedImages.hash eq u.removePrefix("/media/") }.empty()) throw AdminException("invalid_image_url"); return u }
            if (!u.startsWith("https://") || u.length > 1000 || u.any { it.isWhitespace() }) throw AdminException("invalid_image_url")
            return u
        }

        /** Erkennt das Bildformat an den ersten Bytes (nie dem vom Client gemeldeten Typ trauen). Kein SVG: könnte Skripte enthalten. */
        fun sniffImageType(b: ByteArray): String? {
            fun at(i: Int, vararg v: Int) = b.size > i + v.size && v.indices.all { (b[i + it].toInt() and 0xFF) == v[it] }
            return when {
                at(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> "image/png"
                at(0, 0xFF, 0xD8, 0xFF) -> "image/jpeg"
                at(0, 0x47, 0x49, 0x46, 0x38) -> "image/gif"
                at(0, 0x52, 0x49, 0x46, 0x46) && at(8, 0x57, 0x45, 0x42, 0x50) -> "image/webp"
                else -> null
            }
        }
        private fun checkDate(d: String): String {
            if (!DATE.matches(d)) throw AdminException("invalid_date")
            runCatching { LocalDate.parse(d) }.getOrElse { throw AdminException("invalid_date") }
            return d
        }
        private fun checkCents(c: Int): Int { if (c !in 1..1_000_000) throw AdminException("invalid_price"); return c }
    }

    // ------------------------------------------------------------------ Meldungen

    fun submitReport(userId: Long, userEmail: String, productId: Long, req: ReportRequest): ReportResult = transaction {
        ReportRules.validate(req)?.let { return@transaction ReportResult.Invalid(it) }
        val p = ProductTable.selectAll().where { ProductTable.id eq productId }.singleOrNull()
        if (p == null || p[ProductTable.archived]) return@transaction ReportResult.NotFound
        val since = Instant.now().minusSeconds(86400).toString()
        val recent = ProductReports.selectAll().where { (ProductReports.userId eq userId) and (ProductReports.createdAt greaterEq since) }.count()
        if (recent >= MAX_REPORTS_PER_DAY) return@transaction ReportResult.RateLimited
        val text = req.text?.trim()?.takeIf { it.isNotEmpty() }
        val existing = ProductReports.selectAll().where {
            (ProductReports.productId eq productId) and (ProductReports.userId eq userId) and
                (ProductReports.type eq req.type.name) and (ProductReports.status eq ReportStatus.OPEN.name)
        }.firstOrNull()
        if (existing != null) { // dieselbe Person meldet denselben Typ erneut: aktualisieren, nicht mehrfach zählen
            ProductReports.update({ ProductReports.id eq existing[ProductReports.id] }) {
                it[suggestedDiet] = req.suggestedDiet?.name; it[suggestedPriceCents] = req.suggestedPriceCents; it[ProductReports.text] = text; it[createdAt] = now()
            }
            ReportResult.Updated
        } else {
            ProductReports.insert {
                it[ProductReports.productId] = productId; it[ProductReports.userId] = userId; it[reporter] = maskEmail(userEmail)
                it[type] = req.type.name; it[suggestedDiet] = req.suggestedDiet?.name; it[suggestedPriceCents] = req.suggestedPriceCents
                it[ProductReports.text] = text; it[createdAt] = now()
            }
            ReportResult.Created
        }
    }

    private fun toInfo(r: ResultRow) = ReportInfo(
        r[ProductReports.id], r[ProductReports.productId], r[ProductReports.reporter], ReportType.valueOf(r[ProductReports.type]),
        r[ProductReports.suggestedDiet]?.let { Diet.valueOf(it) }, r[ProductReports.suggestedPriceCents], r[ProductReports.text],
        ReportStatus.valueOf(r[ProductReports.status]), r[ProductReports.createdAt],
    )

    fun openReports(productId: Long): List<ReportInfo> = transaction {
        ProductReports.selectAll().where { (ProductReports.productId eq productId) and (ProductReports.status eq ReportStatus.OPEN.name) }
            .orderBy(ProductReports.createdAt to SortOrder.DESC).map(::toInfo)
    }

    private fun openCount(productId: Long): Int = ProductReports.selectAll()
        .where { (ProductReports.productId eq productId) and (ProductReports.status eq ReportStatus.OPEN.name) }
        .map { it[ProductReports.userId] }.distinct().size

    /** Admin-Warteschlange: Produkte mit offenen Meldungen; ohne [includeBelowThreshold] nur ab der Schwelle. */
    fun reportedProducts(includeBelowThreshold: Boolean = false): List<ReportedProduct> = transaction {
        val open = ProductReports.selectAll().where { ProductReports.status eq ReportStatus.OPEN.name }.toList().groupBy { it[ProductReports.productId] }
        open.mapNotNull { (pid, rows) ->
            val users = rows.map { it[ProductReports.userId] }.distinct().size
            val reached = users >= reportThreshold
            if (!reached && !includeBelowThreshold) return@mapNotNull null
            val p = ProductTable.selectAll().where { ProductTable.id eq pid }.singleOrNull() ?: return@mapNotNull null
            ReportedProduct(
                pid, p[ProductTable.name], p[ProductTable.brand], p[ProductTable.ean], imageOf(pid),
                Diet.valueOf(p[ProductTable.diet]), latestPrice(pid), users,
                rows.groupingBy { ReportType.valueOf(it[ProductReports.type]) }.eachCount(), reached,
                rows.sortedByDescending { it[ProductReports.createdAt] }.map(::toInfo),
            )
        }.sortedWith(compareByDescending<ReportedProduct> { it.thresholdReached }.thenByDescending { it.distinctUsers })
    }

    /** Alle offenen Meldungen eines Produkts abschließen (erledigt oder abgelehnt); danach zählen neue Meldungen von vorn. */
    fun resolveReports(productId: Long, status: ReportStatus, note: String?): Int = transaction {
        require(status != ReportStatus.OPEN)
        ProductReports.update({ (ProductReports.productId eq productId) and (ProductReports.status eq ReportStatus.OPEN.name) }) {
            it[ProductReports.status] = status.name; it[resolvedAt] = now(); it[resolutionNote] = note?.take(500)
        }
    }

    // ------------------------------------------------------------------ Produkte

    /** Ist die EAN schon vergeben (Haupt-EAN oder weitere EAN eines anderen Produkts)? */
    private fun eanTaken(ean: String, exceptProduct: Long?): Boolean =
        ProductTable.selectAll().where { ProductTable.ean eq ean }.any { it[ProductTable.id] != exceptProduct } ||
            ProductEans.selectAll().where { ProductEans.ean eq ean }.any { it[ProductEans.productId] != exceptProduct }

    private fun imageOf(pid: Long): String? {
        val imgs = ProductImages.selectAll().where { (ProductImages.productId eq pid) and (ProductImages.verification neq Verification.REJECTED.name) }.toList()
        return (imgs.firstOrNull { it[ProductImages.primary] } ?: imgs.firstOrNull { it[ProductImages.verification] == Verification.VERIFIED.name } ?: imgs.firstOrNull())?.let { it[ProductImages.mirrorUrl] ?: it[ProductImages.url] }
    }

    private fun latestPrice(pid: Long): Int? = ProductPrices.selectAll().where { ProductPrices.productId eq pid }
        .orderBy(ProductPrices.validFrom to SortOrder.DESC, ProductPrices.id to SortOrder.DESC).limit(1).firstOrNull()?.get(ProductPrices.priceCents)

    /** filter: ALL | UNVERIFIED | DISPUTED | ARCHIVED | REPORTED (offene Meldungen) */
    fun list(q: String?, filter: String, page: Int, pageSize: Int = 50): AdminProductList = transaction {
        val term = q?.trim()?.lowercase().orEmpty()
        var rows = ProductTable.selectAll().orderBy(ProductTable.updatedAt to SortOrder.DESC).toList()
        if (term.isNotEmpty()) rows = rows.filter {
            term in it[ProductTable.name].lowercase() || term in (it[ProductTable.brand] ?: "").lowercase() || term in (it[ProductTable.ean] ?: "")
        }
        val reported = ProductReports.selectAll().where { ProductReports.status eq ReportStatus.OPEN.name }.map { it[ProductReports.productId] }.toSet()
        rows = when (filter.uppercase()) {
            "UNVERIFIED" -> rows.filter { it[ProductTable.dietVerification] == Verification.UNVERIFIED.name && !it[ProductTable.archived] }
            "DISPUTED" -> rows.filter { it[ProductTable.dietVerification] == Verification.DISPUTED.name }
            "ARCHIVED" -> rows.filter { it[ProductTable.archived] }
            "REPORTED" -> rows.filter { it[ProductTable.id] in reported }
            else -> rows
        }
        val items = rows.drop(page * pageSize).take(pageSize).map {
            val pid = it[ProductTable.id]
            AdminProductSummary(pid, it[ProductTable.ean], it[ProductTable.name], it[ProductTable.brand], Diet.valueOf(it[ProductTable.diet]),
                Verification.valueOf(it[ProductTable.dietVerification]), it[ProductTable.archived], openCount(pid), imageOf(pid))
        }
        AdminProductList(items, rows.size, page, pageSize)
    }

    fun detail(id: Long, lang: Lang = Lang.EN): AdminProductDetail? = transaction {
        val r = ProductTable.selectAll().where { ProductTable.id eq id }.singleOrNull() ?: return@transaction null
        AdminProductDetail(
            id, r[ProductTable.ean], r[ProductTable.name], r[ProductTable.brand], r[ProductTable.category], r[ProductTable.archived],
            Diet.valueOf(r[ProductTable.diet]), r[ProductTable.dietConfidence], Reasons.render(r[ProductTable.dietReason], lang),
            Verification.valueOf(r[ProductTable.dietVerification]), r[ProductTable.dietVerifiedBy]?.let { Reasons.render(it, lang) },
            r[ProductTable.ingredients], r[ProductTable.ingredientsSource], Verification.valueOf(r[ProductTable.ingredientsVerification]),
            images = ProductImages.selectAll().where { ProductImages.productId eq id }.orderBy(ProductImages.id to SortOrder.ASC)
                .map { AdminImage(it[ProductImages.id], it[ProductImages.mirrorUrl] ?: it[ProductImages.url], it[ProductImages.origin], Verification.valueOf(it[ProductImages.verification]), it[ProductImages.primary]) },
            names = ProductNames.selectAll().where { ProductNames.productId eq id }.map { AdminName(it[ProductNames.normName], it[ProductNames.rawName], it[ProductNames.origin]) },
            prices = ProductPrices.selectAll().where { ProductPrices.productId eq id }.orderBy(ProductPrices.validFrom to SortOrder.DESC, ProductPrices.id to SortOrder.DESC)
                .map { AdminPrice(it[ProductPrices.id], Retailer.valueOf(it[ProductPrices.retailer]), it[ProductPrices.priceCents], it[ProductPrices.originalPriceCents], it[ProductPrices.unit], it[ProductPrices.validFrom], it[ProductPrices.validTo], it[ProductPrices.locked]) },
            runs = VerificationRuns.selectAll().where { VerificationRuns.productId eq id }.orderBy(VerificationRuns.id to SortOrder.DESC).limit(10)
                .map { AdminRun(it[VerificationRuns.startedAt], it[VerificationRuns.model], it[VerificationRuns.status], it[VerificationRuns.summary]) },
            evidence = r[ProductTable.verificationEvidence]?.let { runCatching { json.decodeFromString<List<EvidenceInfo>>(it) }.getOrNull() }.orEmpty(),
            verificationSummary = r[ProductTable.verificationSummary],
            reports = openReports(id),
            otherEans = ProductEans.selectAll().where { ProductEans.productId eq id }.map { it[ProductEans.ean] },
        )
    }

    fun create(n: NewProduct): Long = transaction {
        val name = n.name.trim().also { if (it.isEmpty() || it.length > 255) throw AdminException("invalid_name") }
        val ean = n.ean?.trim()?.takeIf { it.isNotEmpty() }?.let { Ean.normalize(it) ?: throw AdminException("invalid_ean") }
        if (ean != null && eanTaken(ean, null)) throw AdminException("ean_taken", 409)
        val pid = ProductTable.insert {
            it[ProductTable.ean] = ean; it[ProductTable.name] = name; it[nameLocked] = true; it[brand] = n.brand?.trim()?.takeIf { b -> b.isNotEmpty() }
            it[category] = n.category?.trim()?.takeIf { c -> c.isNotEmpty() }
            it[diet] = n.diet.name; it[dietConfidence] = if (n.diet == Diet.UNKNOWN) 0.5 else 0.99; it[dietReason] = Reasons.key("admin_set")
            if (n.diet != Diet.UNKNOWN) { it[dietVerification] = Verification.VERIFIED.name; it[dietVerifiedBy] = Reasons.key("by_admin") }
            it[ingredients] = n.ingredients?.trim()?.takeIf { t -> t.isNotEmpty() }
            if (n.ingredients?.isNotBlank() == true) { it[ingredientsSource] = "admin"; it[ingredientsVerification] = Verification.VERIFIED.name }
            it[createdAt] = now(); it[updatedAt] = now()
        }[ProductTable.id]
        ProductNames.insertIgnore { it[productId] = pid; it[normName] = ProductStore.norm(listOfNotNull(n.brand, name).joinToString(" ")); it[rawName] = name; it[origin] = "admin" }
        n.imageUrl?.takeIf { it.isNotBlank() }?.let { addImageTx(pid, it, primary = true, Verification.VERIFIED) }
        pid
    }

    fun update(id: Long, e: ProductEdit): Unit = transaction {
        val row = ProductTable.selectAll().where { ProductTable.id eq id }.singleOrNull() ?: throw AdminException("not_found", 404)
        e.name?.let { n ->
            val name = n.trim().also { if (it.isEmpty() || it.length > 255) throw AdminException("invalid_name") }
            ProductTable.update({ ProductTable.id eq id }) { it[ProductTable.name] = name; it[nameLocked] = true; it[updatedAt] = now() }
            // alter und neuer Name bleiben als Schreibweisen erhalten, damit Prospekte weiter zugeordnet werden
            ProductNames.insertIgnore { it[productId] = id; it[normName] = ProductStore.norm(listOfNotNull(row[ProductTable.brand], name).joinToString(" ")); it[rawName] = name; it[origin] = "admin" }
        }
        e.brand?.let { b -> ProductTable.update({ ProductTable.id eq id }) { it[brand] = b.trim().takeIf { x -> x.isNotEmpty() } } }
        e.category?.let { c -> ProductTable.update({ ProductTable.id eq id }) { it[category] = c.trim().takeIf { x -> x.isNotEmpty() } } }
        e.ean?.let { raw ->
            val ean = raw.trim().takeIf { it.isNotEmpty() }?.let { Ean.normalize(it) ?: throw AdminException("invalid_ean") }
            if (ean != null && eanTaken(ean, id)) throw AdminException("ean_taken", 409)
            ProductTable.update({ ProductTable.id eq id }) { it[ProductTable.ean] = ean }
        }
        e.diet?.let { d ->
            // Entscheidung des Admins ist maßgeblich: geprüft, und spätere Prospekt-Importe überschreiben sie nicht
            ProductTable.update({ ProductTable.id eq id }) {
                it[diet] = d.name; it[dietConfidence] = 0.99
                it[dietReason] = e.dietReason?.trim()?.takeIf { r -> r.isNotEmpty() }?.take(500) ?: Reasons.key("admin_set")
                it[dietVerification] = Verification.VERIFIED.name; it[dietVerifiedBy] = Reasons.key("by_admin"); it[updatedAt] = now()
            }
        }
        e.ingredients?.let { t ->
            val text = t.trim().takeIf { it.isNotEmpty() }
            ProductTable.update({ ProductTable.id eq id }) {
                it[ingredients] = text; it[ingredientsSource] = if (text == null) null else "admin"
                it[ingredientsVerification] = if (text == null) Verification.UNVERIFIED.name else Verification.VERIFIED.name; it[updatedAt] = now()
            }
        }
        ProductTable.update({ ProductTable.id eq id }) { it[updatedAt] = now() }
        Unit
    }

    fun setArchived(id: Long, archived: Boolean) = transaction {
        if (ProductTable.update({ ProductTable.id eq id }) { it[ProductTable.archived] = archived; it[updatedAt] = now() } == 0) throw AdminException("not_found", 404)
    }

    /** Endgültig löschen. EAN und alle Schreibweisen werden gesperrt, damit der nächste Prospekt das Produkt nicht neu anlegt. */
    fun delete(id: Long) = transaction {
        val row = ProductTable.selectAll().where { ProductTable.id eq id }.singleOrNull() ?: throw AdminException("not_found", 404)
        val keys = buildList {
            row[ProductTable.ean]?.let { add("ean:$it") }
            ProductEans.selectAll().where { ProductEans.productId eq id }.forEach { add("ean:${it[ProductEans.ean]}") }
            ProductNames.selectAll().where { ProductNames.productId eq id }.forEach { add("name:${it[ProductNames.normName]}") }
        }
        keys.forEach { k -> ProductTombstones.insertIgnore { it[key] = k; it[deletedAt] = now() } }
        ProductEans.deleteWhere { productId eq id }
        ProductReports.deleteWhere { productId eq id }
        VerificationRuns.deleteWhere { productId eq id }
        ProductPrices.deleteWhere { productId eq id }
        ProductImages.deleteWhere { productId eq id }
        ProductNames.deleteWhere { productId eq id }
        ProductTable.deleteWhere { ProductTable.id eq id }
        Unit
    }

    // ------------------------------------------------------------------ Duplikate zusammenführen

    private fun dietRank(d: Diet) = when (d) { Diet.VEGAN -> 0; Diet.VEGETARIAN -> 1; Diet.ANIMAL -> 2; else -> 3 } // unklar = am strengsten (sicher)

    /**
     * Führt [sourceId] (das Duplikat) in [targetId] zusammen und löscht das Duplikat. Das Ziel behält seine Daten; Lücken werden aus dem
     * Duplikat gefüllt. Namen, Bilder, Preise, Meldungen, Prüfläufe und EANs wandern ins Ziel, sodass künftige Prospekt-Angebote des
     * Duplikats (Name oder EAN) beim Ziel landen und kein neues Duplikat entsteht. Bei Einstufung/Zutaten gilt: Geprüftes schlägt
     * Ungeprüftes; bei Widerspruch ohne Prüfung gewinnt die strengere Einstufung und das Ergebnis gilt als strittig.
     */
    fun merge(sourceId: Long, targetId: Long): Unit = transaction {
        if (sourceId == targetId) throw AdminException("merge_same")
        val s = ProductTable.selectAll().where { ProductTable.id eq sourceId }.singleOrNull() ?: throw AdminException("not_found", 404)
        val t = ProductTable.selectAll().where { ProductTable.id eq targetId }.singleOrNull() ?: throw AdminException("not_found", 404)

        // EANs: die des Duplikats freigeben (eindeutiger Index), dann beim Ziel eintragen
        val sEan = s[ProductTable.ean]; val tEan = t[ProductTable.ean]
        if (sEan != null) {
            ProductTable.update({ ProductTable.id eq sourceId }) { it[ean] = null }
            if (tEan == null) ProductTable.update({ ProductTable.id eq targetId }) { it[ean] = sEan }
            else if (tEan != sEan) ProductEans.insertIgnore { it[ean] = sEan; it[productId] = targetId }
        }
        ProductEans.update({ ProductEans.productId eq sourceId }) { it[productId] = targetId }

        // Namen und Schreibweisen
        ProductNames.selectAll().where { ProductNames.productId eq sourceId }.toList().forEach { n ->
            ProductNames.insertIgnore { it[productId] = targetId; it[normName] = n[ProductNames.normName]; it[rawName] = n[ProductNames.rawName]; it[origin] = n[ProductNames.origin] }
        }
        ProductNames.insertIgnore {
            it[productId] = targetId; it[normName] = ProductStore.norm(listOfNotNull(s[ProductTable.brand], s[ProductTable.name]).joinToString(" "))
            it[rawName] = s[ProductTable.name]; it[origin] = "merge"
        }
        ProductNames.deleteWhere { productId eq sourceId }

        // Bilder: gleiche URL -> Ziel gewinnt (außer das Ziel ist noch ungeprüft); sonst verschieben
        val tHasPrimary = ProductImages.selectAll().where { (ProductImages.productId eq targetId) and ProductImages.primary }.any()
        ProductImages.selectAll().where { ProductImages.productId eq sourceId }.toList().forEach { img ->
            val same = ProductImages.selectAll().where { (ProductImages.productId eq targetId) and (ProductImages.url eq img[ProductImages.url]) }.firstOrNull()
            if (same != null) {
                if (same[ProductImages.verification] == Verification.UNVERIFIED.name && img[ProductImages.verification] != Verification.UNVERIFIED.name)
                    ProductImages.update({ ProductImages.id eq same[ProductImages.id] }) { it[verification] = img[ProductImages.verification] }
                ProductImages.deleteWhere { id eq img[ProductImages.id] }
            } else ProductImages.update({ ProductImages.id eq img[ProductImages.id] }) {
                it[productId] = targetId; if (tHasPrimary) it[primary] = false
            }
        }

        // Preise: identische Zeilen zusammenlegen; ein gesperrter (korrigierter) Preis des Ziels hat Vorrang
        ProductPrices.selectAll().where { ProductPrices.productId eq sourceId }.toList().forEach { p ->
            val ofTarget = ProductPrices.selectAll().where { (ProductPrices.productId eq targetId) and (ProductPrices.retailer eq p[ProductPrices.retailer]) and (ProductPrices.validFrom eq p[ProductPrices.validFrom]) }.toList()
            val identical = ofTarget.firstOrNull { it[ProductPrices.priceCents] == p[ProductPrices.priceCents] }
            when {
                identical != null -> { if (p[ProductPrices.locked]) ProductPrices.update({ ProductPrices.id eq identical[ProductPrices.id] }) { it[locked] = true }; ProductPrices.deleteWhere { id eq p[ProductPrices.id] } }
                ofTarget.any { it[ProductPrices.locked] } -> ProductPrices.deleteWhere { id eq p[ProductPrices.id] }
                else -> ProductPrices.update({ ProductPrices.id eq p[ProductPrices.id] }) { it[productId] = targetId }
            }
        }

        // Meldungen: dieselbe Person + derselbe Typ bleibt eine Meldung
        ProductReports.selectAll().where { ProductReports.productId eq sourceId }.toList().forEach { r ->
            val dup = r[ProductReports.status] == ReportStatus.OPEN.name && !ProductReports.selectAll().where {
                (ProductReports.productId eq targetId) and (ProductReports.userId eq r[ProductReports.userId]) and
                    (ProductReports.type eq r[ProductReports.type]) and (ProductReports.status eq ReportStatus.OPEN.name)
            }.empty()
            if (dup) ProductReports.deleteWhere { id eq r[ProductReports.id] } else ProductReports.update({ ProductReports.id eq r[ProductReports.id] }) { it[productId] = targetId }
        }
        VerificationRuns.update({ VerificationRuns.productId eq sourceId }) { it[productId] = targetId }

        // Felder: Ziel behält seine Werte, Lücken füllen
        if (t[ProductTable.brand] == null && s[ProductTable.brand] != null) ProductTable.update({ ProductTable.id eq targetId }) { it[brand] = s[ProductTable.brand] }
        if (t[ProductTable.category] == null && s[ProductTable.category] != null) ProductTable.update({ ProductTable.id eq targetId }) { it[category] = s[ProductTable.category] }
        if (t[ProductTable.verificationSummary] == null && s[ProductTable.verificationSummary] != null) ProductTable.update({ ProductTable.id eq targetId }) {
            it[verificationSummary] = s[ProductTable.verificationSummary]; it[verificationEvidence] = s[ProductTable.verificationEvidence]
            it[verificationModel] = s[ProductTable.verificationModel]; it[lastVerifiedAt] = s[ProductTable.lastVerifiedAt]
        }

        // Einstufung: Geprüftes schlägt Ungeprüftes; sonst gewinnt bei Widerspruch die strengere und das Ergebnis gilt als strittig
        val tv = Verification.valueOf(t[ProductTable.dietVerification]); val sv = Verification.valueOf(s[ProductTable.dietVerification])
        val tDiet = Diet.valueOf(t[ProductTable.diet]); val sDiet = Diet.valueOf(s[ProductTable.diet])
        val takeSource = tv != Verification.VERIFIED && (sv == Verification.VERIFIED || (sDiet != tDiet && dietRank(sDiet) > dietRank(tDiet)))
        if (takeSource) ProductTable.update({ ProductTable.id eq targetId }) {
            it[diet] = sDiet.name; it[dietConfidence] = s[ProductTable.dietConfidence]; it[dietReason] = s[ProductTable.dietReason]
            it[dietVerification] = if (sv == Verification.VERIFIED) sv.name else if (sDiet != tDiet) Verification.DISPUTED.name else sv.name
            it[dietVerifiedBy] = s[ProductTable.dietVerifiedBy]
        } else if (tv != Verification.VERIFIED && sv != Verification.VERIFIED && sDiet != tDiet) {
            ProductTable.update({ ProductTable.id eq targetId }) { it[dietVerification] = Verification.DISPUTED.name }
        }

        // Zutaten: Geprüftes schlägt Ungeprüftes; sonst Lücken füllen
        val tIngV = Verification.valueOf(t[ProductTable.ingredientsVerification]); val sIngV = Verification.valueOf(s[ProductTable.ingredientsVerification])
        if (s[ProductTable.ingredients] != null && tIngV != Verification.VERIFIED && (sIngV == Verification.VERIFIED || t[ProductTable.ingredients] == null))
            ProductTable.update({ ProductTable.id eq targetId }) {
                it[ingredients] = s[ProductTable.ingredients]; it[ingredientsSource] = s[ProductTable.ingredientsSource]; it[ingredientsVerification] = sIngV.name
            }

        ProductTable.update({ ProductTable.id eq targetId }) { it[updatedAt] = now() }
        ProductTable.deleteWhere { ProductTable.id eq sourceId } // alles Abhängige wurde verschoben oder entfernt
        Unit
    }

    /** Mögliche Duplikate zu einem Produkt (ähnlicher Name und/oder gleiche Marke). Produkte mit unterschiedlicher EAN gelten als verschiedene Artikel. */
    fun duplicateCandidates(id: Long): List<AdminProductSummary> = transaction {
        val me = ProductTable.selectAll().where { ProductTable.id eq id }.singleOrNull() ?: throw AdminException("not_found", 404)
        fun tokens(name: String) = ProductStore.norm(name).split(' ').filter { it.length >= 2 }.toSet()
        val mine = tokens(me[ProductTable.name]); val myBrand = ProductStore.norm(me[ProductTable.brand].orEmpty())
        val myEans = setOfNotNull(me[ProductTable.ean]) + ProductEans.selectAll().where { ProductEans.productId eq id }.map { it[ProductEans.ean] }
        if (mine.isEmpty()) return@transaction emptyList()
        ProductTable.selectAll().where { ProductTable.id neq id }.mapNotNull { o ->
            val theirEans = setOfNotNull(o[ProductTable.ean]) + ProductEans.selectAll().where { ProductEans.productId eq o[ProductTable.id] }.map { it[ProductEans.ean] }
            if (myEans.isNotEmpty() && theirEans.isNotEmpty() && myEans.intersect(theirEans).isEmpty()) return@mapNotNull null
            val theirs = tokens(o[ProductTable.name]); if (theirs.isEmpty()) return@mapNotNull null
            val inter = mine.intersect(theirs).size.toDouble()
            val jaccard = inter / (mine.size + theirs.size - inter)
            val contained = mine.all { it in theirs } || theirs.all { it in mine }
            val sameBrand = myBrand.isNotEmpty() && myBrand == ProductStore.norm(o[ProductTable.brand].orEmpty())
            val score = jaccard + (if (contained) 0.3 else 0.0) + (if (sameBrand) 0.3 else 0.0)
            val eanMatch = myEans.isNotEmpty() && myEans.intersect(theirEans).isNotEmpty()
            if (score >= 0.6 || eanMatch) score + (if (eanMatch) 5.0 else 0.0) to o else null
        }.sortedByDescending { it.first }.take(10).map { (_, o) ->
            val pid = o[ProductTable.id]
            AdminProductSummary(pid, o[ProductTable.ean], o[ProductTable.name], o[ProductTable.brand], Diet.valueOf(o[ProductTable.diet]),
                Verification.valueOf(o[ProductTable.dietVerification]), o[ProductTable.archived], openCount(pid), imageOf(pid))
        }
    }

    // ------------------------------------------------------------------ manuelle Prüfung

    fun setVerification(id: Long, field: String, status: Verification) = transaction {
        val n = when (field) {
            "diet" -> ProductTable.update({ ProductTable.id eq id }) {
                it[dietVerification] = status.name; it[dietVerifiedBy] = if (status == Verification.VERIFIED) Reasons.key("by_admin") else null; it[updatedAt] = now()
            }
            "ingredients" -> ProductTable.update({ ProductTable.id eq id }) { it[ingredientsVerification] = status.name; it[updatedAt] = now() }
            else -> throw AdminException("invalid_field")
        }
        if (n == 0) throw AdminException("not_found", 404)
    }

    // ------------------------------------------------------------------ Bilder

    private fun addImageTx(pid: Long, url: String, primary: Boolean, v: Verification, mirrorUrl: String? = null) {
        val u = checkHttps(url)
        val ex = ProductImages.selectAll().where { (ProductImages.productId eq pid) and (ProductImages.url eq u) }.firstOrNull()
        val imgId = if (ex != null) {
            ProductImages.update({ ProductImages.id eq ex[ProductImages.id] }) { it[verification] = v.name; if (mirrorUrl != null) it[ProductImages.mirrorUrl] = mirrorUrl }; ex[ProductImages.id]
        } else ProductImages.insert { it[productId] = pid; it[ProductImages.url] = u; it[origin] = "admin"; it[verification] = v.name; it[ProductImages.mirrorUrl] = mirrorUrl }[ProductImages.id]
        if (primary) {
            ProductImages.update({ ProductImages.productId eq pid }) { it[ProductImages.primary] = false }
            ProductImages.update({ ProductImages.id eq imgId }) { it[ProductImages.primary] = true }
        }
    }

    /** Eigenes Bild hochladen: Bytes prüfen, speichern (inhaltsadressiert) und als verifiziertes Produktbild anlegen. */
    suspend fun uploadImage(pid: Long, bytes: ByteArray, primary: Boolean): String {
        if (transaction { ProductTable.selectAll().where { ProductTable.id eq pid }.empty() }) throw AdminException("not_found", 404)
        if (bytes.size > MAX_UPLOAD_BYTES) throw AdminException("image_too_large", 413)
        val type = sniffImageType(bytes) ?: throw AdminException("invalid_image")
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val url = if (objects != null) {
            // Zentraler Bildspeicher: Nutzer laden das Bild direkt von dort
            val key = "img/$hash.${ImageMirror.extension(type)}"
            if (!objects.exists(key)) objects.put(key, bytes, type)
            objects.publicUrl(key)
        } else {
            transaction {
                if (UploadedImages.selectAll().where { UploadedImages.hash eq hash }.empty())
                    UploadedImages.insert { it[UploadedImages.hash] = hash; it[contentType] = type; it[data] = org.jetbrains.exposed.sql.statements.api.ExposedBlob(bytes) }
            }
            "/media/$hash"
        }
        transaction { addImageTx(pid, url, primary, Verification.VERIFIED, mirrorUrl = url) }
        return url
    }

    /** Ausgelieferte Bilddatei (Inhaltstyp, Bytes) zu einem Hash. */
    fun media(hash: String): Pair<String, ByteArray>? = if (!Regex("[0-9a-f]{64}").matches(hash)) null else transaction {
        UploadedImages.selectAll().where { UploadedImages.hash eq hash }.singleOrNull()?.let { it[UploadedImages.contentType] to it[UploadedImages.data].bytes }
    }

    fun addImage(pid: Long, n: NewImage) = transaction {
        if (ProductTable.selectAll().where { ProductTable.id eq pid }.empty()) throw AdminException("not_found", 404)
        addImageTx(pid, n.url, n.primary, n.verification)
    }

    private fun imgRow(imageId: Long) = ProductImages.selectAll().where { ProductImages.id eq imageId }.singleOrNull() ?: throw AdminException("not_found", 404)

    fun setPrimaryImage(imageId: Long) = transaction {
        val r = imgRow(imageId)
        ProductImages.update({ ProductImages.productId eq r[ProductImages.productId] }) { it[ProductImages.primary] = false }
        ProductImages.update({ ProductImages.id eq imageId }) {
            it[ProductImages.primary] = true
            if (r[ProductImages.verification] == Verification.REJECTED.name) it[verification] = Verification.UNVERIFIED.name
        }
    }

    fun setImageVerification(imageId: Long, v: Verification) = transaction {
        imgRow(imageId)
        ProductImages.update({ ProductImages.id eq imageId }) { it[verification] = v.name; if (v == Verification.REJECTED) it[ProductImages.primary] = false }
    }

    /** Eigene (Admin-)Bilder werden gelöscht; Bilder aus Prospekt/Katalog nur abgelehnt, sonst kämen sie beim nächsten Import zurück. */
    fun removeImage(imageId: Long): String = transaction {
        val r = imgRow(imageId)
        if (r[ProductImages.origin] == "admin") {
            ProductImages.deleteWhere { id eq imageId }
            val u = r[ProductImages.url]
            // Hochgeladene Datei löschen, wenn kein Produkt sie mehr nutzt
            if (u.startsWith("/media/") && ProductImages.selectAll().where { ProductImages.url eq u }.empty()) UploadedImages.deleteWhere { hash eq u.removePrefix("/media/") }
            "deleted"
        }
        else { ProductImages.update({ ProductImages.id eq imageId }) { it[verification] = Verification.REJECTED.name; it[ProductImages.primary] = false }; "rejected" }
    }

    // ------------------------------------------------------------------ Namen

    fun addName(pid: Long, name: String) = transaction {
        val n = name.trim().also { if (it.isEmpty() || it.length > 255) throw AdminException("invalid_name") }
        if (ProductTable.selectAll().where { ProductTable.id eq pid }.empty()) throw AdminException("not_found", 404)
        ProductNames.insertIgnore { it[productId] = pid; it[normName] = ProductStore.norm(n); it[rawName] = n; it[origin] = "admin" }
        Unit
    }

    fun deleteName(pid: Long, normName: String) = transaction {
        ProductNames.deleteWhere { (productId eq pid) and (ProductNames.normName eq normName) }
        Unit
    }

    // ------------------------------------------------------------------ Preise

    /** Admin-Korrekturen werden gesperrt: der Prospekt überschreibt sie nicht mehr (siehe [ProductStore.ingest]). */
    fun updatePrice(priceId: Long, e: PriceEdit) = transaction {
        val r = ProductPrices.selectAll().where { ProductPrices.id eq priceId }.singleOrNull() ?: throw AdminException("not_found", 404)
        try {
            ProductPrices.update({ ProductPrices.id eq priceId }) {
                e.priceCents?.let { c -> it[priceCents] = checkCents(c) }
                e.originalPriceCents?.let { c -> it[originalPriceCents] = if (c == 0) null else checkCents(c) }
                e.unit?.let { u -> it[unit] = u.trim().takeIf { x -> x.isNotEmpty() }?.take(64) }
                e.validFrom?.let { d -> it[validFrom] = checkDate(d) }
                e.validTo?.let { d -> it[validTo] = checkDate(d) }
                it[locked] = true
            }
        } catch (ex: ExposedSQLException) { throw AdminException("price_conflict", 409) }
        r[ProductPrices.productId]
    }

    fun deletePrice(priceId: Long) = transaction {
        val r = ProductPrices.selectAll().where { ProductPrices.id eq priceId }.singleOrNull() ?: throw AdminException("not_found", 404)
        ProductPrices.deleteWhere { id eq priceId }
        r[ProductPrices.productId]
    }

    fun addPrice(pid: Long, n: NewPrice) = transaction {
        if (ProductTable.selectAll().where { ProductTable.id eq pid }.empty()) throw AdminException("not_found", 404)
        try {
            ProductPrices.insert {
                it[productId] = pid; it[retailer] = n.retailer.name; it[priceCents] = checkCents(n.priceCents)
                it[originalPriceCents] = n.originalPriceCents?.let(::checkCents); it[unit] = n.unit?.trim()?.takeIf { x -> x.isNotEmpty() }?.take(64)
                it[validFrom] = checkDate(n.validFrom); it[validTo] = checkDate(n.validTo); it[observedAt] = now(); it[locked] = true
            }
        } catch (ex: ExposedSQLException) { throw AdminException("price_conflict", 409) }
        Unit
    }

    // ------------------------------------------------------------------ Protokoll

    fun audit(admin: String, action: String, productId: Long?, details: String? = null) = transaction {
        AdminAuditLog.insert { it[at] = now(); it[AdminAuditLog.admin] = admin; it[AdminAuditLog.action] = action; it[AdminAuditLog.productId] = productId; it[AdminAuditLog.details] = details?.take(1000) }
        Unit
    }

    fun auditLog(limit: Int = 200): List<AuditEntry> = transaction {
        AdminAuditLog.selectAll().orderBy(AdminAuditLog.id to SortOrder.DESC).limit(limit)
            .map { AuditEntry(it[AdminAuditLog.at], it[AdminAuditLog.admin], it[AdminAuditLog.action], it[AdminAuditLog.productId], it[AdminAuditLog.details]) }
    }

    fun productOfImage(imageId: Long): Long? = transaction { ProductImages.selectAll().where { ProductImages.id eq imageId }.singleOrNull()?.get(ProductImages.productId) }

    fun isArchived(id: Long): Boolean = transaction { ProductTable.selectAll().where { ProductTable.id eq id }.singleOrNull()?.get(ProductTable.archived) ?: false }
}
