// Type-checks the framework-only parts of :app (telecom, keystore, speech, audio) against the
// Android 16 framework jar that Robolectric publishes on Maven Central, and runs the app's
// KeystoreManager JVM test. Used where the Android SDK / Google Maven are unavailable.
//   gradle -p tools/verify-android-subset test
pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "verify-android-subset"
