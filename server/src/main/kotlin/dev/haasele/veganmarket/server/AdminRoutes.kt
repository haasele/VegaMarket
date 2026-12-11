package dev.haasele.veganmarket.server

import dev.haasele.veganmarket.shared.*
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.contentLength
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import io.ktor.server.response.respond
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable

@Serializable
data class CreatedId(val id: Long)

/** E-Mail des angemeldeten Nutzers, falls er laut Konfiguration Admin ist. */
/** Admin-Rechte nur mit frischer Anmeldung: ein gestohlenes 14-Tage-Token reicht nicht für die Verwaltung. */
const val ADMIN_SESSION_MAX_AGE_MS = 12L * 3600 * 1000

fun ApplicationCall.adminSessionFresh(): Boolean {
    val iat = principal<JWTPrincipal>()?.payload?.issuedAt?.time ?: return false
    return System.currentTimeMillis() - iat in 0..ADMIN_SESSION_MAX_AGE_MS + 60_000
}

fun ApplicationCall.adminEmail(db: Db, admins: Set<String>): String? {
    val uid = principal<JWTPrincipal>()?.payload?.subject?.toLongOrNull() ?: return null
    return db.userEmail(uid)?.takeIf { it.lowercase() in admins }
}

/**
 * Admin-API unter /api/admin (nur innerhalb von `authenticate("auth")`). Admin ist, wessen E-Mail in ADMIN_EMAILS steht –
 * bewusst nur per Konfiguration, nie per Datenbankfeld oder Anfrage.
 */
