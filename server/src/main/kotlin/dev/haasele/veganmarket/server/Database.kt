package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.Retailer
import dev.haasele.veganmarket.shared.ShoppingItem
import dev.haasele.veganmarket.shared.UserSettings
import dev.haasele.veganmarket.shared.ViewMode
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.sql.Connection

object Users : Table("users") {
    val id = long("id").autoIncrement()
    val email = varchar("email", 255).uniqueIndex()
    val passwordHash = varchar("password_hash", 100)
    val mode = varchar("mode", 20).default(ViewMode.ALL.name)
    val showUnclear = bool("show_unclear").default(false)
    val retailers = varchar("retailers", 255).default("")
    val onboarded = bool("onboarded").default(false)
    /** Wird bei Passwortwechsel/"überall abmelden"/Löschen erhöht: ältere Tokens sind damit sofort ungültig. */
    val tokenVersion = integer("token_version").default(0)
    /** TOTP-Geheimnis (verschlüsselt). Gilt erst mit [totpEnabled]; davor ist es nur der Einrichtungsvorschlag. */
    val totpSecret = varchar("totp_secret", 200).nullable()
    val totpEnabled = bool("totp_enabled").default(false)
    /** Zuletzt akzeptierter 30-s-Schritt: ein Code kann nicht zweimal verwendet werden. */
    val totpLastStep = long("totp_last_step").default(0)
    override val primaryKey = PrimaryKey(id)
}

/** Einmalig einlösbare Wiederherstellungsschlüssel (nur als HMAC gespeichert). */
object RecoveryCodeTable : Table("recovery_code") {
    val userId = long("user_id").references(Users.id)
    val hash = varchar("hash", 64)
    val usedAt = long("used_at").nullable()
    override val primaryKey = PrimaryKey(userId, hash)
}

/** Passwort-Zurücksetzen-Links: nur der SHA-256 des Tokens liegt in der Datenbank, höchstens ein offener Link je Konto. */
object PasswordResets : Table("password_reset") {
    val tokenHash = varchar("token_hash", 64)
    val userId = long("user_id").references(Users.id)
    val expiresAt = long("expires_at")
    override val primaryKey = PrimaryKey(tokenHash)
}

object Favorites : Table("favorites") {
    val userId = long("user_id").references(Users.id)
    val offerId = varchar("offer_id", 100)
    override val primaryKey = PrimaryKey(userId, offerId)
}

object ShoppingItems : Table("shopping_items") {
    val id = long("id").autoIncrement()
    val userId = long("user_id").references(Users.id)
    val text = varchar("text", 255)
    val offerId = varchar("offer_id", 100).nullable()
    val done = bool("done").default(false)
    override val primaryKey = PrimaryKey(id)
}

class UserRecord(val id: Long, val email: String, val passwordHash: String)

/** Alle Datenbankzugriffe. SQLite für den Start; später Postgres, indem nur [connect] geändert wird. */
class Db(url: String) {
    companion object {
        const val MAX_FAVORITES = 1000
        const val MAX_SHOPPING = 500
        const val MAX_ID_LENGTH = 100
    }

    init {
        Database.connect(url, driver = "org.sqlite.JDBC")
        // SQLite kennt keine parallelen Schreib-Transaktionen
        org.jetbrains.exposed.sql.transactions.TransactionManager.manager.defaultIsolationLevel =
            Connection.TRANSACTION_SERIALIZABLE
        transaction { SchemaUtils.createMissingTablesAndColumns(Users, Favorites, ShoppingItems, ProductTable, ProductNames, ProductImages, ProductPrices, VerificationRuns, ProductTombstones, ProductReports, AdminAuditLog, ProductEans, UploadedImages, RecoveryCodeTable, PasswordResets) }
    }

    // ---- Benutzer

    /** @return neue User-ID oder null, wenn die E-Mail schon vergeben ist */
    fun createUser(email: String, hash: String): Long? = transaction {
        if (Users.selectAll().where { Users.email eq email }.any()) null
        else Users.insert { it[Users.email] = email; it[passwordHash] = hash }[Users.id]
    }

    fun findUser(email: String): UserRecord? = transaction {
        Users.selectAll().where { Users.email eq email }.singleOrNull()?.let {
            UserRecord(it[Users.id], it[Users.email], it[Users.passwordHash])
        }
    }

