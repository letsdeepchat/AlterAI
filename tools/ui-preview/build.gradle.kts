plugins {
    kotlin("jvm") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("org.jetbrains.compose") version "1.9.3"
    application
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
    }
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

sourceSets {
    main {
        kotlin.srcDirs(
            "src/main/kotlin",
            "../../core/src/main/kotlin",
            "../../app/src/main/java/com/altercall/presentation/ui",
        )
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(compose.ui)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
}

application { mainClass.set("RenderKt") }

tasks.named<JavaExec>("run") {
    workingDir = rootDir
    args(file("../../docs/screenshots").absolutePath)
    jvmArgs("-Djava.awt.headless=true", "-Dskiko.renderApi=SOFTWARE")
}
// Compose Multiplatform 1.9 matches the app's Compose BOM 2025.10 (Compose 1.9), so the shared UI
// code can use the same Material3 / foundation APIs as the app (e.g. TextAutoSize).
