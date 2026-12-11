import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
}

val androidEnabled = gradle.extra["androidEnabled"] == true
if (androidEnabled) apply(plugin = "com.android.library")
// iOS-Ziele nur auf einem Mac (Kotlin/Native-iOS braucht Xcode); -PenableIos=true erzwingt sie zum Prüfen der Konfiguration
val iosEnabled = System.getProperty("os.name").startsWith("Mac") || findProperty("enableIos") == "true"

kotlin {
    jvm()
    if (androidEnabled) androidTarget { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    if (iosEnabled) { iosX64(); iosArm64(); iosSimulatorArm64() }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

if (androidEnabled) {
    extensions.configure<LibraryExtension>("android") {
        namespace = "dev.haasele.veganmarket.shared"
        compileSdk = 35
        defaultConfig { minSdk = 26 }
        compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    }
}
