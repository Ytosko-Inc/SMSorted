package dev.ytosko.smsorted.mms

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.ytosko.smsorted.sms.mms.MmsGateway
import dev.ytosko.smsorted.sms.mms.Pending
import java.io.File
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import androidx.test.core.app.ApplicationProvider

/** The phone's shared storage with Android's real table columns, so a misspelled column fails the test. */
class FakePhone : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = if (uri.path.orEmpty().startsWith("/part/")) query(uri, arrayOf("ct"), null, null, null).use { if (it.moveToFirst()) it.getString(0) else null } else null

    private class Target(val table: String, val where: String?)

    private fun target(uri: Uri): Target {
        val path = uri.pathSegments
        return when (uri.authority) {
            "sms" -> Target("sms", path.firstOrNull()?.let { "_id = $it" })
            "mms-sms" -> when (path.first()) {
                "conversations" -> Target("threads", null)
                "canonical-addresses" -> Target("canonical_addresses", null)
                else -> error("$uri")
            }
            else -> when {
                path.isEmpty() -> Target("pdu", null)
                path[0] == "inbox" -> Target("pdu", "msg_box = 1")
                path[0] == "outbox" -> Target("pdu", "msg_box = 4")
                path[0] == "part" -> Target("part", path.getOrNull(1)?.let { "_id = $it" })
                path.getOrNull(1) == "addr" -> Target("addr", "msg_id = ${path[0]}")
                path.getOrNull(1) == "part" -> Target("part", "mid = ${path[0]}")
                else -> Target("pdu", "_id = ${path[0]}")
            }
        }
    }

    private fun both(a: String?, b: String?) = listOfNotNull(a, b).joinToString(" AND ") { "($it)" }.ifEmpty { null }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
        if (uri.path == "/threadID") return db.rawQuery("SELECT ${thread(uri.getQueryParameters("recipient"))} AS _id", null)
        return target(uri).let { db.query(it.table, columns, both(it.where, where), args, null, null, order) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        val target = target(uri)
        if (target.table == refuse) error("no space left")
        val all = ContentValues(values)
        if (target.table == "pdu") all.put("msg_box", if (uri.lastPathSegment == "inbox") 1 else 4)
        if (target.table == "part") all.put("mid", uri.pathSegments[0])
        if (target.table == "addr") all.put("msg_id", uri.pathSegments[0])
        val id = db.insertOrThrow(target.table, null, all)
        return ContentUris.withAppendedId(if (target.table == "part") Uri.parse("content://mms/part") else Uri.parse("content://${uri.authority}"), id)
    }

    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = target(uri).let { db.update(it.table, values, both(it.where, where), args) }

    override fun delete(uri: Uri, where: String?, args: Array<String>?): Int = target(uri).let { target ->
        val gone = db.delete(target.table, both(target.where, where), args)
        db.execSQL("DELETE FROM part WHERE mid NOT IN (SELECT _id FROM pdu)")
        db.execSQL("DELETE FROM addr WHERE msg_id NOT IN (SELECT _id FROM pdu)")
        gone
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = File(context!!.filesDir, "part-${uri.lastPathSegment}")
        db.execSQL("UPDATE part SET _data = '${file.name}' WHERE _id = ${uri.lastPathSegment}")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    companion object {
        lateinit var db: SQLiteDatabase

        /** A table that refuses new rows, as when the phone is full. */
        var refuse: String? = null

        fun install() {
            refuse = null
            // On this phone, SMSorted is the SMS app.
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            shadowOf(app).grantPermissions(android.Manifest.permission.READ_SMS)
            shadowOf(app.getSystemService(android.app.role.RoleManager::class.java)).addHeldRole(android.app.role.RoleManager.ROLE_SMS)
            db = SQLiteDatabase.create(null)
            db.execSQL("CREATE TABLE sms (_id INTEGER PRIMARY KEY, thread_id INTEGER, address TEXT, person INTEGER, date INTEGER, date_sent INTEGER DEFAULT 0, protocol INTEGER, read INTEGER DEFAULT 0, status INTEGER DEFAULT -1, type INTEGER, subject TEXT, body TEXT, service_center TEXT, locked INTEGER DEFAULT 0, sub_id INTEGER DEFAULT -1, error_code INTEGER DEFAULT 0, creator TEXT, seen INTEGER DEFAULT 0)")
            db.execSQL("CREATE TABLE pdu (_id INTEGER PRIMARY KEY AUTOINCREMENT, thread_id INTEGER, date INTEGER, date_sent INTEGER DEFAULT 0, msg_box INTEGER, read INTEGER DEFAULT 0, m_id TEXT, sub TEXT, sub_cs INTEGER, ct_t TEXT, ct_l TEXT, exp INTEGER, m_cls TEXT, m_type INTEGER, v INTEGER, m_size INTEGER, pri INTEGER, rr INTEGER, rpt_a INTEGER, resp_st INTEGER, st INTEGER, tr_id TEXT, retr_st INTEGER, retr_txt TEXT, retr_txt_cs INTEGER, read_status INTEGER, ct_cls INTEGER, resp_txt TEXT, d_tm INTEGER, d_rpt INTEGER, locked INTEGER DEFAULT 0, sub_id INTEGER DEFAULT -1, seen INTEGER DEFAULT 0, creator TEXT, text_only INTEGER DEFAULT 0)")
            db.execSQL("CREATE TABLE addr (_id INTEGER PRIMARY KEY, msg_id INTEGER, contact_id INTEGER, address TEXT, type INTEGER, charset INTEGER)")
            db.execSQL("CREATE TABLE part (_id INTEGER PRIMARY KEY AUTOINCREMENT, mid INTEGER, seq INTEGER DEFAULT 0, ct TEXT, name TEXT, chset INTEGER, cd TEXT, fn TEXT, cid TEXT, cl TEXT, ctt_s INTEGER, ctt_t TEXT, _data TEXT, text TEXT)")
            db.execSQL("CREATE TABLE threads (_id INTEGER PRIMARY KEY AUTOINCREMENT, date INTEGER, message_count INTEGER, recipient_ids TEXT, snippet TEXT, read INTEGER, type INTEGER, error INTEGER)")
            db.execSQL("CREATE TABLE canonical_addresses (_id INTEGER PRIMARY KEY AUTOINCREMENT, address TEXT)")
            listOf("sms", "mms", "mms-sms").forEach { Robolectric.buildContentProvider(FakePhone::class.java).create(it) }
        }

        fun count(table: String, where: String = "1"): Int = db.rawQuery("SELECT COUNT(*) FROM $table WHERE $where", null).use { it.moveToFirst(); it.getInt(0) }

        fun thread(people: List<String>): Long {
            fun one(sql: String, vararg args: String) = db.rawQuery(sql, args).use { if (it.moveToFirst()) it.getLong(0) else null }
            val members = people.map { person ->
                one("SELECT _id FROM canonical_addresses WHERE address = ?", person)
                    ?: db.insertOrThrow("canonical_addresses", null, ContentValues().apply { put("address", person) })
            }.sorted().joinToString(" ")
            return one("SELECT _id FROM threads WHERE recipient_ids = ?", members)
                ?: db.insertOrThrow("threads", null, ContentValues().apply { put("recipient_ids", members) })
        }
    }
}

class FakeGateway : MmsGateway {
    override var maxSize = 300 * 1024
    val sent = mutableListOf<Pair<Long, ByteArray>>()
    val downloads = mutableListOf<Pending>()
    val acknowledged = mutableListOf<String>()
    var breaks = false
    override fun send(id: Long, pdu: ByteArray, sim: Int?) { if (breaks) error("no signal"); sent += id to pdu }
    override fun download(message: Pending) { if (breaks) error("no signal"); downloads += message }
    override fun acknowledge(message: Pending) { acknowledged += message.transactionId }
}
