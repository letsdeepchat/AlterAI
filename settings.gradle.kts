pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "AlterCallAI"
include(":core")
include(":app")
// Play install-time asset pack with the Kokoro/Piper models; exists only after tools/fetch_tts_models.sh.
if (file("tts_assets/src/main/assets/tts").isDirectory) include(":tts_assets")
