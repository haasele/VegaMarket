import com.android.build.api.dsl.ApplicationExtension
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

val androidEnabled = gradle.extra["androidEnabled"] == true
if (androidEnabled) apply(plugin = "com.android.application")
// iOS-Ziele nur auf einem Mac (Kotlin/Native-iOS braucht Xcode); -PenableIos=true erzwingt sie zum Prüfen der Konfiguration
val iosEnabled = System.getProperty("os.name").startsWith("Mac") || findProperty("enableIos") == "true"

kotlin {
    jvm("desktop")
    if (androidEnabled) androidTarget { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    if (iosEnabled) listOf(iosX64(), iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework { baseName = "ComposeApp"; isStatic = true } // wird von iosApp/ (Xcode) eingebunden
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("composeApp")
        browser {
            commonWebpackConfig { outputFileName = "composeApp.js" }
        }
        binaries.executable()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))
            implementation("org.jetbrains.compose.runtime:runtime:${libs.versions.compose.get()}")
            implementation("org.jetbrains.compose.foundation:foundation:${libs.versions.compose.get()}")
            implementation("org.jetbrains.compose.material3:material3:1.10.0-alpha05")
            implementation(libs.lucide)
            implementation(libs.coil.compose)
            implementation(libs.coil.network)
            implementation("org.jetbrains.compose.ui:ui:${libs.versions.compose.get()}")
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.client.serialization.json)
        }
        val desktopMain by getting {
            dependencies {
                implementation("org.jetbrains.compose.desktop:desktop-jvm:${libs.versions.compose.get()}")
                implementation(libs.kotlinx.coroutines.swing)
                implementation(libs.ktor.client.cio)
            }
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        if (iosEnabled) {
            // iosMain entsteht aus der Standard-Hierarchie; matching vermeidet einen Fehler, falls es auf diesem Rechner nicht angelegt wird
            sourceSets.matching { it.name == "iosMain" }.configureEach { dependencies { implementation(libs.ktor.client.darwin) } }
        }
        if (androidEnabled) {
            sourceSets.getByName("androidMain").dependencies {
                implementation(libs.androidx.activity.compose)
                implementation(libs.ktor.client.okhttp)
                implementation(libs.kotlinx.coroutines.android)
                implementation(libs.androidx.security.crypto) // Token verschlüsselt im Android Keystore
            }
        }
    }
}

// ---- Android: ./gradlew :composeApp:assembleDebug (Emulator, Server auf dem Host) bzw.
//      ./gradlew :composeApp:assembleRelease -PapiBaseUrl=https://veganmarket.example.com (Store-Build)
if (androidEnabled) {
    val apiBaseUrl = (findProperty("apiBaseUrl") as String?)?.trimEnd('/')
    extensions.configure<ApplicationExtension>("android") {
        namespace = "dev.haasele.veganmarket"
        compileSdk = 35
        defaultConfig {
            applicationId = "dev.haasele.veganmarket"
            minSdk = 26
            targetSdk = 35
            versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 1
            versionName = (findProperty("versionName") as String?) ?: "0.1.0"
        }
        buildFeatures { buildConfig = true }
        compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
        packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
        // Signierung nur, wenn die Schlüsseldaten per Umgebung kommen (nie im Repo): VM_KEYSTORE, VM_KEYSTORE_PASSWORD, VM_KEY_ALIAS, VM_KEY_PASSWORD
        val keystore = System.getenv("VM_KEYSTORE")
        if (keystore != null) signingConfigs.create("release") {
            storeFile = file(keystore); storePassword = System.getenv("VM_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("VM_KEY_ALIAS"); keyPassword = System.getenv("VM_KEY_PASSWORD")
        }
        buildTypes {
            debug {
                // Emulator erreicht den Rechner unter 10.0.2.2 (Klartext-HTTP nur für diese Debug-Variante erlaubt, siehe src/debug/)
                buildConfigField("String", "API_BASE_URL", "\"${apiBaseUrl ?: "http://10.0.2.2:8081"}\"")
            }
            release {
                buildConfigField("String", "API_BASE_URL", "\"${apiBaseUrl ?: "https://invalid.example"}\"")
                if (keystore != null) signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    // Ein Release-Build ohne Server-Adresse wäre unbrauchbar: abbrechen statt eine falsche Adresse einzubauen
    afterEvaluate {
        tasks.matching { it.name.matches(Regex("(assemble|bundle|package)Release.*")) }.configureEach {
            doFirst { if (apiBaseUrl == null || !apiBaseUrl.startsWith("https://")) throw GradleException("Release-Build braucht eine HTTPS-Adresse: -PapiBaseUrl=https://dein-server.example") }
        }
    }
}

compose.desktop {
    application {
        mainClass = "dev.haasele.veganmarket.app.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "VeganMarket"
            packageVersion = "1.0.0"
        }
    }
}
