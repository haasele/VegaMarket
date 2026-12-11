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
import io.ktor.server.engine.connector
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.http.content.staticResources
import io.ktor.server.routing.*
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.http.content.staticFiles
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.response.respondBytes
import io.ktor.http.ContentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.util.Date

private const val ISSUER = "veganmarket"
private const val MFA_AUDIENCE = "veganmarket-mfa"
private val securityLog = org.slf4j.LoggerFactory.getLogger("security")

/** Datenbank-Standarddatei; eine vorhandene Datei aus der Zeit vor der Umbenennung (prospekt-kompass.db) wird einmalig übernommen. */
internal fun defaultDbUrl(dir: java.io.File = java.io.File(".")): String {
    val current = java.io.File(dir, "veganmarket.db"); val legacy = java.io.File(dir, "prospekt-kompass.db")
    if (!current.exists() && legacy.exists()) {
        java.nio.file.Files.move(legacy.toPath(), current.toPath())
        println("Hinweis: prospekt-kompass.db wurde in veganmarket.db umbenannt.")
    }
    return "jdbc:sqlite:" + (if (dir.path == ".") "veganmarket.db" else current.path)
}

/** Grenzen gegen Missbrauch (Anfragen pro Zeitfenster). */
class RateLimits(
    val apiPerIpPerMinute: Int = 600,
    val loginFailuresPerIp: Int = 20, val loginFailuresPerIpWindowMs: Long = 10 * 60_000,
    val loginFailuresPerEmail: Int = 8, val loginFailuresPerEmailWindowMs: Long = 15 * 60_000,
    val registrationsPerIpPerHour: Int = 5,
    val passwordChangesPerHour: Int = 5,
)

class ServerConfig(
    val port: Int = System.getenv("PORT")?.toIntOrNull() ?: 8081,
    val host: String = System.getenv("HOST") ?: "0.0.0.0",
    val dbUrl: String = System.getenv("DB_URL") ?: defaultDbUrl(),
    val jwtSecret: String = System.getenv("JWT_SECRET") ?: ConfigCheck.DEV_SECRET,
    /** Komma-getrennte erlaubte Browser-Origins (nur nötig, wenn die Web-App von einer anderen Adresse kommt als die API). */
    val corsOrigins: List<String> = (System.getenv("CORS_ORIGINS") ?: "http://localhost:8080").split(',').map { it.trim() }.filter { it.isNotEmpty() },
    /** E-Mail-Adressen mit Admin-Rechten (kommagetrennt, ADMIN_EMAILS). Nur per Konfiguration, nie per Datenbank/Anfrage. */
    val adminEmails: Set<String> = (System.getenv("ADMIN_EMAILS") ?: "").split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet(),
    /** Startpasswort für Admin-Konten, die noch nicht existieren (öffentlich lässt sich eine Admin-Adresse nicht registrieren). */
    val adminInitialPassword: String? = System.getenv("ADMIN_INITIAL_PASSWORD")?.takeIf { it.isNotEmpty() },
    /** Ab so vielen verschiedenen Nutzern mit offener Meldung erscheint ein Produkt in der Admin-Warteschlange. */
    val reportThreshold: Int = System.getenv("REPORT_THRESHOLD")?.toIntOrNull()?.coerceAtLeast(1) ?: ReportRules.DEFAULT_THRESHOLD,
    /** Entwicklungsmodus: erlaubt den Standard-Schlüssel und localhost-CORS. Niemals im Internet betreiben. */
    val devMode: Boolean = System.getenv("DEV_MODE") == "true",
    /** Server steht hinter einem Reverse-Proxy (TLS-Terminierung): Client-IP aus X-Forwarded-For lesen. */
    val trustProxy: Boolean = System.getenv("TRUST_PROXY") == "true",
    /** HSTS senden (nur sinnvoll, wenn die Seite über HTTPS ausgeliefert wird). */
    val hsts: Boolean = System.getenv("HSTS")?.let { it == "true" } ?: (System.getenv("DEV_MODE") != "true"),
    /** Verzeichnis mit dem Web-App-Build (`:composeApp:wasmJsBrowserDistribution`), wird unter / ausgeliefert. */
    val webDir: String? = System.getenv("WEB_DIR")?.takeIf { it.isNotBlank() },
    val limits: RateLimits = RateLimits(),
    /** Redis-kompatibler Cache (DragonflyDB, Valkey, KeyDB, Redis): redis://host:6379 oder rediss://host:6379 (TLS). Leer = lokaler Speicher. */
    val cacheUrl: String? = System.getenv("CACHE_URL")?.takeIf { it.isNotBlank() },
    val cachePassword: String? = System.getenv("CACHE_PASSWORD")?.takeIf { it.isNotEmpty() },
    /** Zentraler Bildspeicher (S3-kompatibel, z. B. MinIO): S3_ENDPOINT, S3_BUCKET, S3_ACCESS_KEY, S3_SECRET_KEY, optional S3_REGION; MEDIA_PUBLIC_URL = Adresse, unter der Nutzer die Bilder direkt laden. */
    val s3Endpoint: String? = System.getenv("S3_ENDPOINT")?.takeIf { it.isNotBlank() },
    val s3Bucket: String? = System.getenv("S3_BUCKET")?.takeIf { it.isNotBlank() },
    val s3AccessKey: String? = System.getenv("S3_ACCESS_KEY")?.takeIf { it.isNotBlank() },
    val s3SecretKey: String? = System.getenv("S3_SECRET_KEY")?.takeIf { it.isNotBlank() },
    val s3Region: String = System.getenv("S3_REGION")?.takeIf { it.isNotBlank() } ?: "us-east-1",
    val mediaPublicUrl: String? = System.getenv("MEDIA_PUBLIC_URL")?.takeIf { it.isNotBlank() },
    /** Öffentliche Adresse der Anwendung (https://…): Basis der Links in E-Mails ("Passwort vergessen"). */
    val publicUrl: String? = System.getenv("PUBLIC_URL")?.takeIf { it.isNotBlank() },
)

