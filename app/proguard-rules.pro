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
