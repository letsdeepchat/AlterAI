plugins { kotlin("jvm") version "2.2.21" }

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

val app = "../../app/src/main/java/com/altercall"
sourceSets {
    main {
        kotlin.srcDir("src/main/kotlin")
        kotlin.srcDir("../../core/src/main/kotlin")
        kotlin.srcDirs(files(
            "$app/security/KeystoreManager.kt", "$app/security/PrivacyAuditor.kt",
            "$app/telecom/CallAudioRouter.kt", "$app/telecom/Ringer.kt", "$app/telecom/CallSignalsMapper.kt",
            "$app/telecom/RoleHelper.kt", "$app/telecom/OutgoingCalls.kt",
            "$app/ai/OfflineSpeech.kt", "$app/ai/VoiceActivityDetector.kt",
            "$app/data/repository/ContactsLookup.kt",
            "$app/ai/tts/NeuralTtsEngine.kt",
        ).map { it.parentFile }.distinct())
        kotlin.srcDir("../../app/src/sherpaStub/java")
        kotlin.include("com/altercall/domain/**", "com/altercall/ai/FeatureExtractor.kt", "com/altercall/ai/BurstDetector.kt",
            "com/altercall/ai/SpamRiskEngine.kt", "com/altercall/ai/IntentClassifier.kt", "com/altercall/ai/ScreeningStateMachine.kt",
            "com/altercall/ai/LiveScreeningState.kt", "com/altercall/security/crypto/**",
            "com/altercall/ai/sms/**", "com/altercall/ai/tts/TtsTierPolicy.kt", "com/altercall/ai/tts/VoiceCatalog.kt",
            "com/altercall/ai/tts/SentenceChunker.kt", "**/VoiceOutput.kt", "**/PcmStreamPlayer.kt", "**/SherpaBackend.kt",
            "**/SherpaBackendFactory.kt", "**/TtsModelStore.kt", "**/NeuralTtsEngine.kt",
            "**/KeystoreManager.kt", "**/PrivacyAuditor.kt", "**/CallAudioRouter.kt", "**/Ringer.kt", "**/CallSignalsMapper.kt",
            "**/RoleHelper.kt", "**/OutgoingCalls.kt", "**/OfflineSpeech.kt", "**/VoiceActivityDetector.kt", "**/ContactsLookup.kt",
            "androidx/annotation/**")
    }
    test {
        kotlin.srcDir("../../app/src/test/java")
        kotlin.include("**/KeystoreManagerTest.kt")
    }
}

dependencies {
    compileOnly("org.robolectric:android-all:16-robolectric-13921718-2")
    testRuntimeOnly("org.robolectric:android-all:16-robolectric-13921718-2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.google.truth:truth:1.4.4")
}
