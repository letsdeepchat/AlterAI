package com.altercall.data.local

import android.content.Context
import android.util.Log
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.altercall.diagnostics.NativeGuard
import com.altercall.security.SqlCipherKeyProvider
import com.altercall.security.crypto.wipe
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        CallRecordEntity::class, ScreeningRuleEntity::class, TranscriptTurnEntity::class,
        VaultNumberEntity::class, VaultNoteEntity::class, VaultAppEntity::class,
        VoiceNoteEntity::class, FamilyMemberEntity::class,
    ],
    version = 6,
    exportSchema = true,
    // 1 → 2 (1.0.6): call_records.direction. 2 → 3 (1.0.8): networkName. 3 → 4 (1.2.0): note.
    // 4 → 5 (1.4.0): the secret vault's three new tables. 5 → 6 (1.5.0): voice_notes and family_members.
    // Generated from schemas/…/N.json; each only adds a nullable column or a table, so existing rows are kept as they are.
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
    ],
)
abstract class AlterCallDatabase : RoomDatabase() {
    abstract fun calls(): CallRecordDao
    abstract fun rules(): ScreeningRuleDao
    abstract fun transcripts(): TranscriptDao
    abstract fun vault(): VaultDao
    abstract fun voiceNotes(): VoiceNoteDao
    abstract fun family(): FamilyDao

    companion object { const val NAME = "altercall.db" }
}

/**
 * Lazily opens the SQLCipher-encrypted Room DB. Opening needs the passphrase, which needs
 * a suspend DataStore read + Keystore unwrap, so the DB can't be a plain @Provides.
 *
 * Memory hygiene: every intermediate copy of the key is wiped. SQLCipher keeps the one array
 * handed to SupportOpenHelperFactory because its connection pool may reopen connections;
 * SQLCipher itself memsets its native key copy on close.
 */
class DatabaseHolder(
    private val context: Context,
    private val keyProvider: SqlCipherKeyProvider,
) {
    private val mutex = Mutex()
    private val msgMutex = Mutex()
    @Volatile private var instance: AlterCallDatabase? = null
    @Volatile private var msgInstance: MessagesDatabase? = null

    val isOpen get() = instance?.isOpen == true

    suspend fun db(): AlterCallDatabase = instance ?: mutex.withLock {
        instance ?: open().also { instance = it }
    }

    /**
     * Messages live in their own SQLCipher file (same per-install key) so SMS storage can evolve
     * without migrating the call history. db() runs first so key-loss recovery happens in one place.
     */
    suspend fun messages(): MessagesDatabase = msgInstance ?: run {
        db() // outside msgMutex: lock order is always mutex → msgMutex (closeAndDelete), never the reverse
        msgMutex.withLock { msgInstance ?: openMessages() }
    }

    private suspend fun openMessages(): MessagesDatabase {
        val passphrase = (keyProvider.obtain() as? SqlCipherKeyProvider.Result.Key)?.sqlcipherPassphrase
            ?: error("SQLCipher key unavailable")
        val factoryKey = passphrase.copyOf()
        passphrase.wipe()
        val db = Room.databaseBuilder(context, MessagesDatabase::class.java, MessagesDatabase.NAME)
            .openHelperFactory(SupportOpenHelperFactory(factoryKey))
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .build()
        db.openHelper.writableDatabase
        msgInstance = db
        return db
    }

    private suspend fun open(): AlterCallDatabase {
        System.loadLibrary("sqlcipher")
        val passphrase = when (val r = keyProvider.obtain()) {
            is SqlCipherKeyProvider.Result.Key -> r.sqlcipherPassphrase
            is SqlCipherKeyProvider.Result.Lost -> {
                // Master key destroyed (user wipe / Keystore reset): ciphertext is unrecoverable by design.
                Log.w(TAG, "DB key lost, recreating empty encrypted DB", r.cause)
                deleteFiles()
                keyProvider.reset()
                (keyProvider.obtain() as SqlCipherKeyProvider.Result.Key).sqlcipherPassphrase
            }
        }
        val factoryKey = passphrase.copyOf()
        passphrase.wipe()
        val db = Room.databaseBuilder(context, AlterCallDatabase::class.java, AlterCallDatabase.NAME)
            .openHelperFactory(SupportOpenHelperFactory(factoryKey))
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .build()
        // force open now: fail fast here, not on the 5 s screening path. Guarded for the crash report only:
        // the app can't run without its database, so this step is never skipped.
        NativeGuard.guard(NativeGuard.Steps.SQLCIPHER) { db.openHelper.writableDatabase }
        return db
    }

    suspend fun closeAndDelete() = mutex.withLock {
        msgMutex.withLock {
            msgInstance?.close()
            msgInstance = null
        }
        instance?.close()
        instance = null
        deleteFiles()
    }

    private fun deleteFiles() {
        // Both files share one key: if it is lost, both are unreadable and both go.
        msgInstance?.close()
        msgInstance = null
        context.deleteDatabase(AlterCallDatabase.NAME)
        context.deleteDatabase(MessagesDatabase.NAME)
    }

    private companion object { const val TAG = "DatabaseHolder" }
}
