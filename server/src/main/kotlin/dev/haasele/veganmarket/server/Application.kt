package dev.haasele.veganmarket.server

import at.favre.lib.crypto.bcrypt.BCrypt
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import dev.haasele.veganmarket.server.providers.DemoProvider
import dev.haasele.veganmarket.server.providers.OfferProvider
import dev.haasele.veganmarket.shared.*
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.auth.principal
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.http.content.staticResources
import io.ktor.server.routing.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.util.Date

private const val ISSUER = "veganmarket"

/** Datenbank-Standarddatei; eine vorhandene Datei aus der Zeit vor der Umbenennung (prospekt-kompass.db) wird einmalig übernommen. */
internal fun defaultDbUrl(dir: java.io.File = java.io.File(".")): String {
    val current = java.io.File(dir, "veganmarket.db"); val legacy = java.io.File(dir, "prospekt-kompass.db")
    if (!current.exists() && legacy.exists()) {
        java.nio.file.Files.move(legacy.toPath(), current.toPath())
        println("Hinweis: prospekt-kompass.db wurde in veganmarket.db umbenannt.")
    }
    return "jdbc:sqlite:" + (if (dir.path == ".") "veganmarket.db" else current.path)
}

class ServerConfig(
    val port: Int = System.getenv("PORT")?.toIntOrNull() ?: 8081,
    val dbUrl: String = System.getenv("DB_URL") ?: defaultDbUrl(),
    val jwtSecret: String = System.getenv("JWT_SECRET") ?: "dev-only-secret-change-me",
    /** Komma-getrennte erlaubte Browser-Origins; im Dev-Modus localhost. */
    val corsOrigins: List<String> = (System.getenv("CORS_ORIGINS") ?: "http://localhost:8080").split(',').map { it.trim() },
    /** E-Mail-Adressen mit Admin-Rechten (kommagetrennt, ADMIN_EMAILS). Nur per Konfiguration, nie per Datenbank/Anfrage. */
    val adminEmails: Set<String> = (System.getenv("ADMIN_EMAILS") ?: "").split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet(),
    /** Ab so vielen verschiedenen Nutzern mit offener Meldung erscheint ein Produkt in der Admin-Warteschlange. */
    val reportThreshold: Int = System.getenv("REPORT_THRESHOLD")?.toIntOrNull()?.coerceAtLeast(1) ?: ReportRules.DEFAULT_THRESHOLD,
)

fun main() {
    val config = ServerConfig()
    if (config.jwtSecret == "dev-only-secret-change-me") {
        println("WARNUNG: JWT_SECRET nicht gesetzt, nutze unsicheren Dev-Schlüssel.")
    }
    val providers: List<OfferProvider> = listOf(DemoProvider()) // TODO: echte Provider hier eintragen
    // Produktfotos von Open Food Facts; mit IMAGE_LOOKUP=off abschaltbar
    // Bevorzugt der lokale Katalog (OFF_DB, per `gradle :server:importOff` erzeugt): offline, ohne Rate-Limit.
    val catalogFile = java.io.File(System.getenv("OFF_DB") ?: "off-catalog.db")
    val local = catalogFile.takeIf { it.exists() }?.let { OffCatalog(it.path) }?.takeIf { it.count() > 0 }
    val resolver: ImageResolver? = when {
        System.getenv("IMAGE_LOOKUP") == "off" -> null
        local != null -> LocalImageResolver(local).also { println("Bildsuche: lokaler Katalog (${local.count()} Produkte)") }
        else -> OpenFoodFactsImageResolver().also { println("Bildsuche: Online-API (lokalen Katalog mit :server:importOff anlegen)") }
    }
    val db = Db(config.dbUrl)
    val store = ProductStore() // eigene Produktdatenbank (Stammdaten, Prüfstatus, Preis-Historie)
    val repo = OfferRepository(providers, resolver, local, store, imageDelayMs = if (local != null) 0 else 7_000)
    runBlocking { repo.start() }

    // KI-Prüfung über einen OpenAI-kompatiblen Endpunkt (z. B. DeepSeek) – nur wenn vollständig konfiguriert
    val verification = if (System.getenv("VERIFY") == "off") null else buildVerification(store, repo)
    verification?.start()

    val admin = ProductAdmin(store, config.reportThreshold)
    if (config.adminEmails.isEmpty()) println("Admin-Panel gesperrt: ADMIN_EMAILS nicht gesetzt") else println("Admin-Panel: /admin (${config.adminEmails.size} Admin-Konto/-Konten)")
    embeddedServer(Netty, port = config.port) { module(config, repo, db, store, admin, verification) }.start(wait = true)
}

