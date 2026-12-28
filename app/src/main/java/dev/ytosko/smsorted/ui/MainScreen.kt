package dev.ytosko.smsorted.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.ListRow
import dev.ytosko.smsorted.data.MessageRow
import dev.ytosko.smsorted.data.ThreadRow
import dev.ytosko.smsorted.data.isGroup
import dev.ytosko.smsorted.notify.copyCode
import dev.ytosko.smsorted.sms.pickSim
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import dev.ytosko.smsorted.sorting.SenderType
import dev.ytosko.smsorted.sorting.senderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Things only the activity can do, such as opening other apps. */
class Outside(
    val makeDefault: () -> Unit, val call: (String) -> Unit, val contact: (String) -> Unit, val link: (String) -> Unit,
    val notifications: () -> Unit, val emergency: () -> Unit, val report: (MessageRow) -> Unit,
)

@Composable
fun MainScreen(vm: MainViewModel, isDefault: Boolean, outside: Outside) {
    val c = Sms.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var prompt by remember { mutableStateOf<Prompt?>(null) }
    val undo = stringResource(R.string.undo)
    val copied = stringResource(R.string.copied)
    fun copy(text: String, code: Boolean) {
        copyCode(context, text)
        scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(copied, duration = SnackbarDuration.Short) }
    }
    LaunchedEffect(Unit) {
        vm.notices.collect { notice ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val answer = snackbar.showSnackbar(context.getString(notice.text), if (notice.undo != null) undo else null, duration = SnackbarDuration.Short)
                if (answer == SnackbarResult.ActionPerformed) vm.undo(notice)
            }
        }
    }
    val selection by vm.selection.collectAsStateWithLifecycle()
    val labels by vm.userLabels.collectAsStateWithLifecycle()
    BackHandler(vm.pages.size > 1) { vm.back() }
    BackHandler(selection.isNotEmpty()) { vm.clearSelection() }

    val confirmDelete = { ids: List<Long> ->
        prompt = Prompt.Confirm(R.string.delete_conversation_q, context.resources.getQuantityString(R.plurals.delete_conversations_text, ids.size, ids.size), R.string.delete) {
            vm.clearSelection()
            if (vm.pages.any { it is Page.Conversation && it.threadId in ids }) vm.pages.removeAll { it is Page.Conversation && it.threadId in ids }
            vm.delete(ids)
        }
    }
    val confirmBlock = { thread: ThreadRow ->
        if (thread.blocked) vm.block(thread.threadId, thread.address, false)
        else prompt = Prompt.Confirm(
            R.string.block_q, context.getString(if (isGroup(thread.address) || senderType(thread.address) == SenderType.NAME) R.string.block_name_text else R.string.block_number_text, thread.title), R.string.block,
        ) { vm.pages.removeAll { it is Page.Conversation }; vm.block(thread.threadId, thread.address, true) }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(c.ground)) {
        val rail = maxWidth >= 600.dp
        val twoPanes = maxWidth >= 840.dp
        val page = vm.pages.last()
        val lists = @Composable {
            ListsPane(vm, isDefault, rail, selection, (page as? Page.Conversation)?.threadId.takeIf { twoPanes }, outside, { copy(it, true) }, { prompt = it }, confirmDelete)
        }
        val detail = @Composable { shown: Page ->
            DetailPane(vm, shown, showBack = !twoPanes, outside, ::copy, { prompt = it }, confirmDelete, confirmBlock)
        }
        Row(Modifier.fillMaxSize()) {
            if (rail) Rail(vm)
            if (twoPanes) {
                Box(Modifier.width(390.dp).fillMaxHeight()) { lists() }
                AnimatedContent(page, Modifier.weight(1f).fillMaxHeight(), transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }, contentKey = ::pageKey, label = "detail") {
                    if (it == Page.Lists) Box(Modifier.fillMaxSize(), Alignment.Center) { EmptyNote(Icons.compose, stringResource(R.string.pick_one), stringResource(R.string.pick_one_more)) }
                    else Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Box(Modifier.widthIn(max = 860.dp)) { detail(it) } }
                }
            } else {
                var depth by remember { mutableIntStateOf(1) }
                val forward = vm.pages.size >= depth
                LaunchedEffect(vm.pages.size) { depth = vm.pages.size }
                AnimatedContent(
                    page, Modifier.weight(1f), contentKey = ::pageKey, label = "page",
                    transitionSpec = {
                        val move = spring<androidx.compose.ui.unit.IntOffset>(0.9f, 480f)
                        if (forward) (slideInHorizontally(move) { it / 3 } + fadeIn(tween(180))) togetherWith (slideOutHorizontally(move) { -it / 6 } + fadeOut(tween(140)))
                        else (slideInHorizontally(move) { -it / 6 } + fadeIn(tween(180))) togetherWith (slideOutHorizontally(move) { it / 3 } + fadeOut(tween(140)))
                    },
                ) { if (it == Page.Lists) lists() else detail(it) }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (page == Page.Lists) 78.dp else 66.dp).widthIn(max = 480.dp))
    }

    when (val p = prompt) {
        null -> Unit
        is Prompt.Confirm -> ConfirmDialog(p) { prompt = null }
        is Prompt.PickLabel -> PickLabelSheet(labels, p.pick, { prompt = Prompt.EditLabel(null) { p.pick(it) } }) { prompt = null }
        is Prompt.EditLabel -> EditLabelSheet(p.label, { vm.saveLabel(it, p.then) }, p.label?.let { l -> { vm.deleteLabel(l.id) } }) { prompt = null }
        is Prompt.Thread -> ThreadSheet(
            p.thread,
            ThreadMenuActions(
                call = { outside.call(p.thread.address) }, contact = { outside.contact(p.thread.address) },
                pin = { vm.pin(listOf(p.thread.threadId), !p.thread.pinned) }, move = { vm.move(listOf(p.thread.threadId), it) },
                label = { prompt = Prompt.PickLabel { vm.addToLabel(listOf(p.thread.threadId), it) } },
                archive = { vm.archive(listOf(p.thread.threadId), !p.thread.archived) },
                block = { confirmBlock(p.thread) }, delete = { confirmDelete(listOf(p.thread.threadId)) },
            ),
        ) { prompt = null }
        is Prompt.Message -> MessageSheet(
            p.message, p.message.address,
            MessageMenuActions(
                copy = { copy(p.message.body, false) }, forward = { vm.open(Page.NewMessage(text = p.message.body, photo = p.message.pictureUri())) },
                setLabel = { label, always -> vm.setLabel(p.message, label, always) },
                addLabel = { prompt = Prompt.PickLabel { vm.addMessageToLabel(p.message.id, it) } }, report = { outside.report(p.message) },
                delete = { prompt = Prompt.Confirm(R.string.delete_message_q, context.getString(R.string.delete_message_text), R.string.delete) { vm.deleteMessage(p.message.id) } },
            ),
        ) { prompt = null }
    }
}

