package dev.ytosko.smsorted.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import kotlinx.coroutines.flow.Flow

/** What we worked out about each message. Private to the app and never leaves the phone. */
@Entity(tableName = "message", indices = [Index("threadId", "date"), Index("label", "date"), Index("date")])
data class MessageRow(
    @PrimaryKey val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val incoming: Boolean,
    val read: Boolean,
    val status: SendStatus,
    val label: Label?,
    val suspicious: Boolean,
    val code: String?,
    /** True once the user has set the label by hand. Sorting then leaves it alone. */
    val labelByUser: Boolean = false,
    /** Parts of a long text still waiting for the network's answer. */
    val partsLeft: Int = 0,
    /** Delivery reports still to come. The text has arrived only when every part has. */
    val reportsLeft: Int = 0,
    val attachments: List<Attachment> = emptyList(),
)

@Entity(tableName = "thread")
data class ThreadRow(
    @PrimaryKey val threadId: Long,
    val address: String,
    val name: String?,
    val photo: String?,
    val section: Section,
    val unknownSender: Boolean,
    val userSection: Section? = null,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val blocked: Boolean = false,
    /** The user said a scam warning here was wrong. */
    val trusted: Boolean = false,
    val draft: String = "",
    /** The SIM this conversation uses, on phones with two. */
    val sim: Int? = null,
    val simByUser: Boolean = false,
)

@Entity(tableName = "user_label")
data class UserLabel(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int,
    /** Works like a folder: labelled conversations leave Personal and Business. */
    val keepOut: Boolean = false,
)

@Entity(tableName = "thread_label", primaryKeys = ["threadId", "labelId"])
data class ThreadLabel(val threadId: Long, val labelId: Long)

@Entity(tableName = "message_label", primaryKeys = ["messageId", "labelId"])
data class MessageLabel(val messageId: Long, val labelId: Long)

/** "Always do this for this sender." */
@Entity(tableName = "sender_choice")
data class SenderChoice(
    @PrimaryKey val address: String,
    val section: Section? = null,
    val hasLabel: Boolean = false,
    val label: Label? = null,
)

data class ListRow(
    @Embedded(prefix = "t_") val thread: ThreadRow,
    @Embedded(prefix = "m_") val message: MessageRow,
    val unread: Int,
)

private const val COLUMNS = """
    t.threadId t_threadId, t.address t_address, t.name t_name, t.photo t_photo, t.section t_section,
    t.unknownSender t_unknownSender, t.userSection t_userSection, t.pinned t_pinned, t.archived t_archived,
    t.blocked t_blocked, t.trusted t_trusted, t.draft t_draft, t.sim t_sim, t.simByUser t_simByUser,
    m.id m_id, m.threadId m_threadId, m.address m_address, m.body m_body, m.date m_date, m.incoming m_incoming,
    m.read m_read, m.status m_status, m.label m_label, m.suspicious m_suspicious, m.code m_code,
    m.labelByUser m_labelByUser, m.partsLeft m_partsLeft, m.reportsLeft m_reportsLeft, m.attachments m_attachments"""
private const val NEWEST = "SELECT id FROM message WHERE threadId = t.threadId"
private const val UNREAD = "SELECT COUNT(*) FROM message u WHERE u.threadId = t.threadId AND u.incoming = 1 AND u.read = 0"
private const val NOT_IN_FOLDER =
    "NOT EXISTS (SELECT 1 FROM thread_label tl JOIN user_label ul ON ul.id = tl.labelId WHERE tl.threadId = t.threadId AND ul.keepOut = 1)"
private const val ORDER = "ORDER BY t.pinned DESC, m.date DESC, m.id DESC"