    fun tokenVersion(id: Long): Int? = transaction { Users.selectAll().where { Users.id eq id }.singleOrNull()?.get(Users.tokenVersion) }

    /** Alle bisherigen Tokens des Kontos ungültig machen. @return die neue Version. */
    fun bumpTokenVersion(id: Long): Int = transaction {
        val v = (Users.selectAll().where { Users.id eq id }.single()[Users.tokenVersion]) + 1
        Users.update({ Users.id eq id }) { it[tokenVersion] = v }
        v
    }

    /** Neues Passwort setzen und alle bisherigen Tokens ungültig machen. @return die neue Token-Version. */
    fun setPassword(id: Long, hash: String): Int = transaction {
        val v = (Users.selectAll().where { Users.id eq id }.single()[Users.tokenVersion]) + 1
        Users.update({ Users.id eq id }) { it[passwordHash] = hash; it[tokenVersion] = v }
        v
    }

    // ---- Zwei-Faktor, Wiederherstellung, Zurücksetzen

    class TotpState(val sealedSecret: String?, val enabled: Boolean, val lastStep: Long)

    fun totp(id: Long): TotpState? = transaction { Users.selectAll().where { Users.id eq id }.singleOrNull()?.let { TotpState(it[Users.totpSecret], it[Users.totpEnabled], it[Users.totpLastStep]) } }

    /** Neues (noch nicht aktives) Geheimnis zur Einrichtung ablegen. */
    fun setPendingTotp(id: Long, sealed: String) = transaction { Users.update({ Users.id eq id }) { it[totpSecret] = sealed; it[totpEnabled] = false; it[totpLastStep] = 0 }; Unit }

    /** Aktiviert 2FA und ersetzt alle Wiederherstellungsschlüssel. */
    fun enableTotp(id: Long, step: Long, recoveryHashes: List<String>) = transaction {
        Users.update({ Users.id eq id }) { it[totpEnabled] = true; it[totpLastStep] = step }
        RecoveryCodeTable.deleteWhere { userId eq id }
        recoveryHashes.forEach { h -> RecoveryCodeTable.insert { it[userId] = id; it[hash] = h } }
        Unit
    }

    fun disableTotp(id: Long) = transaction {
        Users.update({ Users.id eq id }) { it[totpSecret] = null; it[totpEnabled] = false; it[totpLastStep] = 0 }
        RecoveryCodeTable.deleteWhere { userId eq id }
        Unit
    }

    /** Merkt den Schritt vor, wenn er neuer ist als der letzte (atomar, gegen gleichzeitige Wiederverwendung). */
    fun claimTotpStep(id: Long, step: Long): Boolean = transaction { Users.update({ (Users.id eq id) and (Users.totpLastStep less step) }) { it[totpLastStep] = step } == 1 }

    fun replaceRecoveryCodes(id: Long, hashes: List<String>) = transaction {
        RecoveryCodeTable.deleteWhere { userId eq id }
        hashes.forEach { h -> RecoveryCodeTable.insert { it[userId] = id; it[hash] = h } }
        Unit
    }

    /** Löst einen Schlüssel ein (einmalig). @return true, wenn er gültig und unbenutzt war. */
    fun consumeRecoveryCode(id: Long, hashed: String, nowMs: Long): Boolean = transaction {
        RecoveryCodeTable.update({ (RecoveryCodeTable.userId eq id) and (RecoveryCodeTable.hash eq hashed) and RecoveryCodeTable.usedAt.isNull() }) { it[usedAt] = nowMs } == 1
    }

    fun recoveryCodesLeft(id: Long): Int = transaction { RecoveryCodeTable.selectAll().where { (RecoveryCodeTable.userId eq id) and RecoveryCodeTable.usedAt.isNull() }.count().toInt() }

    fun createReset(id: Long, tokenHash: String, expiresAt: Long) = transaction {
        PasswordResets.deleteWhere { userId eq id }
        PasswordResets.insert { it[PasswordResets.tokenHash] = tokenHash; it[userId] = id; it[PasswordResets.expiresAt] = expiresAt }
        Unit
    }

    /** Löst einen Zurücksetzen-Link ein (einmalig, nicht abgelaufen). @return die Konto-ID */
    fun takeReset(tokenHash: String, nowMs: Long): Long? = transaction {
        val r = PasswordResets.selectAll().where { PasswordResets.tokenHash eq tokenHash }.singleOrNull() ?: return@transaction null
        PasswordResets.deleteWhere { PasswordResets.tokenHash eq tokenHash }
        if (r[PasswordResets.expiresAt] > nowMs) r[PasswordResets.userId] else null
    }