/** Liest VERIFY_BASE_URL/VERIFY_API_KEY/VERIFY_MODEL (Fallback OPENAI_BASE_URL/OPENAI_API_KEY) und eine Websuche (SEARXNG_URL oder BRAVE_API_KEY). */
fun buildVerification(store: ProductStore, repo: OfferRepository): VerificationService? {
    fun env(vararg n: String) = n.firstNotNullOfOrNull { System.getenv(it)?.takeIf { v -> v.isNotBlank() } }
    val baseUrl = env("VERIFY_BASE_URL", "OPENAI_BASE_URL"); val key = env("VERIFY_API_KEY", "OPENAI_API_KEY"); val model = env("VERIFY_MODEL")
    val search = WebSearchProvider.fromEnv()
    val missing = listOfNotNull(
        "VERIFY_BASE_URL".takeIf { baseUrl == null }, "VERIFY_API_KEY".takeIf { key == null }, "VERIFY_MODEL".takeIf { model == null },
        "SEARXNG_URL oder BRAVE_API_KEY".takeIf { search == null },
    )
    if (missing.isNotEmpty()) { println("KI-Prüfung aus (es fehlt: ${missing.joinToString(", ")})"); return null }
    val perHour = (env("VERIFY_PER_HOUR")?.toIntOrNull() ?: 20).coerceAtLeast(1)
    val fetcher = CachingPageFetcher(SafePageFetcher())
    val verifier = OpenAiCompatibleVerifier(baseUrl!!, key!!, model!!, search!!, fetcher, vision = env("VERIFY_VISION") == "on")
    println("KI-Prüfung aktiv: $model @ $baseUrl, Suche: ${search.name}, $perHour/h")
    return VerificationService(store, verifier, EvidenceChecker(fetcher), repo::reapplyStore, intervalMs = 3_600_000L / perHour)
}

