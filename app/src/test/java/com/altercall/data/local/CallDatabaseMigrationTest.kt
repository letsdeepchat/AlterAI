package com.altercall.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * An existing install's call history opens in this version with nothing lost. Room checks the migrated tables against
 * the current schema when it opens the file, so a wrong migration fails here too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class CallDatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-test.db"
    private var room: AlterCallDatabase? = null

    @After fun tearDown() { room?.close(); context.deleteDatabase(name) }

    /** The database exactly as [version] created it, from its exported schema. */
    private fun create(version: Int, fill: SQLiteDatabase.() -> Unit) {
        val schema = listOf(File("schemas"), File("app/schemas")).first { it.isDirectory }
            .resolve("com.altercall.data.local.AlterCallDatabase/$version.json").readText()
        val db = JSONObject(schema).getJSONObject("database")
        val file = context.getDatabasePath(name).also { it.parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { sql ->
            val tables = db.getJSONArray("entities")
            for (i in 0 until tables.length()) tables.getJSONObject(i).let { t ->
                val table = t.getString("tableName")
                sql.execSQL(t.getString("createSql").replace("\${TABLE_NAME}", table))
                t.optJSONArray("indices")?.let { ix -> for (k in 0 until ix.length()) sql.execSQL(ix.getJSONObject(k).getString("createSql").replace("\${TABLE_NAME}", table)) }
            }
            val setup = db.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) sql.execSQL(setup.getString(i))
            sql.version = version
            sql.fill()
        }
    }

    private fun open() = Room.databaseBuilder(context, AlterCallDatabase::class.java, name).allowMainThreadQueries().build().also { room = it }

    @Test fun `calls, notes, transcripts and rules from 1_4_3 survive`() = runBlocking<Unit> {
        create(5) {
            execSQL("INSERT INTO call_records (id, e164, displayName, startedAt, durationMs, mode, decision, outcome, riskScore, topReason, verification, presentation, note) " +
                "VALUES (7, '+919811100002', 'Priya', 1000, 65000, 'DIALER_ROLE', 'ALLOW', 'ALLOWED', 0.0, 'Saved contact', 'PASSED', 'ALLOWED', 'Call back at 5')")
            execSQL("INSERT INTO transcript_turns (callId, speaker, text, atMs) VALUES (7, 'CALLER', 'hello', 1100)")
            execSQL("INSERT INTO screening_rules (type, pattern, createdAt) VALUES ('BLOCK', '+911400000000', 5)")
            execSQL("INSERT INTO vault_notes (title, body, updatedAt) VALUES ('t', 'b', 9)")
        }
        val db = open()
        val call = db.calls().get(7)!!
        assertThat(call.note).isEqualTo("Call back at 5")
        assertThat(call.displayName).isEqualTo("Priya")
        assertThat(db.transcripts().getForCall(7).single().text).isEqualTo("hello")
        assertThat(db.rules().getAll().single().pattern).isEqualTo("+911400000000")
        // The new tables are there, empty and usable.
        assertThat(db.family().getAll()).isEmpty()
        db.voiceNotes().upsert(VoiceNoteEntity(7, byteArrayOf(1, 2, 3), 16_000, 1_000, 2_000))
        assertThat(db.voiceNotes().get(7)!!.audio).isEqualTo(byteArrayOf(1, 2, 3))
    }

    @Test fun `the very first version still opens`() = runBlocking<Unit> {
        create(1) {
            execSQL("INSERT INTO call_records (id, e164, startedAt, durationMs, mode, decision, outcome, riskScore, topReason, verification, presentation) " +
                "VALUES (1, '+919811100004', 10, 0, 'DIALER_ROLE', 'BLOCK', 'BLOCKED', 0.9, 'Spam', 'FAILED', 'ALLOWED')")
        }
        assertThat(open().calls().get(1)!!.e164).isEqualTo("+919811100004")
    }
}