fun Route.adminRoutes(
    db: Db, admins: Set<String>, admin: ProductAdmin, repo: OfferRepository, store: ProductStore, verification: VerificationService?, cache: Cache,
) {
    route("/admin") {
        // Jede Admin-Route: nur Admins, sonst 403
        intercept(io.ktor.server.application.ApplicationCallPipeline.Call) {
            if (call.principal<JWTPrincipal>() == null) { // nicht angemeldet
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Sign in required", "unauthorized")); finish()
            } else if (call.adminEmail(db, admins) == null) { // angemeldet, aber kein Admin
                call.respond(HttpStatusCode.Forbidden, ErrorResponse("Administrator access required", "forbidden")); finish()
            } else if (!call.adminSessionFresh()) { // Admin, aber Anmeldung zu alt: neu anmelden
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Please sign in again", "admin_session_expired")); finish()
            } else {
                // Admin-Konten brauchen 2FA: ohne Einrichtung nur die Einrichtung selbst (/api/me/2fa), ohne Bestätigung dieser Sitzung neu anmelden
                val p = call.principal<JWTPrincipal>()!!
                if (db.totp(p.payload.subject.toLong())?.enabled != true) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponse("Set up two-factor authentication first", "mfa_setup_required")); finish()
                } else if (p.payload.getClaim("mfa").asBoolean() != true) {
                    call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Sign in with your second factor", "mfa_required")); finish()
                }
            }
        }
        // Jede Admin-Änderung erhöht die "Admin-Version" im Cache: Produkt-/Bild-Antworten werden dadurch sofort neu gebaut
        // (nach der Admin-Prüfung registriert, läuft also nur für angemeldete Admins)
        intercept(io.ktor.server.application.ApplicationCallPipeline.Call) {
            if (call.request.local.method != HttpMethod.Get) { try { proceed() } finally { cache.incr("epoch:admin", 3650L * 24 * 3600_000) } }
        }
        fun ApplicationCall.who() = adminEmail(db, admins)!!
        fun ApplicationCall.lang() = if (request.queryParameters["lang"] == "de") Lang.DE else Lang.EN
        fun ApplicationCall.pid() = parameters["id"]?.toLongOrNull() ?: throw AdminException("invalid_id")
        suspend fun ApplicationCall.done(id: Long, action: String, details: String? = null) {
            admin.audit(who(), action, id, details)
            repo.reapplyStore() // Änderungen sofort in den ausgelieferten Angeboten sichtbar machen
            respond(admin.detail(id, lang()) ?: throw AdminException("not_found", 404))
        }

        get("/me") { call.respond(AdminMe(call.who(), verification != null, admin.reportThreshold)) }

        // ---- Produkte
        get("/products") {
            val q = call.request.queryParameters
            call.respond(admin.list(q["q"], q["filter"] ?: "ALL", q["page"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0))
        }
        get("/products/{id}") { call.respond(admin.detail(call.pid(), call.lang()) ?: throw AdminException("not_found", 404)) }
        post("/products") {
            val n = call.receive<NewProduct>()
            val id = admin.create(n)
            admin.audit(call.who(), "create", id, n.name); repo.reapplyStore()
            call.respond(HttpStatusCode.Created, CreatedId(id))
        }
        put("/products/{id}") {
            val id = call.pid(); val e = call.receive<ProductEdit>()
            admin.update(id, e)
            call.done(id, "update", listOfNotNull(e.name?.let { "name" }, e.brand?.let { "brand" }, e.ean?.let { "ean" }, e.category?.let { "category" },
                e.diet?.let { "diet=$it" }, e.ingredients?.let { "ingredients" }).joinToString(", "))
        }
        get("/products/{id}/duplicates") { call.respond(admin.duplicateCandidates(call.pid())) }
        post("/products/{id}/merge") {
            // {id} = Duplikat, wird in targetId zusammengeführt; Antwort: das Ziel-Produkt
            val src = call.pid(); val m = call.receive<MergeRequest>()
            val srcName = admin.detail(src)?.name
            admin.merge(src, m.targetId)
            call.done(m.targetId, "merge", "merged #$src ($srcName) into #${m.targetId}")
        }
        post("/products/{id}/archive") { val id = call.pid(); admin.setArchived(id, true); call.done(id, "archive") }
        post("/products/{id}/unarchive") { val id = call.pid(); admin.setArchived(id, false); call.done(id, "unarchive") }
        delete("/products/{id}") {
            val id = call.pid(); val name = admin.detail(id)?.name
            admin.delete(id); admin.audit(call.who(), "delete", id, name); repo.reapplyStore()
            call.respond(HttpStatusCode.NoContent)
        }
        post("/products/{id}/verification") {
            val id = call.pid(); val v = call.receive<SetVerification>()
            admin.setVerification(id, v.field, v.status); call.done(id, "verify", "${v.field}=${v.status}")
        }
        post("/products/{id}/ai-verify") {
            val id = call.pid()
            val svc = verification ?: return@post call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponse("AI verification is not configured", "ai_unavailable"))
            val p = store.forVerification(id) ?: throw AdminException("not_found", 404)
            val ok = svc.verifyOne(p)
            call.done(id, "ai-verify", if (ok) "ok" else "failed")
        }

        // ---- Bilder
        post("/products/{id}/images") { val id = call.pid(); val n = call.receive<NewImage>(); admin.addImage(id, n); call.done(id, "image-add", n.url) }
        // Eigenes Bild hochladen: roher Bildinhalt im Body (PNG, JPEG, WebP, GIF; max. 3 MB)
        post("/products/{id}/images/upload") {
            val id = call.pid()
            val declared = call.request.contentLength()
            if (declared != null && declared > ProductAdmin.MAX_UPLOAD_BYTES) throw AdminException("image_too_large", 413)
            val bytes = call.receiveChannel().readRemaining(ProductAdmin.MAX_UPLOAD_BYTES + 1L).readByteArray()
            val url = admin.uploadImage(id, bytes, call.request.queryParameters["primary"] == "true")
            call.done(id, "image-upload", url)
        }
        post("/images/{imageId}/primary") {
            val iid = call.parameters["imageId"]?.toLongOrNull() ?: throw AdminException("invalid_id")
            val pid = admin.productOfImage(iid) ?: throw AdminException("not_found", 404)
            admin.setPrimaryImage(iid); call.done(pid, "image-primary", "$iid")
        }
        post("/images/{imageId}/verification") {
            val iid = call.parameters["imageId"]?.toLongOrNull() ?: throw AdminException("invalid_id")
            val pid = admin.productOfImage(iid) ?: throw AdminException("not_found", 404)
            val v = call.receive<ImageVerification>()
            admin.setImageVerification(iid, v.status); call.done(pid, "image-verify", "$iid=${v.status}")
        }
        delete("/images/{imageId}") {
            val iid = call.parameters["imageId"]?.toLongOrNull() ?: throw AdminException("invalid_id")
            val pid = admin.productOfImage(iid) ?: throw AdminException("not_found", 404)
            val how = admin.removeImage(iid); call.done(pid, "image-remove", "$iid $how")
        }

        // ---- Namen
        post("/products/{id}/names") { val id = call.pid(); val n = call.receive<NewName>(); admin.addName(id, n.name); call.done(id, "name-add", n.name) }
        delete("/products/{id}/names/{norm}") {
            val id = call.pid(); admin.deleteName(id, call.parameters["norm"]!!); call.done(id, "name-delete", call.parameters["norm"])
        }

        // ---- Preise
        post("/products/{id}/prices") { val id = call.pid(); val n = call.receive<NewPrice>(); admin.addPrice(id, n); call.done(id, "price-add", "${n.retailer} ${n.priceCents}") }
        put("/prices/{priceId}") {
            val prid = call.parameters["priceId"]?.toLongOrNull() ?: throw AdminException("invalid_id")
            val e = call.receive<PriceEdit>(); val pid = admin.updatePrice(prid, e); call.done(pid, "price-edit", "$prid ${e.priceCents ?: ""}")
        }
        delete("/prices/{priceId}") {
            val prid = call.parameters["priceId"]?.toLongOrNull() ?: throw AdminException("invalid_id")
            val pid = admin.deletePrice(prid); call.done(pid, "price-delete", "$prid")
        }

        // ---- Meldungen
        get("/reports") { call.respond(admin.reportedProducts(includeBelowThreshold = call.request.queryParameters["all"] == "true")) }
        post("/products/{id}/reports/resolve") {
            val id = call.pid(); val r = call.receive<ResolveReports>()
            if (r.status == ReportStatus.OPEN) throw AdminException("invalid_status")
            val n = admin.resolveReports(id, r.status, r.note)
            admin.audit(call.who(), "reports-${r.status.name.lowercase()}", id, "$n reports ${r.note ?: ""}")
            call.respond(HttpStatusCode.NoContent)
        }

        get("/audit") { call.respond(admin.auditLog()) }
    }
}
