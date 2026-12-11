plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    application
}

application {
    mainClass.set("dev.haasele.veganmarket.server.ApplicationKt")
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":shared"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.auth.jwt)
    implementation(libs.ktor.server.cors)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.body.limit)
    implementation(libs.ktor.server.default.headers)
    implementation(libs.ktor.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.sqlite.jdbc)
    implementation(libs.bcrypt)
    implementation(libs.lettuce) // Redis-Protokoll-Client: Valkey, DragonflyDB, Redis, KeyDB
    implementation(libs.zxing) // QR-Code für die 2FA-Einrichtung
    implementation(libs.jakarta.mail) // SMTP für Passwort-Zurücksetzen-E-Mails
    implementation(libs.okhttp) // Seitenabruf mit Prüfung der tatsächlich verbundenen IP (SSRF-Schutz)
    implementation(libs.logback)

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(kotlin("test"))
}

// Lokalen Open-Food-Facts-Katalog anlegen/aktualisieren:
//   gradle :server:importOff [-PoffSource=<URL|Datei>] [-PoffDb=off-catalog.db]
tasks.register<JavaExec>("importOff") {
    group = "application"
    description = "Importiert deutsche Produkte aus dem Open-Food-Facts-Dump in eine lokale SQLite-Datenbank"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("dev.haasele.veganmarket.server.OffCatalogKt")
    args(
        (findProperty("offSource") as String?) ?: "",
        (findProperty("offDb") as String?) ?: "off-catalog.db",
    )
}