@Dao
interface MessageDao {
    @Upsert suspend fun save(rows: List<MessageRow>)
    @Query("SELECT * FROM message WHERE id = :id") suspend fun message(id: Long): MessageRow?
    @Query("SELECT * FROM message WHERE id IN (:ids)") suspend fun messages(ids: List<Long>): List<MessageRow>
    @Query("SELECT id FROM message") suspend fun messageIds(): List<Long>
    @Query("SELECT * FROM message WHERE threadId = :threadId ORDER BY date DESC, id DESC LIMIT :limit") suspend fun newest(threadId: Long, limit: Int): List<MessageRow>
    @Query("SELECT * FROM message WHERE threadId = :threadId ORDER BY date DESC, id DESC LIMIT :limit") fun conversation(threadId: Long, limit: Int): Flow<List<MessageRow>>
    @Query("SELECT body FROM message WHERE threadId = :threadId AND incoming = 1 ORDER BY date DESC, id DESC LIMIT 50") suspend fun recentReceived(threadId: Long): List<String>
    @Query("SELECT body FROM message WHERE threadId = :threadId AND incoming = 0 ORDER BY date DESC, id DESC LIMIT 50") suspend fun recentReplies(threadId: Long): List<String>
    @Query("SELECT id FROM message WHERE threadId = :threadId") suspend fun idsIn(threadId: Long): List<Long>
    @Query("SELECT DISTINCT threadId FROM message") suspend fun threadIds(): List<Long>
    @Query("UPDATE message SET read = 1 WHERE threadId = :threadId") suspend fun markRead(threadId: Long)
    @Query("UPDATE message SET status = :status, partsLeft = :partsLeft WHERE id = :id") suspend fun setStatus(id: Long, status: SendStatus, partsLeft: Int)
    /** One tap, one attempt: only the first of two taps changes anything. */
    @Query("UPDATE message SET status = 'SENDING' WHERE id = :id AND status = 'FAILED'") suspend fun claimRetry(id: Long): Int
    @Query("SELECT * FROM message WHERE status = 'SENDING' AND incoming = 0 AND date < :before AND id < :limit") suspend fun stuck(before: Long, limit: Long): List<MessageRow>
    @Query("UPDATE message SET reportsLeft = :left WHERE id = :id") suspend fun setReports(id: Long, left: Int)
    @Query("UPDATE message SET read = 1 WHERE id = :id") suspend fun markMessageRead(id: Long)
    @Query("DELETE FROM message WHERE id IN (:ids)") suspend fun deleteMessages(ids: List<Long>)
    @Query("DELETE FROM message_label WHERE messageId IN (:ids)") suspend fun deleteLabelsOf(ids: List<Long>)
    @Query("SELECT * FROM message WHERE label = 'OTP' AND incoming = 1 AND date >= :from AND date <= :to") suspend fun codes(from: Long, to: Long): List<MessageRow>

    @Upsert suspend fun save(row: ThreadRow)
    @Query("SELECT * FROM thread WHERE threadId = :threadId") suspend fun thread(threadId: Long): ThreadRow?
    @Query("SELECT * FROM thread WHERE threadId = :threadId") fun watchThread(threadId: Long): Flow<ThreadRow?>
    @Query("SELECT * FROM thread WHERE address = :address LIMIT 1") suspend fun threadFor(address: String): ThreadRow?
    @Query("DELETE FROM thread WHERE threadId = :threadId") suspend fun deleteThread(threadId: Long)
    @Query("DELETE FROM thread_label WHERE threadId = :threadId") suspend fun deleteLabelsOfThread(threadId: Long)
    @Query("UPDATE thread SET draft = :draft WHERE threadId = :threadId") suspend fun setDraft(threadId: Long, draft: String)

    @Query("SELECT $COLUMNS, ($UNREAD) unread FROM thread t JOIN message m ON m.id = ($NEWEST ORDER BY date DESC, id DESC LIMIT 1) WHERE t.archived = 0 AND t.blocked = 0 AND t.section = :section AND $NOT_IN_FOLDER $ORDER")
    fun recent(section: Section): Flow<List<ListRow>>

    @Query("SELECT $COLUMNS, ($UNREAD) unread FROM thread t JOIN message m ON m.id = ($NEWEST ORDER BY date DESC, id DESC LIMIT 1) WHERE t.archived = 0 AND t.blocked = 0 $ORDER")
    fun everything(): Flow<List<ListRow>>

    @Query("SELECT $COLUMNS, ($UNREAD) unread FROM thread t JOIN message m ON m.id = ($NEWEST ORDER BY date DESC, id DESC LIMIT 1) WHERE t.archived = 1 AND t.blocked = 0 $ORDER")
    fun archived(): Flow<List<ListRow>>

    @Query("SELECT $COLUMNS, ($UNREAD) unread FROM thread t JOIN message m ON m.id = ($NEWEST ORDER BY date DESC, id DESC LIMIT 1) WHERE t.blocked = 1 $ORDER")
    fun blocked(): Flow<List<ListRow>>

    /** One row per conversation, showing its newest message of this kind, so a code never covers a transaction. */
    @Query("SELECT $COLUMNS, ($UNREAD AND u.label = :label) unread FROM thread t JOIN message m ON m.id = ($NEWEST AND label = :label ORDER BY date DESC, id DESC LIMIT 1) WHERE t.archived = 0 AND t.blocked = 0 $ORDER")
    fun byLabel(label: Label): Flow<List<ListRow>>