private fun pageKey(page: Page): Any = when (page) {
    is Page.Conversation -> page.threadId
    is Page.NewMessage -> "new ${page.id}"
    else -> page::class
}

@Composable
private fun ListsPane(
    vm: MainViewModel, isDefault: Boolean, rail: Boolean, selection: Set<Long>, openThread: Long?, outside: Outside,
    copy: (String) -> Unit, ask: (Prompt) -> Unit, confirmDelete: (List<Long>) -> Unit,
) {
    val wantedArea by vm.area.collectAsStateWithLifecycle()
    val wantedTab by vm.tab.collectAsStateWithLifecycle()
    val shown by vm.shown.collectAsStateWithLifecycle()
    val area = shown?.area ?: wantedArea
    val tab = shown?.tab ?: wantedTab
    val rows = shown?.rows
    val labels by vm.userLabels.collectAsStateWithLifecycle()
    val personal by vm.unreadPersonal.collectAsStateWithLifecycle()
    val business by vm.unreadBusiness.collectAsStateWithLifecycle()
    val progress by vm.app.progress.collectAsStateWithLifecycle()
    val choices by vm.app.settings.choices.collectAsStateWithLifecycle()
    val places = remember { mutableMapOf<Any, LazyListState>() }
    val scroll = places.getOrPut(area to tab) { LazyListState() }
    val state = ListState(
        area, tab, vm.tabsFor(area, labels), rows,
        unread = when (area) { Area.PERSONAL -> personal; Area.BUSINESS -> business; Area.ALL -> personal + business },
        labels, selection, openThread, progress?.takeIf { it.total > 500 }, isDefault,
        cleanupOn = choices.cleanupSince != null, offerCleanup = !choices.cleanupOffered && choices.cleanupSince == null && (rows?.size ?: 0) >= 3,
    )
    val actions = remember(vm) {
        ListActions(
            open = { vm.open(Page.Conversation(it.thread.threadId, it.message.id)) }, select = { vm.toggle(it.thread.threadId) }, copy = copy,
            archive = { vm.archive(listOf(it.thread.threadId)) }, showTab = vm::show, newLabel = { ask(Prompt.EditLabel(null) { vm.show(Tab.Mine(it)) }) },
            search = { vm.open(Page.Search) }, settings = { vm.open(Page.Settings) }, cleanup = { vm.setCleanup(it) }, fixDefault = outside.makeDefault,
        )
    }
    Box(Modifier.fillMaxSize()) {
        ListScreen(state, actions, scroll)
        // Rows fade out before they reach the floating bar.
        val ground = Sms.colors.ground
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (rail) 40.dp else 112.dp).background(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.75f to ground)))
        val rising = spring<androidx.compose.ui.unit.IntOffset>(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)
        AnimatedVisibility(selection.isNotEmpty(), Modifier.align(Alignment.BottomCenter), slideInVertically(rising) { it } + fadeIn(), slideOutVertically { it } + fadeOut()) {
            SelectionBar(
                rows.orEmpty().filter { it.thread.threadId in selection }.distinctBy { it.thread.threadId }, area, vm::clearSelection,
                pin = { ids, on -> vm.pin(ids, on); vm.clearSelection() }, label = { ids -> ask(Prompt.PickLabel { vm.addToLabel(ids, it); vm.clearSelection() }) },
                move = { ids, to -> vm.move(ids, to); vm.clearSelection() }, archive = { ids -> vm.archive(ids); vm.clearSelection() }, delete = confirmDelete,
            )
        }
        AnimatedVisibility(selection.isEmpty() && !rail, Modifier.align(Alignment.BottomCenter), slideInVertically(rising) { it } + fadeIn(), slideOutVertically { it } + fadeOut()) {
            BottomBar(area, personal, business, vm::show)
        }
        AnimatedVisibility(selection.isEmpty(), Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = if (rail) 20.dp else 86.dp), fadeIn(), fadeOut()) {
            val expanded by remember(scroll) { derivedStateOf { scroll.firstVisibleItemIndex == 0 } }
            ComposeButton(expanded) { vm.open(Page.NewMessage()) }
        }
    }
}