fun main() {
    val config = ServerConfig()
    // Sicherheitsprüfung vor dem Start: im Produktionsmodus keine unsicheren Standardwerte
    val problems = ConfigCheck.problems(config)
    if (problems.isNotEmpty()) {
        if (!config.devMode) {
            System.err.println("FEHLER: unsichere Konfiguration – Start abgebrochen:\n" + problems.joinToString("\n") { " - $it" } + "\n(Nur für lokale Entwicklung: DEV_MODE=true)")
            kotlin.system.exitProcess(1)
        }
        problems.forEach { println("WARNUNG (DEV_MODE): $it") }
    }
    ConfigCheck.warnings(config).forEach { println("Hinweis: $it") }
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
    val cache = CacheFactory.create(config.cacheUrl, config.cachePassword)
    val db = Db(config.dbUrl)
    restrictDbFilePermissions(config.dbUrl)
    bootstrapAdmins(db, config)
    val store = ProductStore() // eigene Produktdatenbank (Stammdaten, Prüfstatus, Preis-Historie)
    val repo = OfferRepository(providers, resolver, local, store, imageDelayMs = if (local != null) 0 else 7_000)
    runBlocking { repo.start() }

    // KI-Prüfung über einen OpenAI-kompatiblen Endpunkt (z. B. DeepSeek) – nur wenn vollständig konfiguriert
    val verification = if (System.getenv("VERIFY") == "off") null else buildVerification(store, repo)
    verification?.start()

    // Zentraler Bildspeicher: Fotos werden einmal von der Quelle geholt und danach nur noch von dort ausgeliefert
    val objects: ObjectStore? = if (config.s3Endpoint != null && config.s3Bucket != null && config.s3AccessKey != null && config.s3SecretKey != null && config.mediaPublicUrl != null) {
        val client = S3Client(config.s3Endpoint, config.s3Bucket, config.s3AccessKey, config.s3SecretKey, config.s3Region)
        runCatching { runBlocking { client.ensureBucket(publicRead = true) } }.onFailure { println("WARNUNG: Bildspeicher-Bucket konnte nicht vorbereitet werden: ${it.message}") }
        store.mirrorOnly = true
        S3ObjectStore(client, config.mediaPublicUrl).also {
            ImageMirror(store, it, SafeImageFetcher(), onChange = { repo.reapplyStore() }).start(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO))
            println("Bildspeicher: ${config.s3Endpoint}/${config.s3Bucket} (öffentlich über ${config.mediaPublicUrl})")
        }
    } else null
    val admin = ProductAdmin(store, config.reportThreshold, objects)
    if (config.adminEmails.isEmpty()) println("Admin-Panel gesperrt: ADMIN_EMAILS nicht gesetzt") else println("Admin-Panel: /admin (${config.adminEmails.size} Admin-Konto/-Konten)")
    embeddedServer(Netty, configure = {
        connector { port = config.port; host = config.host }
        // Schutz vor langsamen/übergroßen Anfragen (Slowloris, riesige Header)
        requestReadTimeoutSeconds = 30; responseWriteTimeoutSeconds = 60
        maxInitialLineLength = 4096; maxHeaderSize = 16 * 1024
    }, module = { module(config, repo, db, store, admin, verification, cache, MailFactory.fromEnv()) }).start(wait = true)
}

