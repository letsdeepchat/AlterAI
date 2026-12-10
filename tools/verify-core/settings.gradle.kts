// Verification-only build: compiles and tests the pure-Kotlin :core module without the
// Android Gradle Plugin. Used in CI sandboxes that can't reach dl.google.com.
//   gradle -p tools/verify-core :core:test
dependencyResolutionManagement {
    repositories { mavenCentral() }
    versionCatalogs { create("libs") { from(files("../../gradle/libs.versions.toml")) } }
}
pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }
rootProject.name = "verify-core"
include(":core")
project(":core").projectDir = file("../../core")
