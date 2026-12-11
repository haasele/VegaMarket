package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.*
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.SqlExpressionBuilder.neq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.transactions.transaction
import java.text.Normalizer
import java.time.Instant

/** Produktstammdaten: eine Zeile je reales Produkt (EAN bzw. normalisierter Name), mit Prüfstatus je Feld. */
object ProductTable : Table("product") {
    val id = long("id").autoIncrement()
    val ean = varchar("ean", 14).nullable().uniqueIndex()
    val name = varchar("name", 255)
    val brand = varchar("brand", 255).nullable()
    val category = varchar("category", 255).nullable()

    val diet = varchar("diet", 16)
    val dietConfidence = double("diet_confidence")
    val dietReason = text("diet_reason")
    val dietVerification = varchar("diet_verification", 16).default(Verification.UNVERIFIED.name)
    val dietVerifiedBy = varchar("diet_verified_by", 96).nullable()

    val ingredients = text("ingredients").nullable()
    val ingredientsSource = varchar("ingredients_source", 64).nullable()
    val ingredientsVerification = varchar("ingredients_verification", 16).default(Verification.UNVERIFIED.name)

    val lastVerifiedAt = varchar("last_verified_at", 40).nullable()
    val verificationModel = varchar("verification_model", 64).nullable()
    val verificationSummary = text("verification_summary").nullable()
    val verificationEvidence = text("verification_evidence").nullable() // JSON: List<EvidenceInfo>

    val archived = bool("archived").default(false)
    /** Name wurde vom Admin festgelegt: wird statt des Prospekt-Titels angezeigt. */
    val nameLocked = bool("name_locked").default(false)

    val createdAt = varchar("created_at", 40)
    val updatedAt = varchar("updated_at", 40)
    override val primaryKey = PrimaryKey(id)
}

/** Gelöschte Produkte (EAN/Name): kommen beim nächsten Prospekt-Import nicht wieder. */
object ProductTombstones : Table("product_tombstone") {
    val key = varchar("key", 300)
    val deletedAt = varchar("deleted_at", 40)
    override val primaryKey = PrimaryKey(key)
}

/** Weitere EANs eines Produkts (z. B. nach dem Zusammenführen zweier Einträge mit verschiedenen Barcodes). */
object ProductEans : Table("product_extra_ean") {
    val ean = varchar("ean", 14)
    val productId = long("product_id").references(ProductTable.id)
    override val primaryKey = PrimaryKey(ean)
}

/** Alle bekannten Schreibweisen/ähnlichen Namen eines Produkts (normalisiert zum Abgleich). */
object ProductNames : Table("product_name") {
    val productId = long("product_id").references(ProductTable.id)
    val normName = varchar("norm_name", 255)
    val rawName = varchar("raw_name", 255)
    val origin = varchar("source", 32)
    override val primaryKey = PrimaryKey(productId, normName)
}

object ProductImages : Table("product_image") {
    val id = long("id").autoIncrement()
    val productId = long("product_id").references(ProductTable.id)
    val url = varchar("url", 1000)
    val origin = varchar("source", 32)
    val verification = varchar("verification", 16).default(Verification.UNVERIFIED.name)
    /** Hauptbild (vom Admin gesetzt): wird vor allen anderen ausgeliefert */
    val primary = bool("is_primary").default(false)
    /** Adresse der Kopie im eigenen Bildspeicher (S3/MinIO) – nur diese wird an Nutzer ausgeliefert, sobald der Speicher aktiv ist. */
    val mirrorUrl = varchar("mirror_url", 1000).nullable()
    val mirrorAttempts = integer("mirror_attempts").default(0)
    val mirrorTriedAt = varchar("mirror_tried_at", 32).nullable()
    init { uniqueIndex(productId, url) }
    override val primaryKey = PrimaryKey(id)
}

/** Vom Admin hochgeladene Bilder (Inhalt adressiert über SHA-256); in den Produktbildern als "/media/<hash>" referenziert. */
object UploadedImages : Table("uploaded_image") {
    val hash = varchar("hash", 64)
    val contentType = varchar("content_type", 32)
    val data = blob("data")
    override val primaryKey = PrimaryKey(hash)
}