/** Datenbankdatei nur für den Server-Benutzer lesbar machen (enthält Passwort-Hashes, E-Mail-Adressen). */
internal fun restrictDbFilePermissions(dbUrl: String) {
    val path = dbUrl.removePrefix("jdbc:sqlite:").substringBefore('?').takeIf { dbUrl.startsWith("jdbc:sqlite:") && !it.startsWith(":") && !it.startsWith("file:") } ?: return
    runCatching { java.nio.file.Files.setPosixFilePermissions(java.nio.file.Paths.get(path), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) }
}

private const val AUDIENCE = "veganmarket-app"
private val bcryptPermits = Semaphore(4) // bcrypt ist absichtlich teuer: parallele Hashes begrenzen (CPU-DoS)
private val DUMMY_HASH: String by lazy { BCrypt.withDefaults().hashToString(12, "dummy-password-for-timing".toCharArray()) }

internal suspend fun hashPassword(pw: String): String = bcryptPermits.withPermit { withContext(Dispatchers.Default) { BCrypt.withDefaults().hashToString(12, pw.toCharArray()) } }
internal suspend fun verifyPassword(pw: String, hash: String): Boolean =
    bcryptPermits.withPermit { withContext(Dispatchers.Default) { BCrypt.verifyer().verify(pw.toCharArray(), hash).verified } }

