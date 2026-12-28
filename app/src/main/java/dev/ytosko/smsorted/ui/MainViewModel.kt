package dev.ytosko.smsorted.ui

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.app
import dev.ytosko.smsorted.cleanup.CleanupJob
import dev.ytosko.smsorted.cleanup.CodeCleanup
import dev.ytosko.smsorted.data.ListRow
import dev.ytosko.smsorted.data.MessageRow
import dev.ytosko.smsorted.data.StorageUnavailable
import dev.ytosko.smsorted.data.UserLabel
import dev.ytosko.smsorted.data.isGroup
import dev.ytosko.smsorted.notify.AndroidNotifier
import dev.ytosko.smsorted.sms.mms.Photo
import dev.ytosko.smsorted.sms.mms.isWaiting
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import dev.ytosko.smsorted.sorting.SenderType
import dev.ytosko.smsorted.sorting.senderType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Area { PERSONAL, BUSINESS, ALL }

sealed interface Tab {
    data object Recent : Tab
    data class Kind(val label: Label) : Tab
    data class Mine(val id: Long) : Tab
}

sealed interface Page {
    data object Lists : Page
    data class Conversation(val threadId: Long, val messageId: Long? = null) : Page
    data class NewMessage(val to: String = "", val text: String = "", val photo: String? = null, val id: Long = System.nanoTime()) : Page
    data object Search : Page
    data object Settings : Page
    data object Labels : Page
    data object Archived : Page
    data object Blocked : Page
    data object Choices : Page
    data object Backup : Page
}

/** A short message at the bottom, with a way back when the action can be undone. */
class Notice(@param:StringRes val text: Int, val undo: (suspend () -> Unit)? = null)

