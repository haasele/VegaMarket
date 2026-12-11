rootProject.name = "veganmarket"

pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":shared", ":server", ":composeApp")

// Android wird nur gebaut, wenn ein Android-SDK gefunden wird (ANDROID_HOME/ANDROID_SDK_ROOT oder sdk.dir in local.properties).
// So bleiben Server-, Web- und Docker-Builds ohne SDK lauffähig. Mit NO_ANDROID=1 lässt sich Android abschalten.
run {
    val fromProps = File(rootDir, "local.properties").takeIf { it.exists() }?.readLines()?.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter("=")?.trim()
    val sdk = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT") ?: fromProps
    gradle.extra["androidEnabled"] = System.getenv("NO_ANDROID") != "1" && sdk != null && File(sdk).isDirectory
}
