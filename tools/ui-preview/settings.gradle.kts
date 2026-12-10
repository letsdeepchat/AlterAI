// Pinned to Compose Multiplatform 1.5.12 (Maven Central only; 1.6+ pulls androidx artifacts from
// Google Maven). The shared UI code deliberately avoids Material3 APIs newer than 1.1 for this reason.
// Renders the app's real Compose screens (presentation/ui/**, pure Compose) on the JVM via
// Compose Multiplatform Desktop and writes PNGs to docs/screenshots. Not part of the APK.
//   gradle -p tools/ui-preview run
pluginManagement { repositories { gradlePluginPortal(); mavenCentral(); google() } }
dependencyResolutionManagement { repositories { mavenCentral(); google() } }
rootProject.name = "ui-preview"
