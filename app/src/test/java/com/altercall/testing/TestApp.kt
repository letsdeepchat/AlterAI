package com.altercall.testing

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.altercall.data.local.AlterCallDatabase
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.local.DatabaseHolder
import com.altercall.data.local.HandlingMode
import com.altercall.data.local.MessagesDatabase
import com.altercall.data.prefs.SettingsRepository
import com.altercall.domain.CallOutcome
import com.altercall.domain.ScreeningDecision
import com.altercall.security.KeystoreManager
import com.altercall.security.MasterKeySource
import com.altercall.security.SqlCipherKeyProvider
import com.altercall.security.KeySecurityLevel
import org.robolectric.Robolectric
import java.io.File

/**
 * The app's own databases in memory, on plain SQLite: SQLCipher's native library doesn't run on the build machine, and
 * the schema, the queries and the code above them are the same.
 */
class TestDatabases(context: Context) {
    val calls: AlterCallDatabase = Room.inMemoryDatabaseBuilder(context, AlterCallDatabase::class.java).allowMainThreadQueries().build()
    val messages: MessagesDatabase = Room.inMemoryDatabaseBuilder(context, MessagesDatabase::class.java).allowMainThreadQueries().build()
    val holder = DatabaseHolder(context, SqlCipherKeyProvider(KeystoreManager(NoKeys), store(context))).also {
        set(it, "instance", calls); set(it, "msgInstance", messages)
    }

    private fun set(h: DatabaseHolder, field: String, db: Any) =
        DatabaseHolder::class.java.getDeclaredField(field).apply { isAccessible = true }.set(h, db)

    fun close() { calls.close(); messages.close() }
}

/** The test databases aren't encrypted, so nothing may ask for a key. */
private object NoKeys : MasterKeySource {
    override fun getOrCreate(alias: String) = error("no key in tests")
    override fun exists(alias: String) = false
    override fun delete(alias: String) = Unit
    override fun securityLevel(alias: String): KeySecurityLevel? = null
}

private fun store(context: Context) = PreferenceDataStoreFactory.create { File(context.cacheDir, "t${System.nanoTime()}.preferences_pb") }

fun testSettings(context: Context) = SettingsRepository(store(context))

/** The phone's address book: answers Android's caller-ID lookup for the numbers in [people]. */
class FakeContacts : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val c = MatrixCursor(arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup._ID))
        if ("phone_lookup" in uri.pathSegments) {
            val tail = uri.lastPathSegment.orEmpty().filter(Char::isDigit).takeLast(10)
            people.entries.firstOrNull { it.key.filter(Char::isDigit).takeLast(10) == tail }?.let { c.addRow(arrayOf<Any>(it.value, 1L)) }
        }
        return c
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        val people = mutableMapOf<String, String>()
        fun install(vararg saved: Pair<String, String>) {
            people.clear(); people += saved
            Robolectric.buildContentProvider(FakeContacts::class.java).create(ContactsContract.AUTHORITY)
        }
    }
}

fun callRecord(number: String?, at: Long, decision: ScreeningDecision, outcome: CallOutcome, note: String? = null) = CallRecordEntity(
    e164 = number, displayName = null, startedAt = at, mode = HandlingMode.DIALER_ROLE, decision = decision, outcome = outcome, riskScore = 0.0,
    modelScore = null, topReason = "", verification = "NOT_VERIFIED", presentation = "ALLOWED", note = note,
)