/** Preis-Historie: je Händler und Gültigkeitszeitraum ein Eintrag (Wiederholungen werden nicht doppelt gespeichert). */
object ProductPrices : Table("product_price") {
    val id = long("id").autoIncrement()
    val productId = long("product_id").references(ProductTable.id)
    val retailer = varchar("retailer", 24)
    val priceCents = integer("price_cents")
    val originalPriceCents = integer("original_price_cents").nullable()
    val unit = varchar("unit", 64).nullable()
    val validFrom = varchar("valid_from", 10)
    val validTo = varchar("valid_to", 10)
    val observedAt = varchar("observed_at", 40)
    /** Vom Admin gesetzt/korrigiert: überschreibt den Preis aus dem Prospekt für diesen Händler und Zeitraum. */
    val locked = bool("locked").default(false)
    init { uniqueIndex(productId, retailer, validFrom, priceCents) }
    override val primaryKey = PrimaryKey(id)
}

/** Protokoll jeder KI-Prüfung (auch fehlgeschlagener) – nachvollziehbar und wiederholbar. */
object VerificationRuns : Table("verification_run") {
    val id = long("id").autoIncrement()
    val productId = long("product_id").references(ProductTable.id)
    val model = varchar("model", 64)
    val startedAt = varchar("started_at", 40)
    val status = varchar("status", 16) // OK | FAILED | REFUSED
    val summary = text("summary").nullable()
    val rawJson = text("raw_json").nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Ein Produkt, das noch (erneut) geprüft werden soll. */
class ProductToVerify(
    val id: Long, val ean: String?, val name: String, val brand: String?,
    val ingredients: String?, val diet: Diet, val imageUrl: String?,
)

class ProductStore {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Zentraler Bildspeicher aktiv: Nutzer bekommen ausschließlich Adressen unseres eigenen Speichers ([ProductImages.mirrorUrl]),
     * nie die Adresse der Quelle (Open Food Facts u. a.). Noch nicht kopierte Bilder bleiben bis zum Spiegeln unsichtbar.
     */
    @Volatile var mirrorOnly = false

    private fun exposed(r: ResultRow): String? = if (mirrorOnly) r[ProductImages.mirrorUrl] else r[ProductImages.mirrorUrl] ?: r[ProductImages.url]

    /** Noch nicht gespiegelte Bilder (nicht abgelehnt, wenige Fehlversuche, mit Wartezeit nach Fehlern). */
    fun pendingMirror(limit: Int, maxAttempts: Int = 5): List<Pair<Long, String>> = transaction {
        val now = Instant.now()
        ProductImages.selectAll()
            .where { ProductImages.mirrorUrl.isNull() and (ProductImages.verification neq Verification.REJECTED.name) and (ProductImages.mirrorAttempts less maxAttempts) and ProductImages.url.like("https://%") }
            .orderBy(ProductImages.mirrorAttempts to SortOrder.ASC, ProductImages.id to SortOrder.DESC)
            .limit(limit * 4)
            .filter { r -> val t = r[ProductImages.mirrorTriedAt]; t == null || Instant.parse(t).plusSeconds(600L * r[ProductImages.mirrorAttempts] * r[ProductImages.mirrorAttempts]).isBefore(now) }
            .take(limit).map { it[ProductImages.id] to it[ProductImages.url] }
    }

    fun markMirrored(id: Long, url: String) = transaction { ProductImages.update({ ProductImages.id eq id }) { it[mirrorUrl] = url; it[mirrorTriedAt] = Instant.now().toString() }; Unit }

    fun markMirrorFailed(id: Long) = transaction {
        val a = ProductImages.selectAll().where { ProductImages.id eq id }.singleOrNull()?.get(ProductImages.mirrorAttempts) ?: return@transaction
        ProductImages.update({ ProductImages.id eq id }) { it[mirrorAttempts] = a + 1; it[mirrorTriedAt] = Instant.now().toString() }
        Unit
    }

    companion object {
        /** Zum Abgleich: klein, ohne Akzente, nur Buchstaben/Ziffern. */
        fun norm(s: String): String =
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
                .replace("ß", "ss").replace(Regex("[^a-z0-9]+"), " ").trim()

        private fun now() = Instant.now().toString()
    }