class Shown(val area: Area, val tab: Tab, val rows: List<ListRow>)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    val app = application.app
    val dao = app.database.dao()
    private val organizer = app.organizer

    val pages = mutableStateListOf<Page>(Page.Lists)
    val area = MutableStateFlow(Area.PERSONAL)
    private val tabs = MutableStateFlow(Area.entries.associateWith<Area, Tab> { Tab.Recent })
    val tab: StateFlow<Tab> = combine(area, tabs) { a, t -> t.getValue(a) }.stateIn(viewModelScope, SharingStarted.Eagerly, Tab.Recent)
    val selection = MutableStateFlow(emptySet<Long>())
    val userLabels: StateFlow<List<UserLabel>> = dao.userLabels().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Null until the first answer arrives, so an empty list is never shown by mistake. Rows always travel with the tab they belong to. */
    val shown: StateFlow<Shown?> = combine(area, tabs) { a, t -> a to t.getValue(a) }.flatMapLatest { (a, t) -> rowsFor(a, t).map { Shown(a, t, it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val unreadPersonal = dao.unread(Section.PERSONAL).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val unreadBusiness = dao.unread(Section.BUSINESS).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val noticeChannel = Channel<Notice>(Channel.BUFFERED)
    val notices = noticeChannel.receiveAsFlow()

    private fun rowsFor(area: Area, tab: Tab): Flow<List<ListRow>> = when (tab) {
        Tab.Recent -> when (area) {
            Area.PERSONAL -> dao.recent(Section.PERSONAL)
            Area.BUSINESS -> dao.recent(Section.BUSINESS)
            Area.ALL -> dao.everything()
        }
        is Tab.Kind -> if (tab.label == Label.OTP) dao.codeList() else dao.byLabel(tab.label)
        is Tab.Mine -> combine(dao.threadsWith(tab.id), dao.messagesWith(tab.id)) { whole, single -> (whole + single).distinctBy { it.message.id } }
    }

    fun tabsFor(area: Area, labels: List<UserLabel>): List<Tab> = buildList {
        add(Tab.Recent)
        if (area != Area.PERSONAL) listOf(Label.OTP, Label.BANK, Label.BILL, Label.DELIVERY, Label.PROMO).forEach { add(Tab.Kind(it)) }
        if (area != Area.BUSINESS) labels.forEach { add(Tab.Mine(it.id)) }
    }

    fun show(area: Area) {
        selection.value = emptySet()
        this.area.value = area
    }

    fun show(tab: Tab) {
        selection.value = emptySet()
        tabs.value += area.value to tab
    }

    fun open(page: Page) {
        // On a tablet, choosing another conversation replaces the open one instead of piling up.
        if (page is Page.Conversation) pages.removeAll { it is Page.Conversation || it is Page.NewMessage }
        if (page is Page.NewMessage) pages.removeAll { it is Page.NewMessage }
        if (pages.lastOrNull() != page) pages += page
        if (page is Page.Conversation) read(page.threadId)
    }

    /** A conversation that no longer exists has nothing left to show. */
    fun close(page: Page) { if (pages.size > 1) pages.remove(page) }

    fun back() { if (pages.size > 1) pages.removeAt(pages.lastIndex) }

    fun read(threadId: Long) {
        AndroidNotifier.clear(app, threadId)
        app.scope.launch { organizer.markRead(threadId) }
    }

    fun toggle(threadId: Long) { selection.value = selection.value.let { if (threadId in it) it - threadId else it + threadId } }
    fun clearSelection() { selection.value = emptySet() }

    private fun tell(notice: Notice) { noticeChannel.trySend(notice) }

    fun undo(notice: Notice) { app.scope.launch { notice.undo?.invoke() } }

    fun archive(ids: List<Long>, archived: Boolean = true) = act {
        organizer.archive(ids, archived)
        tell(Notice(if (archived) R.string.archived_notice else R.string.unarchived_notice) { organizer.archive(ids, !archived) })
    }

    fun pin(ids: List<Long>, pinned: Boolean) = act { organizer.pin(ids, pinned) }

    fun move(ids: List<Long>, section: Section) = act {
        ids.forEach { organizer.moveThread(it, section) }
        val other = if (section == Section.PERSONAL) Section.BUSINESS else Section.PERSONAL
        tell(Notice(if (section == Section.PERSONAL) R.string.moved_personal else R.string.moved_business) { ids.forEach { organizer.moveThread(it, other) } })
    }

    fun delete(ids: List<Long>) = act {
        organizer.deleteThreads(ids)
        tell(Notice(R.string.deleted_notice))
    }

    fun deleteMessage(id: Long) = act { organizer.deleteMessages(listOf(id)) }

    /** Numbers use the phone's own block list, which also covers calls. Businesses are silenced here instead. */
    fun block(threadId: Long, address: String, blocked: Boolean) = act {
        if (!isGroup(address) && senderType(address) != SenderType.NAME) SystemBlockList(app).set(address, blocked)
        organizer.setBlocked(threadId, blocked)
        tell(Notice(if (blocked) R.string.blocked_notice else R.string.unblocked_notice))
    }

    fun trust(threadId: Long) = act { organizer.trust(threadId) }

    fun setLabel(message: MessageRow, label: Label?, always: Boolean) = act {
        organizer.setLabel(message.id, label, always)
        tell(Notice(if (always) R.string.label_always_notice else R.string.label_changed_notice))
    }

    fun addToLabel(threadIds: List<Long>, labelId: Long) = act {
        organizer.labelThreads(threadIds, labelId)
        tell(Notice(R.string.added_to_label) { threadIds.forEach { organizer.unlabelThread(it, labelId) } })
    }

    fun addMessageToLabel(messageId: Long, labelId: Long) = act {
        organizer.labelMessage(messageId, labelId)
        tell(Notice(R.string.added_to_label))
    }

    fun saveLabel(label: UserLabel, then: suspend (Long) -> Unit = {}) = act { then(if (label.id == 0L) dao.add(label) else { dao.save(label); label.id }) }

    fun deleteLabel(id: Long) = act {
        Area.entries.forEach { if (tabs.value[it] == Tab.Mine(id)) tabs.value += it to Tab.Recent }
        organizer.deleteUserLabel(id)
    }

    fun forgetChoice(address: String) = act { organizer.forgetChoice(address) }

    fun send(address: String, text: String, photo: Photo? = null, sim: Int? = null, simByUser: Boolean = false, failed: () -> Unit = {}, then: (Long) -> Unit = {}) = act {
        val id = try {
            app.outgoing.send(address, text, photo, sim, simByUser)
        } catch (_: Exception) {
            // The phone's storage refused it, for example because another app is the SMS app now.
            viewModelScope.launch { failed() }
            return@act tell(Notice(R.string.mms_not_sent))
        } ?: return@act
        organizer.message(id)?.let { row -> viewModelScope.launch { then(row.threadId) } }
    }

    fun useSim(threadId: Long, sim: Int) = act { organizer.useSim(threadId, sim, byUser = true) }

    fun retry(id: Long) = act { if (organizer.message(id)?.isWaiting == true) app.incomingMms.retry(id) else app.outgoing.retry(id) }
    fun saveDraft(threadId: Long, text: String) = act { dao.setDraft(threadId, text) }

    fun setCleanup(on: Boolean) {
        app.settings.change { it.copy(cleanupSince = if (on) System.currentTimeMillis() else null, cleanupOffered = true) }
        CleanupJob.update(app, on)
    }

    suspend fun oldCodes(): List<Long> = CodeCleanup(organizer).oldCodes(System.currentTimeMillis())
    fun deleteCodes(ids: List<Long>) = act { organizer.deleteCodes(ids) }

    val query = MutableStateFlow("")
    val found = MutableStateFlow<List<ListRow>>(emptyList())
    private var searching: Job? = null
    fun search(text: String) {
        query.value = text
        searching?.cancel()
        searching = viewModelScope.launch {
            kotlinx.coroutines.delay(120)
            found.value = organizer.search(text)
        }
    }

    private fun act(block: suspend () -> Unit) {
        app.scope.launch { try { block() } catch (_: StorageUnavailable) { tell(Notice(R.string.not_default)) } }
    }
}