@Composable
private fun ComposeButton(expanded: Boolean, onClick: () -> Unit) {
    val c = Sms.colors
    val words = stringResource(R.string.new_message)
    Row(
        Modifier.shadow(6.dp, CircleShape).clip(CircleShape).background(c.soft).press(label = words, onClick = onClick).height(52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.compose, words, Modifier.size(22.dp), c.onSoft)
        AnimatedVisibility(expanded) { Text(words, Modifier.padding(start = 10.dp, end = 4.dp), style = Sms.message.strong(), color = c.onSoft, maxLines = 1) }
    }
}

private val areas = listOf(Triple(Area.PERSONAL, Icons.person, R.string.personal), Triple(Area.BUSINESS, Icons.shop, R.string.business), Triple(Area.ALL, Icons.all, R.string.all))

@Composable
private fun AreaButton(icon: ImageVector, name: Int, on: Boolean, unread: Int, modifier: Modifier, onClick: () -> Unit) {
    val c = Sms.colors
    val back by animateColorAsState(if (on) c.selected else c.floating, label = "area")
    val news = if (unread > 0) pluralStringResource(R.plurals.unread_messages, unread, unread) else ""
    Column(
        modifier.clip(CircleShape).background(back).selectable(on, role = Role.Tab, onClick = onClick).semantics { if (news.isNotEmpty()) stateDescription = news }.padding(horizontal = 10.dp, vertical = 4.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Box {
            Icon(icon, null, Modifier.size(20.dp), if (on) c.ink else c.mute)
            if (unread > 0) Box(Modifier.align(Alignment.TopEnd).offset(3.dp, (-1).dp)) { Dot(c.accent, 8.dp) }
        }
        Text(stringResource(name), style = if (on) Sms.small.strong() else Sms.small, color = if (on) c.ink else c.mute, maxLines = 1)
    }
}

@Composable
private fun BottomBar(area: Area, personal: Int, business: Int, show: (Area) -> Unit) = Row(
    Modifier.navigationBarsPadding().padding(bottom = 14.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(Sms.colors.floating).padding(4.dp),
) {
    areas.forEach { (a, icon, name) ->
        AreaButton(icon, name, a == area, when (a) { Area.PERSONAL -> personal; Area.BUSINESS -> business; Area.ALL -> 0 }, Modifier.widthIn(min = 88.dp).heightIn(min = 50.dp)) { show(a) }
    }
}

@Composable
private fun Rail(vm: MainViewModel) {
    val area by vm.area.collectAsStateWithLifecycle()
    val personal by vm.unreadPersonal.collectAsStateWithLifecycle()
    val business by vm.unreadBusiness.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxHeight().safeDrawingPadding().widthIn(min = 92.dp).padding(start = 8.dp, end = 4.dp, top = 22.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        areas.forEach { (a, icon, name) ->
            AreaButton(icon, name, a == area, when (a) { Area.PERSONAL -> personal; Area.BUSINESS -> business; Area.ALL -> 0 }, Modifier.widthIn(min = 80.dp).heightIn(min = 60.dp)) { vm.show(a) }
        }
    }
}

@Composable
private fun SelectionBar(
    rows: List<ListRow>, area: Area, clear: () -> Unit, pin: (List<Long>, Boolean) -> Unit, label: (List<Long>) -> Unit,
    move: (List<Long>, Section) -> Unit, archive: (List<Long>) -> Unit, delete: (List<Long>) -> Unit,
) {
    val c = Sms.colors
    val ids = rows.map { it.thread.threadId }
    val allPinned = rows.isNotEmpty() && rows.all { it.thread.pinned }
    val toBusiness = area == Area.PERSONAL || (area == Area.ALL && rows.all { it.thread.section == Section.PERSONAL })
    @Composable
    fun act(icon: ImageVector, name: Int, danger: Boolean = false, onClick: () -> Unit) = Column(
        Modifier.width(66.dp).heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).press(onClick = onClick), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(21.dp), if (danger) c.error else c.ink)
        Text(stringResource(name), style = Sms.small, color = if (danger) c.error else c.ink, maxLines = 1)
    }
    Column(Modifier.navigationBarsPadding().padding(10.dp).shadow(10.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp)).background(c.floating).padding(8.dp)) {
        Row(Modifier.width(340.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(pluralStringResource(R.plurals.selected, rows.size, rows.size), Modifier.weight(1f), style = Sms.name.strong())
            RoundIcon(Icons.close, stringResource(R.string.cancel), onClick = clear)
        }
        Row {
            act(Icons.pin, if (allPinned) R.string.unpin else R.string.pin) { pin(ids, !allPinned) }
            act(Icons.label, R.string.label) { label(ids) }
            act(Icons.move, if (toBusiness) R.string.to_business else R.string.to_personal) { move(ids, if (toBusiness) Section.BUSINESS else Section.PERSONAL) }
            act(Icons.archive, R.string.archive) { archive(ids) }
            act(Icons.trash, R.string.delete, danger = true) { delete(ids) }
        }
    }
}

