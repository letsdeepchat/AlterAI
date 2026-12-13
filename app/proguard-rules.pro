# SQLCipher JNI
-keep class net.zetetic.database.** { *; }
-keep class net.zetetic.database.sqlcipher.** { *; }
# LiteRT / TFLite JNI
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
# Telecom services are referenced from the manifest (kept by AAPT rules), nothing extra needed.
# sherpa-onnx JNI: the native library reads the Kotlin config classes' fields and calls
# OfflineTts methods by name, and its AAR ships no consumer rules. Without this, R8 renames them
# and the neural voice fails to load in release / Play builds.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**
# sherpa's JNI calls the TTS callback with GetMethodID(cls, "invoke", "([F)Ljava/lang/Integer;").
# Keep that exact member (no inlining, renaming, unboxing or class merging), or the lookup fails
# and ART aborts the process (the 1.0.1 SIGABRT). See SherpaChunkCallback.
-keep,allowobfuscation class com.altercall.ai.tts.SherpaChunkCallback
-keepclassmembers class com.altercall.ai.tts.SherpaChunkCallback {
    public java.lang.Integer invoke(float[]);
}

# 1.2.0 Play asset delivery (voice pack): asset-delivery-ktx 2.3.0 references a build-time-only annotation from a
# newer play-services-basement. It is never loaded at runtime.
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite
