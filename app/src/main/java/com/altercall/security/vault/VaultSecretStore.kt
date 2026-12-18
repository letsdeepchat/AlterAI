package com.altercall.security.vault

import android.content.Context
import android.util.Base64
import com.altercall.security.KeystoreManager
import com.altercall.security.crypto.wipe
import java.security.SecureRandom

/**
 * Where the secret vault's dialer code lives (1.4.0). Never the code itself: only
 *  - a random 16-byte salt,
 *  - HMAC-SHA256 of the code ([SecretDialCode.digest]) under a random 32-byte key,
 *  - that key, sealed by the Android Keystore master key (AES-256-GCM, purpose-bound).
 *
 * So a copy of the app's files can't be brute-forced off the phone, and the cryptographic wipe (which destroys the
 * master key) makes the stored code unusable along with everything else. Its own private preferences file, outside
 * backups (allowBackup is false and the data extraction rules exclude everything).
 *
 * Wrong guesses on the keypad are rate-limited: after [MAX_MISSES] within [MISS_WINDOW_MS] the keypad stops checking
 * for [MISS_WINDOW_MS], silently, and every number is dialled as usual.
 */
class VaultSecretStore(context: Context, private val keystore: KeystoreManager) {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val random = SecureRandom()

    val isSet: Boolean get() = prefs.contains(K_DIGEST) && prefs.contains(K_KEY) && prefs.contains(K_SALT)
    val setAt: Long get() = prefs.getLong(K_SET_AT, 0L)
    /** When the code last opened the vault, or the owner last verified with biometrics / device PIN. */
    val verifiedAt: Long get() = prefs.getLong(K_VERIFIED_AT, 0L)

    /** Saves a new code (already checked with [SecretDialCode.validate]). Replaces any old one. */
    fun set(code: String): Boolean {
        val canonical = SecretDialCode.canonical(code) ?: return false
        val salt = ByteArray(16).also(random::nextBytes)
        val key = ByteArray(32).also(random::nextBytes)
        return try {
            val digest = SecretDialCode.digest(canonical, salt, key)
            val sealed = keystore.wrap(key, PURPOSE)
            val now = System.currentTimeMillis()
            prefs.edit()
                .putString(K_SALT, b64(salt)).putString(K_DIGEST, b64(digest)).putString(K_KEY, b64(sealed))
                .putLong(K_SET_AT, now).putLong(K_VERIFIED_AT, now)
                .remove(K_MISSES).remove(K_MISS_SINCE)
                .commit()
        } finally { key.wipe() }
    }

    /**
     * True only when [dialed] is exactly the saved code. Emergency numbers and carrier codes are refused before any
     * crypto runs. Call off the main thread: unsealing the key is a Keystore operation.
     */
    fun matches(dialed: String, now: Long = System.currentTimeMillis()): Boolean {
        if (!isSet || !SecretDialCode.isCandidate(dialed)) return false
        if (throttled(now)) return false
        val salt = unb64(prefs.getString(K_SALT, null)) ?: return false
        val expected = unb64(prefs.getString(K_DIGEST, null)) ?: return false
        val sealed = unb64(prefs.getString(K_KEY, null)) ?: return false
        val key = runCatching { keystore.unwrap(sealed, PURPOSE) }.getOrNull() ?: return false
        val ok = try { SecretDialCode.matches(dialed, salt, key, expected) } finally { key.wipe() }
        if (ok) {
            prefs.edit().putLong(K_VERIFIED_AT, now).remove(K_MISSES).remove(K_MISS_SINCE).apply()
        } else miss(now)
        return ok
    }

    /** Biometric / device-credential check passed (Forgot code, Change code, Turn off). */
    fun markVerified(now: Long = System.currentTimeMillis()) = prefs.edit().putLong(K_VERIFIED_AT, now).apply()

    fun clear() { prefs.edit().clear().commit() }

    private fun throttled(now: Long): Boolean {
        val since = prefs.getLong(K_MISS_SINCE, 0L)
        if (now - since > MISS_WINDOW_MS) return false
        return prefs.getInt(K_MISSES, 0) >= MAX_MISSES
    }

    private fun miss(now: Long) {
        val since = prefs.getLong(K_MISS_SINCE, 0L)
        val fresh = now - since > MISS_WINDOW_MS
        prefs.edit()
            .putLong(K_MISS_SINCE, if (fresh) now else since)
            .putInt(K_MISSES, if (fresh) 1 else prefs.getInt(K_MISSES, 0) + 1)
            .apply()
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String?) = s?.let { runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull() }

    companion object {
        const val MAX_MISSES = 5
        const val MISS_WINDOW_MS = 10 * 60_000L
        private const val FILE = "callion_vault_code"
        private const val PURPOSE = "vault-dial-code-key"
        private const val K_SALT = "salt"
        private const val K_DIGEST = "digest"
        private const val K_KEY = "sealed_key"
        private const val K_SET_AT = "set_at"
        private const val K_VERIFIED_AT = "verified_at"
        private const val K_MISSES = "misses"
        private const val K_MISS_SINCE = "miss_since"
    }
}