    /**
     * Nimmt ein klassifiziertes Angebot in die Produktdatenbank auf (Produkt finden/anlegen, Namen, Foto, Zutaten, Preis)
     * und liefert das Angebot zurück, angereichert um den aktuellen Prüfstatus. Geprüfte Daten werden nie von
     * ungeprüften überschrieben; abgelehnte Fotos werden nicht mehr ausgeliefert.
     */
    fun ingest(o: Offer, corroboration: Corroboration.Outcome? = null): Offer? = transaction {
        val ean = o.ean
        val aliasKey = norm(listOfNotNull(o.brand, o.title).joinToString(" "))
        // Gelöscht (Tombstone): nicht wieder anlegen und nicht anzeigen
        val tomb = listOfNotNull(ean?.let { "ean:$it" }, "name:$aliasKey")
        if (!ProductTombstones.selectAll().where { ProductTombstones.key inList tomb }.empty()) return@transaction null
        val existing: Long? =
            (ean?.let { e -> ProductTable.selectAll().where { ProductTable.ean eq e }.singleOrNull()?.get(ProductTable.id) })
                ?: (ean?.let { e -> ProductEans.selectAll().where { ProductEans.ean eq e }.singleOrNull()?.get(ProductEans.productId) })
                ?: ProductNames.selectAll().where { ProductNames.normName eq aliasKey }.map { it[ProductNames.productId] }.distinct()
                    .singleOrNull()?.takeIf { pid -> // Alias nur nutzen, wenn EAN nicht widerspricht
                        val pe = ProductTable.selectAll().where { ProductTable.id eq pid }.single()[ProductTable.ean]
                        ean == null || pe == null || pe == ean || !ProductEans.selectAll().where { (ProductEans.ean eq ean) and (ProductEans.productId eq pid) }.empty()
                    }
        val pid = existing ?: ProductTable.insert {
            it[ProductTable.ean] = ean; it[name] = o.title; it[brand] = o.brand; it[category] = o.category
            it[diet] = o.diet.name; it[dietConfidence] = o.confidence; it[dietReason] = o.reason
            it[ingredients] = o.ingredients; it[ingredientsSource] = o.dataSource?.takeIf { _ -> o.ingredients != null }
            it[createdAt] = now(); it[updatedAt] = now()
        }[ProductTable.id]

        var row = ProductTable.selectAll().where { ProductTable.id eq pid }.single()
        if (row[ProductTable.archived]) return@transaction null // archiviert: bleibt in der Datenbank, wird nicht angezeigt
        // EAN nachtragen, falls das Produkt bisher nur per Namen bekannt war
        if (row[ProductTable.ean] == null && ean != null && ProductTable.selectAll().where { ProductTable.ean eq ean }.empty()) {
            ProductTable.update({ ProductTable.id eq pid }) { it[ProductTable.ean] = ean }
        }
        // Name/Alias merken
        ProductNames.insertIgnore { it[productId] = pid; it[normName] = aliasKey; it[rawName] = o.title.take(255); it[origin] = "offer" }
        // Ungeprüfte Felder auffrischen (geprüfte bleiben unberührt)
        if (Verification.valueOf(row[ProductTable.dietVerification]) == Verification.UNVERIFIED) {
            ProductTable.update({ ProductTable.id eq pid }) {
                it[diet] = o.diet.name; it[dietConfidence] = o.confidence; it[dietReason] = o.reason; it[updatedAt] = now()
            }
        }
        // Gegenprüfung ohne KI (Siegel + Zutatenanalyse): nur auf bisher ungeprüfte Einstufungen anwenden
        if (Verification.valueOf(row[ProductTable.dietVerification]) == Verification.UNVERIFIED && corroboration != null) {
            when (corroboration.result) {
                Corroboration.Result.CONFIRMED_VEGAN -> ProductTable.update({ ProductTable.id eq pid }) {
                    it[dietVerification] = Verification.VERIFIED.name; it[dietVerifiedBy] = Reasons.key("by_seal")
                }
                Corroboration.Result.CONFLICT -> ProductTable.update({ ProductTable.id eq pid }) { it[dietVerification] = Verification.DISPUTED.name }
                Corroboration.Result.NONE -> {}
            }
            row = ProductTable.selectAll().where { ProductTable.id eq pid }.single()
        }
        if (o.ingredients != null && Verification.valueOf(row[ProductTable.ingredientsVerification]) == Verification.UNVERIFIED) {
            ProductTable.update({ ProductTable.id eq pid }) { it[ingredients] = o.ingredients; it[ingredientsSource] = o.dataSource }
        }
        // Foto
        if (o.imageUrl != null) {
            ProductImages.insertIgnore {
                it[productId] = pid; it[url] = o.imageUrl!!
                it[origin] = if (o.dataSource != null) "open-food-facts" else "title-match"
            }
        }
        // Preis-Historie; ein vom Admin korrigierter (gesperrter) Preis hat Vorrang vor dem Prospekt
        val lockedPrice = ProductPrices.selectAll().where {
            (ProductPrices.productId eq pid) and (ProductPrices.retailer eq o.retailer.name) and (ProductPrices.validFrom eq o.validFrom) and ProductPrices.locked
        }.firstOrNull()
        if (lockedPrice == null) o.priceCents?.let { price ->
            ProductPrices.insertIgnore {
                it[productId] = pid; it[retailer] = o.retailer.name; it[priceCents] = price
                it[originalPriceCents] = o.originalPriceCents; it[unit] = o.unit
                it[validFrom] = o.validFrom; it[validTo] = o.validTo; it[observedAt] = now()
            }
        }

        row = ProductTable.selectAll().where { ProductTable.id eq pid }.single()
        val imgs = ProductImages.selectAll().where { ProductImages.productId eq pid }.toList()
        val primaryImg = imgs.firstOrNull { it[ProductImages.primary] && it[ProductImages.verification] != Verification.REJECTED.name }
        val verifiedImg = primaryImg ?: imgs.firstOrNull { it[ProductImages.verification] == Verification.VERIFIED.name }
        // Das vom Prospekt/Katalog gelieferte Bild (falls nicht abgelehnt) – im Spiegel-Modus nur in seiner gespiegelten Form
        val offeredRow = o.imageUrl?.let { u -> imgs.firstOrNull { it[ProductImages.url] == u } }
        val offeredOk = offeredRow?.takeIf { it[ProductImages.verification] != Verification.REJECTED.name }?.let(::exposed)
            ?: if (offeredRow == null && !mirrorOnly) o.imageUrl else null
        val usable = verifiedImg?.let(::exposed) ?: offeredOk
            ?: imgs.firstOrNull { it[ProductImages.verification] == Verification.UNVERIFIED.name }?.let(::exposed)?.takeIf { o.imageUrl != null }
        val dv = Verification.valueOf(row[ProductTable.dietVerification])
        (if (row[ProductTable.nameLocked]) o.copy(title = row[ProductTable.name]) else o).let { base ->
            if (lockedPrice != null) base.copy(priceCents = lockedPrice[ProductPrices.priceCents], originalPriceCents = lockedPrice[ProductPrices.originalPriceCents], unit = lockedPrice[ProductPrices.unit]) else base
        }.copy(
            productId = pid,
            imageUrl = usable,
            imageVerified = usable != null && imgs.any { exposed(it) == usable && it[ProductImages.verification] == Verification.VERIFIED.name },
            diet = Diet.valueOf(row[ProductTable.diet]), confidence = row[ProductTable.dietConfidence], reason = row[ProductTable.dietReason],
            dietVerified = dv == Verification.VERIFIED,
            ingredients = row[ProductTable.ingredients] ?: o.ingredients,
        )
    }