    fun purgeResets(nowMs: Long) = transaction { PasswordResets.deleteWhere { expiresAt less nowMs }; Unit }

    /** Konto samt aller persönlichen Daten endgültig löschen (Favoriten, Einkaufsliste, Meldungen). */
    fun deleteUser(id: Long) = transaction {
        RecoveryCodeTable.deleteWhere { userId eq id }
        PasswordResets.deleteWhere { userId eq id }
        Favorites.deleteWhere { userId eq id }
        ShoppingItems.deleteWhere { userId eq id }
        ProductReports.deleteWhere { userId eq id }
        Users.deleteWhere { Users.id eq id }
        Unit
    }

    fun userEmail(id: Long): String? = transaction {
        Users.selectAll().where { Users.id eq id }.singleOrNull()?.get(Users.email)
    }

    // ---- Einstellungen

    fun settings(userId: Long): UserSettings = transaction {
        val r = Users.selectAll().where { Users.id eq userId }.single()
        UserSettings(
            mode = runCatching { ViewMode.valueOf(r[Users.mode]) }.getOrDefault(ViewMode.ALL),
            showUnclear = r[Users.showUnclear],
            retailers = r[Users.retailers].split(',').mapNotNull { n -> runCatching { Retailer.valueOf(n) }.getOrNull() }.toSet(),
            onboarded = r[Users.onboarded],
        )
    }

    fun saveSettings(userId: Long, s: UserSettings) = transaction {
        Users.update({ Users.id eq userId }) {
            it[mode] = s.mode.name
            it[showUnclear] = s.showUnclear
            it[retailers] = s.retailers.joinToString(",") { r -> r.name }
            it[onboarded] = s.onboarded
        }
        Unit
    }

    // ---- Favoriten

    fun favorites(userId: Long): Set<String> = transaction {
        Favorites.selectAll().where { Favorites.userId eq userId }.map { it[Favorites.offerId] }.toSet()
    }

    /** @return false, wenn die Obergrenze erreicht ist. */
    fun addFavorite(userId: Long, offerId: String): Boolean = transaction {
        if (Favorites.selectAll().where { Favorites.userId eq userId }.count() >= MAX_FAVORITES) return@transaction false
        Favorites.insertIgnore { it[Favorites.userId] = userId; it[Favorites.offerId] = offerId }
        true
    }

    fun removeFavorite(userId: Long, offerId: String) = transaction {
        Favorites.deleteWhere { (Favorites.userId eq userId) and (Favorites.offerId eq offerId) }
        Unit
    }

    // ---- Einkaufsliste

    private fun ResultRow.toItem() = ShoppingItem(this[ShoppingItems.id], this[ShoppingItems.text], this[ShoppingItems.offerId], this[ShoppingItems.done])

    fun shopping(userId: Long): List<ShoppingItem> = transaction {
        ShoppingItems.selectAll().where { ShoppingItems.userId eq userId }.orderBy(ShoppingItems.id, SortOrder.ASC).map { it.toItem() }
    }

    /** @return null, wenn die Obergrenze erreicht ist. */
    fun addShopping(userId: Long, text: String, offerId: String?): ShoppingItem? = transaction {
        if (ShoppingItems.selectAll().where { ShoppingItems.userId eq userId }.count() >= MAX_SHOPPING) return@transaction null
        val id = ShoppingItems.insert {
            it[ShoppingItems.userId] = userId; it[ShoppingItems.text] = text; it[ShoppingItems.offerId] = offerId
        }[ShoppingItems.id]
        ShoppingItem(id, text, offerId, false)
    }

    fun toggleShopping(userId: Long, id: Long): Boolean = transaction {
        val row = ShoppingItems.selectAll().where { (ShoppingItems.id eq id) and (ShoppingItems.userId eq userId) }.singleOrNull()
        if (row == null) false else {
            ShoppingItems.update({ ShoppingItems.id eq id }) { it[done] = !row[ShoppingItems.done] }
            true
        }
    }

    fun deleteShopping(userId: Long, id: Long) = transaction {
        ShoppingItems.deleteWhere { (ShoppingItems.id eq id) and (ShoppingItems.userId eq userId) }
        Unit
    }
}