    /** One row per code. */
    @Query("SELECT $COLUMNS, (CASE WHEN m.read = 0 THEN 1 ELSE 0 END) unread FROM message m JOIN thread t ON t.threadId = m.threadId WHERE m.label = 'OTP' AND m.incoming = 1 AND t.blocked = 0 ORDER BY m.date DESC, m.id DESC")
    fun codeList(): Flow<List<ListRow>>

    /** Whole conversations with the label first, then single messages. */
    @Query("SELECT $COLUMNS, ($UNREAD) unread FROM thread t JOIN thread_label l ON l.threadId = t.threadId AND l.labelId = :labelId JOIN message m ON m.id = ($NEWEST ORDER BY date DESC, id DESC LIMIT 1) WHERE t.blocked = 0 $ORDER")
    fun threadsWith(labelId: Long): Flow<List<ListRow>>

    @Query("SELECT $COLUMNS, 0 unread FROM message m JOIN message_label l ON l.messageId = m.id AND l.labelId = :labelId JOIN thread t ON t.threadId = m.threadId WHERE t.blocked = 0 ORDER BY m.date DESC")
    fun messagesWith(labelId: Long): Flow<List<ListRow>>

    @Query("SELECT $COLUMNS, 0 unread FROM message m JOIN thread t ON t.threadId = m.threadId WHERE t.blocked = 0 AND (m.body LIKE '%' || :text || '%' ESCAPE '\\' OR t.name LIKE '%' || :text || '%' ESCAPE '\\' OR t.address LIKE '%' || :text || '%' ESCAPE '\\') ORDER BY m.date DESC LIMIT 200")
    suspend fun search(text: String): List<ListRow>

    @Query("SELECT COUNT(*) FROM message m JOIN thread t ON t.threadId = m.threadId WHERE m.incoming = 1 AND m.read = 0 AND t.blocked = 0 AND t.archived = 0 AND t.section = :section")
    fun unread(section: Section): Flow<Int>

    @Insert suspend fun add(label: UserLabel): Long
    @Upsert suspend fun save(label: UserLabel)
    @Query("SELECT * FROM user_label ORDER BY name COLLATE NOCASE") fun userLabels(): Flow<List<UserLabel>>
    @Query("DELETE FROM user_label WHERE id = :id") suspend fun deleteUserLabel(id: Long)
    @Query("DELETE FROM thread_label WHERE labelId = :id") suspend fun clearThreadsOf(id: Long)
    @Query("DELETE FROM message_label WHERE labelId = :id") suspend fun clearMessagesOf(id: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(label: ThreadLabel)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(label: MessageLabel)
    @Query("DELETE FROM thread_label WHERE threadId = :threadId AND labelId = :labelId") suspend fun removeFromThread(threadId: Long, labelId: Long)
    @Query("SELECT labelId FROM thread_label WHERE threadId = :threadId") suspend fun labelsOfThread(threadId: Long): List<Long>
    @Query("SELECT COUNT(*) FROM message_label WHERE messageId = :messageId") suspend fun labelsOnMessage(messageId: Long): Int

    @Upsert suspend fun save(choice: SenderChoice)
    @Query("SELECT * FROM sender_choice WHERE address = :address") suspend fun choice(address: String): SenderChoice?
    @Query("SELECT * FROM sender_choice ORDER BY address") fun choices(): Flow<List<SenderChoice>>
    @Query("DELETE FROM sender_choice WHERE address = :address") suspend fun deleteChoice(address: String)
}

class AttachmentText {
    @TypeConverter fun write(all: List<Attachment>): String =
        all.joinToString("\n") { "${it.id}\t${it.type.replace(breaks, " ")}\t${it.name.replace(breaks, " ")}" }

    @TypeConverter fun read(text: String): List<Attachment> = text.lines().mapNotNull { line ->
        line.split('\t').takeIf { it.size == 3 }?.let { (id, type, name) -> Attachment(id.toLong(), type, name) }
    }

    private companion object { val breaks = Regex("[\\t\\r\\n]") }
}

@Database(
    entities = [MessageRow::class, ThreadRow::class, UserLabel::class, ThreadLabel::class, MessageLabel::class, SenderChoice::class],
    version = 1, exportSchema = false,
)
@TypeConverters(AttachmentText::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): MessageDao
    abstract fun backupDao(): BackupDao
}