fun Application.module(config: ServerConfig, repo: OfferRepository, db: Db, store: ProductStore? = null, admin: ProductAdmin? = null, verification: VerificationService? = null) {
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; encodeDefaults = true }) }
    install(CORS) {
        config.corsOrigins.forEach { allowHost(it.removePrefix("http://").removePrefix("https://"), listOf("http", "https")) }
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowMethod(HttpMethod.Put); allowMethod(HttpMethod.Delete); allowMethod(HttpMethod.Post)
    }
    install(StatusPages) {
        exception<AdminException> { call, e -> call.respond(HttpStatusCode.fromValue(e.status), ErrorResponse(e.code.replace('_', ' '), e.code)) }
        exception<Throwable> { call, e ->
            call.application.environment.log.error("Unbehandelter Fehler", e)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Internal error", "internal"))
        }
    }
    val algorithm = Algorithm.HMAC256(config.jwtSecret)
    install(Authentication) {
        jwt("auth") {
            verifier(JWT.require(algorithm).withIssuer(ISSUER).build())
            validate { c -> c.payload.subject?.toLongOrNull()?.let { JWTPrincipal(c.payload) } }
        }
    }

    fun token(userId: Long) = JWT.create().withIssuer(ISSUER).withSubject(userId.toString())
        .withExpiresAt(Date(System.currentTimeMillis() + 30L * 24 * 3600 * 1000)).sign(algorithm)

    routing {
        // Admin-Oberfläche: statische Seite, die nur die Admin-API aufruft (Anmeldung wie sonst, Rechte prüft der Server)
        route("/admin") {
            intercept(io.ktor.server.application.ApplicationCallPipeline.Plugins) {
                call.response.headers.append("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; img-src https: data:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
                call.response.headers.append("X-Content-Type-Options", "nosniff")
                call.response.headers.append("Referrer-Policy", "no-referrer")
                call.response.headers.append("Cache-Control", "no-store")
            }
            staticResources("/", "admin")
        }
        route("/api") {
            get("/health") { call.respond(mapOf("status" to "ok")) }

            // Öffentlich: Produktdetails mit Prüfstatus je Feld und Preis-Historie
            get("/products/{id}") {
                val d = call.parameters["id"]?.toLongOrNull()?.takeIf { admin?.isArchived(it) != true }?.let { store?.detail(it) }
                if (d == null) call.respond(HttpStatusCode.NotFound, ErrorResponse("Product not found", "product_not_found")) else call.respond(d)
            }

            // Öffentlich: Gäste sehen Angebote und können Modi nutzen, aber nichts speichern.
            get("/offers") {
                val q = call.request.queryParameters
                val mode = q["mode"]?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() } ?: ViewMode.ALL
                val unclear = q["showUnclear"] == "true"
                val retailers = q["retailers"]?.split(',')?.mapNotNull { runCatching { Retailer.valueOf(it) }.getOrNull() }?.toSet().orEmpty()
                val search = q["q"]?.trim()?.lowercase().orEmpty()

                var list = repo.offers
                if (retailers.isNotEmpty()) list = list.filter { it.retailer in retailers }
                if (search.isNotEmpty()) list = list.filter { search in it.title.lowercase() || search in (it.brand ?: "").lowercase() }
                val (visible, hidden) = ModeFilter.apply(list, mode, unclear)
                call.respond(OffersResponse(visible, hidden, repo.generatedAt))
            }

            route("/auth") {
                post("/register") {
                    val req = call.receive<AuthRequest>()
                    val email = req.email.trim().lowercase()
                    if ('@' !in email || email.length > 254) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid email address", "invalid_email"))
                    if (req.password.length < 8) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Password must be at least 8 characters", "password_short"))
                    val hash = BCrypt.withDefaults().hashToString(12, req.password.toCharArray())
                    val id = db.createUser(email, hash)
                        ?: return@post call.respond(HttpStatusCode.Conflict, ErrorResponse("Email already registered", "email_taken"))
                    call.respond(AuthResponse(token(id), email))
                }
                post("/login") {
                    val req = call.receive<AuthRequest>()
                    val email = req.email.trim().lowercase()
                    val user = db.findUser(email)
                    val ok = user != null && BCrypt.verifyer().verify(req.password.toCharArray(), user.passwordHash).verified
                    if (!ok) return@post call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Wrong email or password", "bad_credentials"))
                    call.respond(AuthResponse(token(user!!.id), email))
                }
            }

            // Nur eingeloggt: Persistenz
            authenticate("auth") {
                fun io.ktor.server.application.ApplicationCall.uid() = principal<JWTPrincipal>()!!.payload.subject.toLong()

                // Melden: nur angemeldet (so zählt jede Person einmal)
                post("/products/{id}/reports") {
                    val pid = call.parameters["id"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid id", "invalid_id"))
                    val a = admin ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Reporting is not available", "not_available"))
                    val uid = call.uid()
                    when (val r = a.submitReport(uid, db.userEmail(uid) ?: "", pid, call.receive<ReportRequest>())) {
                        ReportResult.Created -> call.respond(HttpStatusCode.Created, mapOf("status" to "created"))
                        ReportResult.Updated -> call.respond(HttpStatusCode.OK, mapOf("status" to "updated"))
                        ReportResult.NotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponse("Product not found", "product_not_found"))
                        ReportResult.RateLimited -> call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("Too many reports today", "rate_limited"))
                        is ReportResult.Invalid -> call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid report", r.code))
                    }
                }

                // Admin-API (nur Konten aus ADMIN_EMAILS)
                if (admin != null && store != null) adminRoutes(db, config.adminEmails, admin, repo, store, verification)

                route("/me") {

                    get("/profile") { call.respond(mapOf("email" to (db.userEmail(call.uid()) ?: ""))) }
                    get("/settings") { call.respond(db.settings(call.uid())) }
                    put("/settings") { db.saveSettings(call.uid(), call.receive<UserSettings>()); call.respond(HttpStatusCode.NoContent) }

                    get("/favorites") { call.respond(db.favorites(call.uid())) }
                    put("/favorites/{offerId}") { db.addFavorite(call.uid(), call.parameters["offerId"]!!); call.respond(HttpStatusCode.NoContent) }
                    delete("/favorites/{offerId}") { db.removeFavorite(call.uid(), call.parameters["offerId"]!!); call.respond(HttpStatusCode.NoContent) }

                    get("/shopping") { call.respond(db.shopping(call.uid())) }
                    post("/shopping") {
                        val n = call.receive<NewShoppingItem>()
                        if (n.text.isBlank() || n.text.length > 255) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid text", "invalid_text"))
                        call.respond(HttpStatusCode.Created, db.addShopping(call.uid(), n.text.trim(), n.offerId))
                    }
                    post("/shopping/{id}/toggle") {
                        val id = call.parameters["id"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("id"))
                        call.respond(if (db.toggleShopping(call.uid(), id)) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
                    }
                    delete("/shopping/{id}") {
                        val id = call.parameters["id"]?.toLongOrNull() ?: return@delete call.respond(HttpStatusCode.BadRequest, ErrorResponse("id"))
                        db.deleteShopping(call.uid(), id); call.respond(HttpStatusCode.NoContent)
                    }
                }
            }
        }
    }
}
