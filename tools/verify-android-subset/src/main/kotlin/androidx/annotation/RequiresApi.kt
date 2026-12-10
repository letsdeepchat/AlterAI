package androidx.annotation
// Stand-in for androidx.annotation (Google Maven only) so framework-only sources type-check.
@Retention(AnnotationRetention.BINARY)
annotation class RequiresApi(val value: Int = 1, val api: Int = 1)
