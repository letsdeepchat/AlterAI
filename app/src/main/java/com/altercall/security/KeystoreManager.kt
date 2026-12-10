package com.altercall.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import com.altercall.security.crypto.AesGcmEnvelope
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

/** Where the master wrapping key lives. Abstracted so wrap/unwrap is JVM-unit-testable. */
interface MasterKeySource {
    fun getOrCreate(alias: String): SecretKey
    fun exists(alias: String): Boolean
    fun delete(alias: String)
    /** null when unknown (e.g. software test key). */
    fun securityLevel(alias: String): KeySecurityLevel?
}

enum class KeySecurityLevel { STRONGBOX, TEE, SOFTWARE }

/**
 * AndroidKeyStore AES-256-GCM key, hardware-backed where available (StrongBox -> TEE).
 *
 * setUserAuthenticationRequired(false) and setUnlockedDeviceRequired(false) are deliberate:
 * CallScreeningService/InCallService must open the encrypted DB while the phone is locked
 * and ringing. The key is still non-exportable and bound to this device; the
 * BiometricPrompt gate protects *viewing* transcripts in the UI.
 */
class AndroidKeystoreKeySource : MasterKeySource {
    private val ks: KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    @Synchronized
    override fun getOrCreate(alias: String): SecretKey {
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return try {
            generate(alias, strongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        } catch (_: StrongBoxUnavailableException) {
            generate(alias, strongBox = false)
        }
    }

    private fun generate(alias: String, strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(false)
            .setUnlockedDeviceRequired(false)
            .setIsStrongBoxBacked(strongBox)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run { init(spec); generateKey() }
    }

    override fun exists(alias: String) = ks.containsAlias(alias)

    @Synchronized
    override fun delete(alias: String) { if (ks.containsAlias(alias)) ks.deleteEntry(alias) }

    override fun securityLevel(alias: String): KeySecurityLevel? = runCatching {
        val key = (ks.getEntry(alias, null) as KeyStore.SecretKeyEntry).secretKey
        val info = SecretKeyFactory.getInstance(key.algorithm, PROVIDER).getKeySpec(key, KeyInfo::class.java) as KeyInfo
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            when (info.securityLevel) {
                KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeySecurityLevel.STRONGBOX
                KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> KeySecurityLevel.TEE
                else -> KeySecurityLevel.SOFTWARE
            }
        } else {
            @Suppress("DEPRECATION")
            if (info.isInsideSecureHardware) KeySecurityLevel.TEE else KeySecurityLevel.SOFTWARE
        }
    }.getOrNull()

    companion object { const val PROVIDER = "AndroidKeyStore" }
}

/**
 * Envelope-encrypts small secrets (the SQLCipher passphrase) under the Keystore master key.
 * Output blobs are safe to persist in DataStore: AES-256-GCM, fresh IV, purpose-bound AAD.
 */
class KeystoreManager(private val source: MasterKeySource, private val alias: String = MASTER_ALIAS) {

    fun wrap(secret: ByteArray, purpose: String): ByteArray =
        AesGcmEnvelope.seal(source.getOrCreate(alias), secret, aad(purpose))

    /** @throws javax.crypto.AEADBadTagException / KeyLostException when the blob can't be opened. */
    fun unwrap(blob: ByteArray, purpose: String): ByteArray {
        if (!source.exists(alias)) throw KeyLostException("Master key '$alias' is gone (wiped or Keystore reset)")
        return AesGcmEnvelope.open(source.getOrCreate(alias), blob, aad(purpose))
    }

    fun hasMasterKey() = source.exists(alias)

    /** Cryptographic erase: without this key every wrapped secret (and thus the DB) is unrecoverable. */
    fun destroyMasterKey() = source.delete(alias)

    fun securityLevel() = source.securityLevel(alias)

    private fun aad(purpose: String) = "altercall/$alias/$purpose".toByteArray(Charsets.UTF_8)

    companion object { const val MASTER_ALIAS = "altercall_master_v1" }
}

class KeyLostException(msg: String) : Exception(msg)
