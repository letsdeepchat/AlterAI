package com.altercall.data.repository

import com.altercall.data.local.DatabaseHolder
import com.altercall.data.prefs.SettingsRepository
import com.altercall.security.KeystoreManager
import com.altercall.security.SqlCipherKeyProvider

/**
 * One-tap cryptographic wipe. Order matters: destroying the Keystore master key FIRST makes
 * the wrapped DB key — and therefore every page of the SQLCipher file, including WAL and any
 * flash-remapped blocks the file delete can't reach — permanently undecryptable. File
 * deletion afterwards is just tidying up.
 */
class VaultWiper(
    private val keystore: KeystoreManager,
    private val keyProvider: SqlCipherKeyProvider,
    private val holder: DatabaseHolder,
    private val settings: SettingsRepository,
) {
    suspend fun wipeEverything() {
        keystore.destroyMasterKey()
        holder.closeAndDelete()
        keyProvider.reset()
        settings.clear()
    }
}