    /** Produkte, die noch nie oder vor mehr als [olderThanDays] Tagen geprüft wurden; Lebensmittel mit EAN zuerst. */
    fun pendingVerification(limit: Int, olderThanDays: Long = 90): List<ProductToVerify> = transaction {
        val cutoff = Instant.now().minusSeconds(olderThanDays * 86400).toString()
        ProductTable.selectAll()
            .where { (ProductTable.diet neq Diet.NON_FOOD.name) and (ProductTable.lastVerifiedAt.isNull() or (ProductTable.lastVerifiedAt less cutoff)) }
            .orderBy(ProductTable.ean.isNull() to SortOrder.ASC, ProductTable.id to SortOrder.ASC)
            .limit(limit).map {
                val pid = it[ProductTable.id]
                ProductToVerify(
                    pid, it[ProductTable.ean], it[ProductTable.name], it[ProductTable.brand], it[ProductTable.ingredients],
                    Diet.valueOf(it[ProductTable.diet]),
                    ProductImages.selectAll().where { (ProductImages.productId eq pid) and (ProductImages.verification neq Verification.REJECTED.name) }
                        .firstOrNull()?.get(ProductImages.url),
                )
            }
    }

    /** Ein einzelnes Produkt für die KI-Prüfung (z. B. auf Knopfdruck im Admin-Panel). */
    fun forVerification(id: Long): ProductToVerify? = transaction {
        val it = ProductTable.selectAll().where { ProductTable.id eq id }.singleOrNull() ?: return@transaction null
        ProductToVerify(
            id, it[ProductTable.ean], it[ProductTable.name], it[ProductTable.brand], it[ProductTable.ingredients], Diet.valueOf(it[ProductTable.diet]),
            ProductImages.selectAll().where { (ProductImages.productId eq id) and (ProductImages.verification neq Verification.REJECTED.name) }.firstOrNull()?.get(ProductImages.url),
        )
    }