@Composable
private fun DetailPane(
    vm: MainViewModel, page: Page, showBack: Boolean, outside: Outside, copy: (String, Boolean) -> Unit, ask: (Prompt) -> Unit,
    confirmDelete: (List<Long>) -> Unit, confirmBlock: (ThreadRow) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    when (page) {
        Page.Lists -> Spacer(Modifier)
        is Page.Conversation -> {
            var limit by remember(page.threadId) { mutableIntStateOf(80) }
            val thread by remember(page.threadId) { vm.dao.watchThread(page.threadId) }.collectAsStateWithLifecycle(null)
            val messages by remember(page.threadId, limit) { vm.dao.conversation(page.threadId, limit) }.collectAsStateWithLifecycle(emptyList())
            val choices by vm.app.settings.choices.collectAsStateWithLifecycle()
            val sims = rememberSims()
            // Anything that arrives while the conversation is open has been seen.
            LaunchedEffect(messages.firstOrNull()?.id) { if (messages.any { it.incoming && !it.read }) vm.read(page.threadId) }
            LaunchedEffect(page.messageId, messages.size) {
                if (page.messageId != null && messages.isNotEmpty() && messages.size == limit && limit < 5000 && messages.none { it.id == page.messageId }) limit *= 2
            }
            var wasThere by remember(page.threadId) { mutableStateOf(false) }
            LaunchedEffect(thread == null) { if (thread != null) wasThere = true else if (wasThere) vm.close(page) }
            val expiring by produceState(emptySet<Long>(), messages, thread, choices.cleanupSince) {
                val since = choices.cleanupSince
                value = if (since == null) emptySet() else withContext(Dispatchers.IO) { vm.app.organizer.deletable(messages.filter { it.date >= since }) }.toSet()
            }
            thread?.let { t ->
                val sim = if (sims.size > 1) pickSim(sims, t.sim, usualSim()) else null
                ConversationScreen(
                    t, messages, page.messageId, expiring,
                    ConversationActions(
                        back = if (showBack) vm::back else null, menu = { ask(Prompt.Thread(t)) }, send = { vm.send(t.address, it, sim = sim) { used -> if (used != t.threadId) vm.open(Page.Conversation(used)) } }, retry = { vm.retry(it.id) },
                        copy = { copy(it, true) }, hold = { ask(Prompt.Message(it)) },
                        openLink = { url, risky -> if (risky) ask(Prompt.Confirm(R.string.open_link_q, context.getString(R.string.open_link_text, url), R.string.open_anyway) { outside.link(url) }) else outside.link(url) },
                        block = { confirmBlock(t) }, trust = { vm.trust(t.threadId) }, loadMore = { if (messages.size >= limit) limit += 120 }, draft = { vm.saveDraft(t.threadId, it) },
                        sim = if (sim != null) ({ SimButton(sims, sim) { vm.useSim(t.threadId, it) } }) else null,
                        sendPhoto = { text, photo -> vm.send(t.address, text, photo, sim) },
                        notDefault = if (vm.app.isDefault) null else outside.makeDefault,
                    ),
                )
            }
        }
        is Page.NewMessage -> NewMessagePage(page, vm::back) { out -> vm.send(out.to, out.text, out.photo, out.sim, out.simByUser, out.failed) { vm.close(page); vm.open(Page.Conversation(it)) } }
        Page.Search -> {
            val query by vm.query.collectAsStateWithLifecycle()
            val found by vm.found.collectAsStateWithLifecycle()
            SearchPage(query, found, vm::search, { vm.open(Page.Conversation(it.thread.threadId, it.message.id)) }, vm::back)
        }
        Page.Settings -> {
            val choices by vm.app.settings.choices.collectAsStateWithLifecycle()
            SettingsPage(
                choices,
                SettingsActions(
                    vm::back, vm::open, vm::setCleanup,
                    clearOld = {
                        scope.launch {
                            val old = vm.oldCodes()
                            ask(
                                if (old.isEmpty()) Prompt.Confirm(R.string.clear_old_codes, context.getString(R.string.no_old_codes), R.string.ok, danger = false) {}
                                else Prompt.Confirm(R.string.clear_old_codes, context.resources.getQuantityString(R.plurals.clear_codes_text, old.size, old.size), R.string.delete) { vm.deleteCodes(old) },
                            )
                        }
                    },
                    sortAgain = { vm.app.sync(contactsChanged = true, everything = true) }, change = vm.app.settings::change, notifications = outside.notifications, emergency = outside.emergency, link = outside.link,
                ),
            )
        }
        Page.Labels -> {
            val labels by vm.userLabels.collectAsStateWithLifecycle()
            LabelsPage(labels, { ask(Prompt.EditLabel(it)) }, vm::back)
        }
        Page.Choices -> {
            val saved by remember { vm.dao.choices() }.collectAsStateWithLifecycle(emptyList())
            ChoicesPage(saved, vm::forgetChoice, vm::back)
        }
        Page.Backup -> BackupScreen(vm.app, outside.makeDefault, vm::back)
        Page.Archived, Page.Blocked -> {
            val blocked = page == Page.Blocked
            val rows by remember(page) { if (blocked) vm.dao.blocked() else vm.dao.archived() }.collectAsStateWithLifecycle(emptyList())
            ShelfPage(
                stringResource(if (blocked) R.string.blocked else R.string.archived), rows, stringResource(if (blocked) R.string.no_blocked else R.string.no_archived),
                stringResource(if (blocked) R.string.no_blocked_more else R.string.no_archived_more), stringResource(if (blocked) R.string.unblock else R.string.unarchive),
                { if (blocked) vm.block(it.thread.threadId, it.thread.address, false) else vm.archive(listOf(it.thread.threadId), false) },
                { vm.open(Page.Conversation(it.thread.threadId)) }, vm::back,
            )
        }
    }
}
