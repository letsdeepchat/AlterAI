# SQLCipher JNI
-keep class net.zetetic.database.** { *; }
-keep class net.zetetic.database.sqlcipher.** { *; }
# LiteRT / TFLite JNI
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
# Telecom services are referenced from the manifest (kept by AAPT rules), nothing extra needed.
