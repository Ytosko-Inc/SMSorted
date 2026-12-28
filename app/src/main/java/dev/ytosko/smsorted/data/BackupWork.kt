package dev.ytosko.smsorted.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Telephony
import android.provider.Telephony.Sms as Table
import dev.ytosko.smsorted.SmsortedApp
import dev.ytosko.smsorted.sorting.SenderType
import dev.ytosko.smsorted.sorting.senderType
import dev.ytosko.smsorted.ui.SystemBlockList
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface BackupState {
    data object Idle : BackupState
    data class Running(val saving: Boolean, val step: Step = Step.PREPARING, val done: Int = 0, val total: Int = 0) : BackupState
    data class SaveDone(val result: Saved) : BackupState
    data class RestoreDone(val result: Restored) : BackupState
    data class Failed(val saving: Boolean, val problem: Problem) : BackupState
}

/** Runs a backup or restore for as long as the app lives, whatever page the user is on. Passwords are wiped after use and never stored. */
class BackupWork(private val app: SmsortedApp, store: MessageStore) {
    private val resolver = app.contentResolver
    private val backup by lazy {
        Backup(store, AndroidSmsWriter(app), app.database, app.organizer) { address ->
            if (senderType(address) != SenderType.NAME) SystemBlockList(app).set(address, true)
        }
    }
    private val current = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = current

    /** Held while the user picks a place for the file. */
    private var waiting: CharArray? = null

    fun keep(password: CharArray) {
        waiting?.fill('\u0000')
        waiting = password
    }

    fun dismiss() { if (current.value !is BackupState.Running) current.value = BackupState.Idle }

    /** The place the user picked, or null if they went back. Uses the password from [keep]. */
    fun save(to: Uri?) {
        val password = waiting
        waiting = null
        if (to == null) { password?.fill('\u0000'); return }
        start(saving = true, password) {
            var touched = false
            try {
                // Android closed the app while the user was choosing, and the password is gone.
                if (password == null) throw IOException("No password")
                val out = resolver.openOutputStream(to, "wt") ?: throw IOException("Cannot write there")
                touched = true
                BackupState.SaveDone(out.use { backup.save(it, password, System.currentTimeMillis(), ::report) })
            } catch (e: Exception) {
                // Half a backup is worth nothing and could be mistaken for a good one.
                if (touched || details(to)?.second == 0L) runCatching { DocumentsContract.deleteDocument(resolver, to) }
                throw e
            }
        }
    }

    fun restore(from: Uri, password: CharArray) = start(saving = false, password) {
        // Work from our own copy, still locked, so a slow or lost connection to the file cannot interrupt us halfway.
        val copy = File(app.cacheDir, "restore.tmp")
        try {
            (resolver.openInputStream(from) ?: throw IOException("Cannot read that")).use { file -> copy.outputStream().use { file.copyTo(it) } }
            BackupState.RestoreDone(backup.restore(copy::inputStream, password, ::report))
        } finally {
            copy.delete()
        }
    }

    fun nameOf(file: Uri): String? = details(file)?.first

    private fun details(file: Uri): Pair<String?, Long?>? = runCatching {
        resolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) to (if (it.isNull(1)) null else it.getLong(1)) else null
        }
    }.getOrNull()

    private fun report(step: Step, done: Int, total: Int) {
        current.value = BackupState.Running((current.value as? BackupState.Running)?.saving ?: false, step, done, total)
    }

    private fun start(saving: Boolean, password: CharArray?, work: suspend () -> BackupState) {
        if (current.value is BackupState.Running) { password?.fill('\u0000'); return }
        current.value = BackupState.Running(saving)
        app.scope.launch {
            current.value = try {
                if (!app.isDefault) throw BackupProblem(Problem.NOT_DEFAULT)
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupProblem) {
                BackupState.Failed(saving, e.kind)
            } catch (_: Exception) {
                BackupState.Failed(saving, Problem.FAILED)
            } finally {
                password?.fill('\u0000')
            }
        }
    }
}

/** Writes old messages into the phone's shared storage. Only the default SMS app may do this. */
class AndroidSmsWriter(private val context: Context) : SmsWriter {
    private val resolver = context.contentResolver
    private val threads = HashMap<String, Long>()

    override fun insert(sms: Sms): Long? =
        runCatching { resolver.insert(Table.CONTENT_URI, values(sms))?.let(ContentUris::parseId) }.getOrNull()

    /** One bad message must not cost the other 199, so a refused batch is tried again one by one. */
    override fun insertAll(messages: List<Sms>): Int =
        runCatching { resolver.bulkInsert(Table.CONTENT_URI, Array(messages.size) { values(messages[it]) }) }.getOrElse { super.insertAll(messages) }

    private fun values(sms: Sms) = ContentValues().apply {
        if (sms.address.isNotBlank()) {
            put(Table.THREAD_ID, threads.getOrPut(sms.address) { Telephony.Threads.getOrCreateThreadId(context, sms.address) })
            put(Table.ADDRESS, sms.address)
        }
        put(Table.BODY, sms.body)
        put(Table.DATE, sms.date)
        put(Table.READ, if (sms.read) 1 else 0)
        // Old messages are not news, so no app should announce them.
        put(Table.SEEN, 1)
        put(
            Table.TYPE,
            when {
                sms.incoming -> Table.MESSAGE_TYPE_INBOX
                sms.status == SendStatus.FAILED || sms.status == SendStatus.SENDING -> Table.MESSAGE_TYPE_FAILED
                else -> Table.MESSAGE_TYPE_SENT
            },
        )
        if (sms.status == SendStatus.DELIVERED) put(Table.STATUS, Table.STATUS_COMPLETE)
    }

    /** Android shows the message written last as a conversation's newest. Writing the real newest again puts that right for other apps. */
    override fun finish() {
        threads.values.toSet().forEach { thread ->
            runCatching {
                resolver.query(Table.CONTENT_URI, arrayOf(Table._ID, Table.DATE), "${Table.THREAD_ID} = ?", arrayOf("$thread"), "${Table.DATE} DESC, ${Table._ID} DESC LIMIT 1")
                    ?.use { if (it.moveToFirst()) it.getLong(0) to it.getLong(1) else null }
                    ?.let { (id, date) -> resolver.update(ContentUris.withAppendedId(Table.CONTENT_URI, id), ContentValues().apply { put(Table.DATE, date) }, null, null) }
            }
        }
        threads.clear()
    }
}
