plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// ─── Neural TTS (sherpa-onnx + Kokoro/Piper) ─────────────────────────────────────────────
// Nothing here downloads anything. tools/fetch_tts_models.sh (run once on a dev/CI machine)
// places the engine in third_party/sherpa-onnx/ and the models in tts_assets/. Without them the
// app builds with a stub backend and speaks with the system voice (silent fallback).
val sherpaDir = rootProject.file("third_party/sherpa-onnx")
val sherpaAar = File(sherpaDir, "sherpa-onnx.aar")
val sherpaSrc = File(sherpaDir, "kotlin-api")           // fallback layout: Tts.kt + jniLibs/
val hasSherpa = sherpaAar.isFile || File(sherpaSrc, "Tts.kt").isFile
val ttsAssets = rootProject.file("tts_assets/src/main/assets")
val hasTtsModels = File(ttsAssets, "tts").isDirectory
// -PbundleTtsModels=true → models inside the APK (sideload builds). Default: Play fast-follow asset pack (1.2.0).
val bundleTtsModels = (findProperty("bundleTtsModels") as String?)?.toBoolean() ?: false
// -Pabis=arm64-v8a → smaller sideload APK. Default: every ABI the native deps ship.
val abiList = (findProperty("abis") as String?)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

android {
    namespace = "com.altercall"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.callion.app"   // Play package name; the Kotlin code keeps the internal com.altercall namespace
        minSdk = 29          // RoleManager (ROLE_CALL_SCREENING / ROLE_DIALER) is API 29+
        targetSdk = 36
        // Every Play upload needs a higher versionCode: ./gradlew :app:bundleRelease -PversionCode=2 -PversionName=1.0.1
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 12
        versionName = (findProperty("versionName") as String?) ?: "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
        if (abiList.isNotEmpty()) ndk { abiFilters += abiList }
        buildConfigField("boolean", "SHERPA_BUNDLED", hasSherpa.toString())
    }

    sourceSets["main"].apply {
        java.srcDir(if (hasSherpa) "src/sherpa/java" else "src/sherpaStub/java")
        if (!sherpaAar.isFile && hasSherpa) {
            java.srcDir(sherpaSrc)
            jniLibs.srcDir(File(sherpaDir, "jniLibs"))
        }
        if (hasTtsModels && bundleTtsModels) assets.srcDir(ttsAssets)
    }
    if (hasTtsModels && !bundleTtsModels) assetPacks += ":tts_assets"

    signingConfigs {
        // CI/local release signing comes from env vars; never commit keystores.
        create("release") {
            val ks = System.getenv("ALTERCALL_KEYSTORE")
            if (ks != null) {
                storeFile = file(ks)
                storePassword = System.getenv("ALTERCALL_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ALTERCALL_KEY_ALIAS")
                keyPassword = System.getenv("ALTERCALL_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (System.getenv("ALTERCALL_KEYSTORE") != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        // LiteRT mmaps its model; sherpa-onnx reads .onnx / voices.bin through AssetManager.
        // Stored uncompressed so neither has to inflate 80–300 MB into RAM.
        noCompress += listOf("tflite", "onnx", "bin")
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/LICENSE*")
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true   // Robolectric
    }
    lint {
        // Fail the build if anyone ever adds INTERNET or an SMS permission.
        fatal += setOf("MissingPermission")
        checkReleaseBuilds = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(project(":core"))
    if (sherpaAar.isFile) implementation(files(sherpaAar)) // k2-fsa/sherpa-onnx Android AAR (Kotlin API + JNI)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.androidx.sqlite.ktx)
    implementation(libs.sqlcipher.android)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    // 1.2.0: finds the fast-follow voice pack Play downloads after install. Talks to the Play Store app over IPC;
    // adds no INTERNET permission (checked in the merged manifest).
    implementation(libs.play.asset.delivery.ktx)
    implementation(libs.androidx.biometric)
    implementation(libs.litert)

    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    // Robolectric + Compose UI tests run on the JVM (no emulator needed): see presentation/ tests.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.truth)
}
