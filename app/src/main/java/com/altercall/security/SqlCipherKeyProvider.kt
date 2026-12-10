package com.altercall.security

import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.altercall.security.crypto.wipe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.SecureRandom

/**
 * Generates and persists the SQLCipher key.
 *
 *  - 256-bit key from SecureRandom on first launch
 *  - stored ONLY as an AES-GCM envelope (wrapped by the Keystore master key) in DataStore
 *  - handed to SQLCipher in raw-key form  x'<64 hex>'  which skips SQLCipher's
 *    256k-iteration PBKDF2 on every open. The key is already full-entropy, so the KDF adds
 *    nothing but ~300-600 ms of latency on the 5-second CallScreeningService budget.
 */
class SqlCipherKeyProvider(
    private val keystore: KeystoreManager,
    private val store: DataStore<Preferences>,
    private val random: SecureRandom = SecureRandom(),
) {
    private val mutex = Mutex()

    sealed interface Result {
        /** Caller owns the array and should wipe it once SQLCipher has it. */
        class Key(val sqlcipherPassphrase: ByteArray) : Result
        /** Wrapped key exists but the master key is gone: DB is unrecoverable and must be recreated. */
        class Lost(val cause: Throwable) : Result
    }

    suspend fun obtain(): Result = mutex.withLock {
        val stored = store.data.first()[BLOB]
        if (stored != null) {
            val blob = Base64.decode(stored, Base64.NO_WRAP)
            return@withLock try {
                val raw = keystore.unwrap(blob, PURPOSE)
                Result.Key(toRawKeyPassphrase(raw)).also { raw.wipe() }
            } catch (t: Throwable) {
                Result.Lost(t)
            }
        }
        val raw = ByteArray(32).also(random::nextBytes)
        try {
            val blob = keystore.wrap(raw, PURPOSE)
            store.edit { it[BLOB] = Base64.encodeToString(blob, Base64.NO_WRAP) }
            Result.Key(toRawKeyPassphrase(raw))
        } finally {
            raw.wipe()
        }
    }

    suspend fun reset() = mutex.withLock { store.edit { it.remove(BLOB) } }

    companion object {
        private const val PURPOSE = "sqlcipher.db.key"
        private val BLOB = stringPreferencesKey("db_key_envelope_v1")
        private val HEX = "0123456789abcdef".toCharArray()

        /** x'...' raw key syntax. Builds the bytes directly to avoid an immutable String copy. */
        internal fun toRawKeyPassphrase(raw: ByteArray): ByteArray {
            val out = ByteArray(3 + raw.size * 2)
            out[0] = 'x'.code.toByte(); out[1] = '\''.code.toByte()
            raw.forEachIndexed { i, b ->
                val v = b.toInt() and 0xff
                out[2 + i * 2] = HEX[v ushr 4].code.toByte()
                out[3 + i * 2] = HEX[v and 0x0f].code.toByte()
            }
            out[out.size - 1] = '\''.code.toByte()
            return out
        }
    }
}