    fun logRun(productId: Long, model: String, status: String, summary: String?, raw: String?) = transaction {
        VerificationRuns.insert {
            it[VerificationRuns.productId] = productId; it[VerificationRuns.model] = model; it[startedAt] = now()
            it[VerificationRuns.status] = status; it[VerificationRuns.summary] = summary; it[rawJson] = raw?.take(20000)
        }
        Unit
    }

    /** Schreibt das Ergebnis einer Prüfung (bereits durch [VerificationPolicy] entschieden) in die Datenbank. */
    fun applyOutcome(productId: Long, model: String, o: VerificationPolicy.Outcome, summary: String, evidence: List<EvidenceInfo>, verifiedBy: String? = null) = transaction {
        ProductTable.update({ ProductTable.id eq productId }) {
            it[diet] = o.diet.name; it[dietConfidence] = o.confidence
            if (o.reason.isNotBlank()) it[dietReason] = o.reason
            it[dietVerification] = o.dietVerification.name
            if (o.dietVerification != Verification.VERIFIED) it[dietVerifiedBy] = null else verifiedBy?.let { v -> it[dietVerifiedBy] = v }
            o.ingredients?.let { t -> it[ingredients] = t; it[ingredientsSource] = "KI-Prüfung (belegt)" }
            it[ingredientsVerification] = o.ingredientsVerification.name
            it[lastVerifiedAt] = now(); it[verificationModel] = model; it[verificationSummary] = summary.take(4000)
            it[verificationEvidence] = Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(EvidenceInfo.serializer()), evidence)
            it[updatedAt] = now()
        }
        o.imageUrl?.let { url ->
            ProductImages.update({ (ProductImages.productId eq productId) and (ProductImages.url eq url) }) { it[verification] = o.imageVerification.name }
        }
        o.aliases.forEach { a ->
            ProductNames.insertIgnore { it[ProductNames.productId] = productId; it[normName] = norm(a).take(255); it[rawName] = a.take(255); it[origin] = "ai" }
        }
        Unit
    }

    fun detail(id: Long): ProductDetail? = transaction {
        val r = ProductTable.selectAll().where { ProductTable.id eq id }.singleOrNull() ?: return@transaction null
        ProductDetail(
            id = id, ean = r[ProductTable.ean], name = r[ProductTable.name], brand = r[ProductTable.brand],
            alternativeNames = ProductNames.selectAll().where { ProductNames.productId eq id }.map { it[ProductNames.rawName] }
                .filter { norm(it) != norm(r[ProductTable.name]) }.distinct(),
            images = ProductImages.selectAll().where { ProductImages.productId eq id }
                .mapNotNull { r -> exposed(r)?.let { ProductImageInfo(it, r[ProductImages.origin], Verification.valueOf(r[ProductImages.verification])) } },
            ingredients = r[ProductTable.ingredients], ingredientsVerification = Verification.valueOf(r[ProductTable.ingredientsVerification]),
            diet = Diet.valueOf(r[ProductTable.diet]), dietConfidence = r[ProductTable.dietConfidence], dietReason = r[ProductTable.dietReason],
            dietVerification = Verification.valueOf(r[ProductTable.dietVerification]),
            dietVerifiedBy = r[ProductTable.dietVerifiedBy],
            verification = r[ProductTable.lastVerifiedAt]?.let { at ->
                ProductVerificationInfo(
                    at, r[ProductTable.verificationModel].orEmpty(), r[ProductTable.verificationSummary].orEmpty(),
                    r[ProductTable.verificationEvidence]?.let { runCatching { json.decodeFromString<List<EvidenceInfo>>(it) }.getOrNull() }.orEmpty(),
                )
            },
            priceHistory = ProductPrices.selectAll().where { ProductPrices.productId eq id }.orderBy(ProductPrices.validFrom to SortOrder.ASC)
                .map {
                    PricePoint(Retailer.valueOf(it[ProductPrices.retailer]), it[ProductPrices.priceCents], it[ProductPrices.originalPriceCents],
                        it[ProductPrices.unit], it[ProductPrices.validFrom], it[ProductPrices.validTo])
                },
        )
    }

    fun productCount(): Long = transaction { ProductTable.selectAll().count() }
}
