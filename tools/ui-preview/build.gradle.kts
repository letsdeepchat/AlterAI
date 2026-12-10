plugins {
    kotlin("jvm") version "1.9.22"
    id("org.jetbrains.compose") version "1.5.12"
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
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")
}

application { mainClass.set("RenderKt") }

tasks.named<JavaExec>("run") {
    workingDir = rootDir
    args(file("../../docs/screenshots").absolutePath)
    jvmArgs("-Djava.awt.headless=true", "-Dskiko.renderApi=SOFTWARE")
}