/** Legt fehlende Admin-Konten mit ADMIN_INITIAL_PASSWORD an. Admin-Adressen lassen sich öffentlich nicht registrieren (sonst könnte jemand sie vor dem Admin belegen). */
fun bootstrapAdmins(db: Db, config: ServerConfig) {
    // Notfall (alle Wiederherstellungsschlüssel verloren): Wer den Server betreibt, kann die 2FA eines Admins einmalig zurücksetzen.
    // ADMIN_RESET_2FA=<adresse> setzen, starten, anmelden, 2FA neu einrichten – danach die Variable entfernen.
    System.getenv("ADMIN_RESET_2FA")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { email ->
        val u = if (email in config.adminEmails) db.findUser(email) else null
        if (u == null) println("ADMIN_RESET_2FA: $email ist kein Admin-Konto – nichts getan.")
        else { db.disableTotp(u.id); db.bumpTokenVersion(u.id); println("WARNUNG: 2FA für Admin-Konto $email wurde per ADMIN_RESET_2FA zurückgesetzt. Beim nächsten Login neu einrichten und die Variable entfernen!") }
    }
    val pw = config.adminInitialPassword ?: return
    PasswordPolicy.validate(pw)?.let { println("FEHLER: ADMIN_INITIAL_PASSWORD ungültig ($it) – Admin-Konten nicht angelegt."); return }
    for (email in config.adminEmails) if (db.findUser(email) == null) {
        db.createUser(email, BCrypt.withDefaults().hashToString(12, pw.toCharArray()))
        println("Admin-Konto $email angelegt. Bitte nach der ersten Anmeldung das Passwort ändern und ADMIN_INITIAL_PASSWORD entfernen.")
    }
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

fun Application.module(config: ServerConfig, repo: OfferRepository, db: Db, store: ProductStore? = null, admin: ProductAdmin? = null, verification: VerificationService? = null, cache: Cache = MemoryCache(), mailer: Mailer? = null) {
    monitor.subscribe(io.ktor.server.application.ApplicationStopped) { cache.close() }
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; encodeDefaults = true }) }
    // Sicherheits-Header für alle Antworten
    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header("Server", "veganmarket") // keine Versionsangabe des Frameworks
        header("Referrer-Policy", "no-referrer")
        header("X-Frame-Options", "DENY")
        header("Cross-Origin-Opener-Policy", "same-origin")
        header("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()")
        if (config.hsts) header("Strict-Transport-Security", "max-age=31536000; includeSubDomains")
    }
    // Anfragen über 128 KB werden abgewiesen (die größten legitimen Bodys sind Zutatenlisten/Meldungen)
    // Nur der Bild-Upload der Admins darf größer sein; dort begrenzt die Route selbst auf 3 MB (Content-Length + gedeckeltes Lesen)
    install(RequestBodyLimit) { bodyLimit { call -> if (call.request.local.uri.substringBefore('?').endsWith("/images/upload")) Long.MAX_VALUE else 128L * 1024 } }
    install(CORS) {
        config.corsOrigins.forEach { allowHost(it.removePrefix("http://").removePrefix("https://"), listOf("http", "https")) }
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowMethod(HttpMethod.Put); allowMethod(HttpMethod.Delete); allowMethod(HttpMethod.Post)
    }
    install(StatusPages) {
        exception<AdminException> { call, e -> call.respond(HttpStatusCode.fromValue(e.status), ErrorResponse(e.code.replace('_', ' '), e.code)) }
        exception<PayloadTooLargeException> { call, _ -> call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponse("Request too large", "payload_too_large")) }
        // Kaputtes JSON/falsche Typen sind ein Fehler des Aufrufers (400), kein Serverfehler
        exception<io.ktor.server.request.ContentTransformationException> { call, _ -> call.respond(HttpStatusCode.UnsupportedMediaType, ErrorResponse("Unsupported content type", "unsupported_media_type")) }
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest, ErrorResponse("Bad request", "bad_request")) }
        exception<Throwable> { call, e ->
            call.application.environment.log.error("Unbehandelter Fehler", e)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Internal error", "internal"))
        }
    }
    val algorithm = Algorithm.HMAC256(config.jwtSecret)
    install(Authentication) {
        jwt("auth") {
            verifier(JWT.require(algorithm).withIssuer(ISSUER).withAudience(AUDIENCE).build())
            validate { c ->
                val uid = c.payload.subject?.toLongOrNull() ?: return@validate null
                // Token ist nur gültig, solange die Token-Version des Kontos passt (Passwortwechsel/"überall abmelden"/Löschen widerrufen sie)
                val tv = c.payload.getClaim("tv").asInt()
                if (tv != null && db.tokenVersion(uid) == tv) JWTPrincipal(c.payload) else null
            }
        }
    }

    /** [mfa]: Sitzung wurde mit einem zweiten Faktor bestätigt (Admin-API verlangt das). */
    fun token(userId: Long, version: Int = db.tokenVersion(userId) ?: 0, mfa: Boolean = false): String = JWT.create().withIssuer(ISSUER).withAudience(AUDIENCE)
        .withSubject(userId.toString()).withClaim("tv", version).withClaim("mfa", mfa).withIssuedAt(Date())
        .withExpiresAt(Date(System.currentTimeMillis() + 14L * 24 * 3600 * 1000)).sign(algorithm)

    // Zwischen-Token nach korrektem Passwort, solange der zweite Faktor aussteht: 5 Minuten, eigene Zielgruppe (kein Zugriff auf die API)
    fun mfaToken(userId: Long, version: Int): String = JWT.create().withIssuer(ISSUER).withAudience(MFA_AUDIENCE)
        .withSubject(userId.toString()).withClaim("tv", version).withIssuedAt(Date()).withExpiresAt(Date(System.currentTimeMillis() + 5 * 60_000)).sign(algorithm)
    val mfaVerifier = JWT.require(algorithm).withIssuer(ISSUER).withAudience(MFA_AUDIENCE).build()
    val authCtx = AuthContext(db, config, mailer, cache, config.jwtSecret, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO),
        issueToken = { u, v, m -> token(u, v, m) }, issueMfaToken = ::mfaToken,
        readMfaToken = { t -> runCatching { mfaVerifier.verify(t) }.getOrNull() },
        hashPassword = ::hashPassword, verifyPassword = ::verifyPassword)

    val lim = config.limits
    // Mit geteiltem Cache (DragonflyDB/Valkey/Redis) gelten alle Grenzen über alle Instanzen hinweg, sonst je Prozess
    val apiLimiter = makeLimiter(cache, "api", lim.apiPerIpPerMinute, 60_000)
    val loginIpFailures = makeLimiter(cache, "login-ip", lim.loginFailuresPerIp, lim.loginFailuresPerIpWindowMs)
    val loginEmailFailures = makeLimiter(cache, "login-mail", lim.loginFailuresPerEmail, lim.loginFailuresPerEmailWindowMs)
    val registerLimiter = makeLimiter(cache, "register", lim.registrationsPerIpPerHour, 3_600_000)
    val passwordLimiter = makeLimiter(cache, "password", lim.passwordChangesPerHour, 3_600_000)
    val transfers = TransferStore(cache)
    val transferCreateLimiter = makeLimiter(cache, "transfer-new", 10, 3_600_000)
    val transferPickupLimiter = makeLimiter(cache, "transfer-get", 10, 60_000)       // je IP
    val transferGlobalMisses = makeLimiter(cache, "transfer-miss", 300, 60_000)        // alle Fehlversuche zusammen: bremst verteiltes Raten
    val apiJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    /** Zählt hoch, sobald ein Admin etwas ändert: Teil der Cache-Schlüssel, so ist nach einer Änderung nichts Veraltetes mehr im Cache. */
    suspend fun epoch() = cache.count("epoch:admin")
    suspend fun io.ktor.server.application.ApplicationCall.tooMany(retryAfter: Long) {
        response.header("Retry-After", retryAfter.toString())
        respond(HttpStatusCode.TooManyRequests, ErrorResponse("Too many requests, please wait", "too_many_requests"))
    }

    routing {
        // Admin-Oberfläche: statische Seite, die nur die Admin-API aufruft (Anmeldung wie sonst, Rechte prüft der Server)
        route("/admin") {
            intercept(ApplicationCallPipeline.Plugins) {
                call.response.headers.append("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' https: data:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
                call.response.headers.append("Cache-Control", "no-store")
            }
            staticResources("/", "admin")
        }

        // Web-App (Compose/Wasm) aus WEB_DIR, falls konfiguriert: gleiche Herkunft wie die API, daher kein CORS nötig
        config.webDir?.let { dir ->
            val root = java.io.File(dir)
            if (root.isDirectory) route("/") {
                intercept(ApplicationCallPipeline.Plugins) {
                    // Source-Maps verraten den Quelltext und gehören nicht in die Produktion
                    if (call.request.local.uri.substringBefore('?').endsWith(".map")) { call.respond(HttpStatusCode.NotFound); finish(); return@intercept }
                    call.response.headers.append("Content-Security-Policy",
                        "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; style-src 'self' 'unsafe-inline'; img-src 'self' https: data: blob:; " +
                            "connect-src 'self' https:; font-src 'self' data:; worker-src 'self' blob:; object-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
                }
                staticFiles("/", root) { default("index.html") }
            } else println("WARNUNG: WEB_DIR=$dir ist kein Verzeichnis – Web-App wird nicht ausgeliefert.")
        }

        // Hochgeladene Produktbilder (öffentlich, unveränderlich, kein Ausführen: nosniff + Sandbox-CSP)
        admin?.let { adm ->
            get("/media/{hash}") {
                val hash = call.parameters["hash"].orEmpty()
                if (!Regex("[0-9a-f]{64}").matches(hash)) return@get call.respond(HttpStatusCode.NotFound)
                // Cache: Bilder aus der Datenbank sind schwer; Schlüssel enthält die Admin-Version (Löschen/Austauschen wirkt sofort)
                val ck = "media:${epoch()}:$hash"
                val m = cache.get(ck)?.let { b -> val tl = b[0].toInt(); b.copyOfRange(1, 1 + tl).toString(Charsets.US_ASCII) to b.copyOfRange(1 + tl, b.size) }
                    ?: adm.media(hash)?.also { (type, data) -> val t = type.toByteArray(Charsets.US_ASCII); cache.set(ck, byteArrayOf(t.size.toByte()) + t + data, 3_600_000) }
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.response.header("Cache-Control", "public, max-age=31536000, immutable")
                call.response.header("X-Content-Type-Options", "nosniff")
                call.response.header("Content-Security-Policy", "default-src 'none'; sandbox")
                call.respondBytes(m.second, ContentType.parse(m.first))
            }
        }

        route("/api") {
            // Allgemeines Limit je IP gegen Überlastung/Scraping
            intercept(ApplicationCallPipeline.Plugins) {
                val ip = call.clientIp(config.trustProxy)
                if (!apiLimiter.tryAcquire(ip)) { call.tooMany(apiLimiter.retryAfterSeconds(ip)); finish() }
                if (call.request.local.uri.startsWith("/api/me") || call.request.local.uri.startsWith("/api/admin") || call.request.local.uri.startsWith("/api/auth") || call.request.local.uri.startsWith("/api/transfer"))
                    call.response.headers.append("Cache-Control", "no-store")
            }
            get("/health") { call.respond(mapOf("status" to "ok")) }

            // Öffentlich: Gast-Liste per 6-stelligem Code auf ein anderes Gerät übertragen (5 Minuten gültig, einmalig)
            route("/transfer") {
                post {
                    val ip = call.clientIp(config.trustProxy)
                    if (!transferCreateLimiter.tryAcquire(ip)) return@post call.tooMany(transferCreateLimiter.retryAfterSeconds(ip))
                    val req = call.receive<TransferRequest>()
                    val code = transfers.put(req.items) ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid list", "invalid_list"))
                    call.respond(HttpStatusCode.Created, TransferCreated(code, transfers.ttlSeconds))
                }
                get("/{code}") {
                    val ip = call.clientIp(config.trustProxy)
                    if (!transferPickupLimiter.tryAcquire(ip)) return@get call.tooMany(transferPickupLimiter.retryAfterSeconds(ip))
                    if (transferGlobalMisses.isLimited("all")) return@get call.tooMany(30)
                    val items = transfers.take(call.parameters["code"].orEmpty())
                    if (items == null) { transferGlobalMisses.tryAcquire("all"); call.respond(HttpStatusCode.NotFound, ErrorResponse("Code invalid or expired", "transfer_not_found")) }
                    else call.respond(TransferPayload(items))
                }
            }

            // Öffentlich: Produktdetails mit Prüfstatus je Feld und Preis-Historie
            get("/products/{id}") {
                val id = call.parameters["id"]?.toLongOrNull()
                val ck = id?.let { "product:${epoch()}:$it" }
                val cached = ck?.let { cache.get(it) }
                if (cached != null) return@get call.respondBytes(cached, ContentType.Application.Json)
                val d = id?.takeIf { admin?.isArchived(it) != true }?.let { store?.detail(it) }
                if (d == null) call.respond(HttpStatusCode.NotFound, ErrorResponse("Product not found", "product_not_found"))
                else {
                    val bytes = apiJson.encodeToString(ProductDetail.serializer(), d).toByteArray()
                    cache.set(ck!!, bytes, 20_000) // kurz: KI-Prüfung/Import ändern Produkte ohne Admin-Aktion
                    call.respondBytes(bytes, ContentType.Application.Json)
                }
            }

            // Öffentlich: Gäste sehen Angebote und können Modi nutzen, aber nichts speichern.
            get("/offers") {
                val q = call.request.queryParameters
                val mode = q["mode"]?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() } ?: ViewMode.ALL
                val unclear = q["showUnclear"] == "true"
                val retailers = q["retailers"]?.take(200)?.split(',')?.mapNotNull { runCatching { Retailer.valueOf(it) }.getOrNull() }?.toSet().orEmpty()
                val search = q["q"]?.trim()?.take(100)?.lowercase().orEmpty()

                // Antworten für gleiche Filter 60 s teilen; der Schlüssel enthält die Prüfsumme der Angebote (ändert sich bei jeder Änderung)
                // Nur Abfragen ohne Freitext cachen: sonst könnte jemand den Cache mit beliebigen Suchbegriffen fluten (und Zähler verdrängen)
                val cacheable = search.isEmpty()
                val canonical = "${repo.version}|${repo.generatedAt}|$mode|$unclear|${retailers.map { it.name }.sorted()}|$search"
                val ck = "offers:" + java.security.MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray()).joinToString("") { "%02x".format(it) }
                if (cacheable) cache.get(ck)?.let { return@get call.respondBytes(it, ContentType.Application.Json) }
                var list = repo.offers
                if (retailers.isNotEmpty()) list = list.filter { it.retailer in retailers }
                if (search.isNotEmpty()) list = list.filter { search in it.title.lowercase() || search in (it.brand ?: "").lowercase() }
                val (visible, hidden) = ModeFilter.apply(list, mode, unclear)
                val bytes = apiJson.encodeToString(OffersResponse.serializer(), OffersResponse(visible, hidden, repo.generatedAt)).toByteArray()
                if (cacheable) cache.set(ck, bytes, 60_000)
                call.respondBytes(bytes, ContentType.Application.Json)
            }

            route("/auth") {
                post("/register") {
                    val ip = call.clientIp(config.trustProxy)
                    if (!registerLimiter.tryAcquire(ip)) return@post call.tooMany(registerLimiter.retryAfterSeconds(ip))
                    val req = call.receive<AuthRequest>()
                    val email = req.email.trim().lowercase()
                    if (!EMAIL.matches(email)) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid email address", "invalid_email"))
                    PasswordPolicy.validate(req.password)?.let { code ->
                        return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse(if (code == "password_short") "Password must be at least ${PasswordPolicy.MIN_CHARS} characters" else "Password is too long", code))
                    }
                    // Admin-Adressen sind reserviert: gleiche Antwort wie "bereits registriert" (verrät nichts über die Konfiguration)
                    if (email in config.adminEmails) return@post call.respond(HttpStatusCode.Conflict, ErrorResponse("Email already registered", "email_taken"))
                    val id = db.createUser(email, hashPassword(req.password))
                        ?: return@post call.respond(HttpStatusCode.Conflict, ErrorResponse("Email already registered", "email_taken"))
                    call.respond(AuthResponse(token(id), email))
                }
                post("/login") {
                    val ip = call.clientIp(config.trustProxy)
                    val req = call.receive<AuthRequest>()
                    val email = req.email.trim().lowercase().take(254)
                    // Bereits gesperrt (zu viele Fehlversuche)? Dann nicht einmal mehr prüfen.
                    if (loginIpFailures.isLimited(ip)) return@post call.tooMany(loginIpFailures.retryAfterSeconds(ip))
                    if (loginEmailFailures.isLimited(email)) return@post call.tooMany(loginEmailFailures.retryAfterSeconds(email))
                    val user = db.findUser(email)
                    // Auch bei unbekannter Adresse ein bcrypt-Vergleich: gleiche Antwortzeit, keine Konto-Erkennung über die Laufzeit
                    val ok = verifyPassword(req.password.take(256), user?.passwordHash ?: DUMMY_HASH) && user != null
                    if (!ok) {
                        loginIpFailures.tryAcquire(ip); loginEmailFailures.tryAcquire(email)
                        securityLog.warn("Anmeldung fehlgeschlagen ip={} konto={}", ip, ProductAdmin.maskEmail(email))
                        return@post call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Wrong email or password", "bad_credentials"))
                    }
                    loginEmailFailures.reset(email)
                    // Konto mit 2FA: noch kein Zugriffs-Token, erst nach dem zweiten Faktor (POST /api/auth/mfa)
                    if (db.totp(user!!.id)?.enabled == true) return@post call.respond(AuthResponse("", email, mfaRequired = true, mfaToken = mfaToken(user.id, db.tokenVersion(user.id) ?: 0)))
                    call.respond(AuthResponse(token(user.id), email))
                }
                authExtraRoutes(authCtx, { it.clientIp(config.trustProxy) }) { c, s -> c.tooMany(s) }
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
                if (admin != null && store != null) adminRoutes(db, config.adminEmails, admin, repo, store, verification, cache)

                route("/me") {
                    twoFactorRoutes(authCtx) { c, s -> c.tooMany(s) }
                    get("/profile") { call.respond(mapOf("email" to (db.userEmail(call.uid()) ?: ""))) }
                    get("/settings") { call.respond(db.settings(call.uid())) }
                    put("/settings") { db.saveSettings(call.uid(), call.receive<UserSettings>()); call.respond(HttpStatusCode.NoContent) }

                    // Konto: Passwort ändern (alle anderen Geräte werden abgemeldet), überall abmelden, Konto löschen
                    post("/password") {
                        val uid = call.uid()
                        if (!passwordLimiter.tryAcquire("u$uid")) return@post call.tooMany(passwordLimiter.retryAfterSeconds("u$uid"))
                        val r = call.receive<ChangePasswordRequest>()
                        val email = db.userEmail(uid) ?: return@post call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Sign in required", "unauthorized"))
                        val user = db.findUser(email)
                        if (user == null || !verifyPassword(r.currentPassword.take(256), user.passwordHash))
                            return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("Wrong password", "bad_credentials"))
                        PasswordPolicy.validate(r.newPassword)?.let { code ->
                            return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse(if (code == "password_short") "Password must be at least ${PasswordPolicy.MIN_CHARS} characters" else "Password is too long", code))
                        }
                        val version = db.setPassword(uid, hashPassword(r.newPassword))
                        call.respond(AuthResponse(token(uid, version, call.principal<JWTPrincipal>()!!.payload.getClaim("mfa").asBoolean() == true), email)) // neues Token für dieses Gerät, alle alten sind ungültig
                    }
                    post("/logout-all") { db.bumpTokenVersion(call.uid()); call.respond(HttpStatusCode.NoContent) }
                    delete {
                        val uid = call.uid()
                        if (!passwordLimiter.tryAcquire("u$uid")) return@delete call.tooMany(passwordLimiter.retryAfterSeconds("u$uid"))
                        val r = call.receive<DeleteAccountRequest>()
                        val user = db.userEmail(uid)?.let { db.findUser(it) }
                        if (user == null || !verifyPassword(r.password.take(256), user.passwordHash))
                            return@delete call.respond(HttpStatusCode.Forbidden, ErrorResponse("Wrong password", "bad_credentials"))
                        db.deleteUser(uid); call.respond(HttpStatusCode.NoContent)
                    }

                    get("/favorites") { call.respond(db.favorites(call.uid())) }
                    put("/favorites/{offerId}") {
                        val id = call.parameters["offerId"]!!
                        if (id.isBlank() || id.length > Db.MAX_ID_LENGTH) return@put call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid id", "invalid_id"))
                        if (!db.addFavorite(call.uid(), id)) return@put call.respond(HttpStatusCode.Conflict, ErrorResponse("Limit reached", "limit_reached"))
                        call.respond(HttpStatusCode.NoContent)
                    }
                    delete("/favorites/{offerId}") { db.removeFavorite(call.uid(), call.parameters["offerId"]!!.take(Db.MAX_ID_LENGTH)); call.respond(HttpStatusCode.NoContent) }

                    fun withOffer(i: ShoppingItem) = i.offer ?: i.offerId?.let { id -> repo.offers.firstOrNull { it.id == id } }?.let { i.copy(offer = it) } ?: i
                    get("/shopping") { call.respond(db.shopping(call.uid()).map(::withOffer)) }
                    post("/shopping") {
                        val n = call.receive<NewShoppingItem>()
                        if (n.text.isBlank() || n.text.length > 255 || (n.offerId?.length ?: 0) > Db.MAX_ID_LENGTH) return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid text", "invalid_text"))
                        val item = db.addShopping(call.uid(), n.text.trim(), n.offerId) ?: return@post call.respond(HttpStatusCode.Conflict, ErrorResponse("Limit reached", "limit_reached"))
                        call.respond(HttpStatusCode.Created, withOffer(item))
                    }
                    post("/shopping/{id}/toggle") {
                        val id = call.parameters["id"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid id", "invalid_id"))
                        call.respond(if (db.toggleShopping(call.uid(), id)) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
                    }
                    delete("/shopping/{id}") {
                        val id = call.parameters["id"]?.toLongOrNull() ?: return@delete call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid id", "invalid_id"))
                        db.deleteShopping(call.uid(), id); call.respond(HttpStatusCode.NoContent)
                    }
                }
            }
        }
    }
}

private val EMAIL = Regex("^[^@\\s]{1,64}@[^@\\s]{1,190}\\.[^@\\s.]{2,}$")
