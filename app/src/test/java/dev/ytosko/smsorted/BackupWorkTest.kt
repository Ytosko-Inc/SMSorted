package dev.ytosko.smsorted

import android.app.role.RoleManager
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.Telephony.Sms as Table
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.data.*
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** The whole way through, with a small stand-in for the phone's shared message storage. */
@RunWith(AndroidJUnit4::class)
class BackupWorkTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<SmsortedApp>()
    private lateinit var phone: FakeSmsProvider

    class FakeSmsProvider : ContentProvider() {
        val db: SQLiteDatabase = SQLiteDatabase.create(null)
        val updated = mutableListOf<Long>()
        override fun onCreate(): Boolean {
            db.execSQL("CREATE TABLE sms (_id INTEGER PRIMARY KEY, thread_id INTEGER, address TEXT, body TEXT, date INTEGER, type INTEGER, read INTEGER DEFAULT 0, seen INTEGER DEFAULT 0, status INTEGER DEFAULT -1)")
            return true
        }
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor = db.query("sms", columns, where, args, null, null, order)
        override fun insert(uri: Uri, values: ContentValues?): Uri = ContentUris.withAppendedId(uri, db.insertOrThrow("sms", null, values))
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?): Int {
            updated += ContentUris.parseId(uri)
            return db.update("sms", values, "_id = ${ContentUris.parseId(uri)}", null)
        }
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = db.delete("sms", where, args)
        override fun getType(uri: Uri): String? = null
    }

    class FakeThreadProvider : ContentProvider() {
        private val known = mutableListOf<String>()
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
            val who = uri.getQueryParameter("recipient") ?: return MatrixCursor(columns ?: arrayOf("_id")) // no group conversations
            if (who !in known) known += who
            return MatrixCursor(arrayOf("_id")).apply { addRow(arrayOf(known.indexOf(who) + 1L)) }
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun getType(uri: Uri): String? = null
    }

    /** A phone with texts only. */
    class NoPhotos : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor = MatrixCursor(columns ?: arrayOf("_id"))
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun getType(uri: Uri): String? = null
    }

    @Before fun setUp() {
        phone = Robolectric.setupContentProvider(FakeSmsProvider::class.java, "sms")
        Robolectric.setupContentProvider(FakeThreadProvider::class.java, "mms-sms")
        Robolectric.setupContentProvider(NoPhotos::class.java, "mms")
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_SMS)
        shadowOf(app.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS)
    }

    private fun put(address: String?, body: String, date: Long, type: Int, status: Int = -1, read: Int = 1, thread: Long = 1) = phone.insert(
        Table.CONTENT_URI,
        ContentValues().apply { put("thread_id", thread); put("address", address); put("body", body); put("date", date); put("type", type); put("status", status); put("read", read) },
    )

    private fun result(): BackupState = runBlocking { withTimeout(60_000) { app.backup.state.first { it != BackupState.Idle && it !is BackupState.Running } } }
    private fun rows(): List<List<String?>> = phone.db.query("sms", arrayOf("address", "body", "date", "type", "status", "read"), null, null, null, null, "date").use { c ->
        buildList { while (c.moveToNext()) add(List(c.columnCount) { c.getString(it) }) }
    }

    @Test fun `saves, survives losing everything, and restores`() {
        put("+15550100001", "hello", 1, Table.MESSAGE_TYPE_INBOX, read = 0)
        put("+15550100001", "delivered", 2, Table.MESSAGE_TYPE_SENT, Table.STATUS_COMPLETE)
        put("+15550100001", "sent", 3, Table.MESSAGE_TYPE_SENT)
        put("+15550100001", "not sent", 4, Table.MESSAGE_TYPE_FAILED)
        put(null, "no sender", 5, Table.MESSAGE_TYPE_INBOX, thread = 2)
        val before = rows()
        val file = Uri.fromFile(folder.newFile())

        app.backup.keep("long enough".toCharArray())
        app.backup.save(file)
        assertEquals(BackupState.SaveDone(Saved(messages = 5, labels = 0)), result())
        app.backup.dismiss()

        phone.db.delete("sms", null, null)
        val wrong = "not the one".toCharArray()
        app.backup.restore(file, wrong)
        assertEquals(BackupState.Failed(saving = false, Problem.WRONG_PASSWORD), result())
        assertTrue(rows().isEmpty()); assertTrue(wrong.all { it == '\u0000' })
        app.backup.dismiss()

        app.backup.restore(file, "long enough".toCharArray())
        assertEquals(BackupState.RestoreDone(Restored(added = 5, skipped = 0, labels = 0, failed = 0)), result())
        assertEquals(before, rows())
        val newest = phone.db.rawQuery("SELECT _id FROM sms WHERE body = 'not sent'", null).use { it.moveToFirst(); it.getLong(0) }
        assertEquals("other apps are shown the real newest message", listOf(newest), phone.updated)
        assertFalse("our own copy of the file is gone", File(app.cacheDir, "restore.tmp").exists())
        app.backup.dismiss()
    }

    @Test fun `saving without a password or a place never makes a file`() {
        app.backup.keep("long enough".toCharArray())
        app.backup.save(null)
        assertEquals(BackupState.Idle, app.backup.state.value)
        val file = folder.newFile()
        app.backup.save(Uri.fromFile(file))
        assertEquals(BackupState.Failed(saving = true, Problem.FAILED), result())
        assertEquals(0, file.length())
        app.backup.dismiss()
    }

    @Test fun `without the SMS role it refuses`() {
        shadowOf(app.getSystemService(RoleManager::class.java)).removeHeldRole(RoleManager.ROLE_SMS)
        app.backup.restore(Uri.fromFile(folder.newFile()), "long enough".toCharArray())
        assertEquals(BackupState.Failed(saving = false, Problem.NOT_DEFAULT), result())
    }
}
