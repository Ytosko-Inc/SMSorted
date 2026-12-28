package dev.ytosko.smsorted.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.SortingProgress
import dev.ytosko.smsorted.data.ListRow
import dev.ytosko.smsorted.data.SendStatus
import dev.ytosko.smsorted.data.UserLabel
import dev.ytosko.smsorted.sms.mms.words
import dev.ytosko.smsorted.sorting.Label

class ListActions(
    val open: (ListRow) -> Unit,
    val select: (ListRow) -> Unit,
    val copy: (String) -> Unit,
    val archive: (ListRow) -> Unit,
    val showTab: (Tab) -> Unit,
    val newLabel: () -> Unit,
    val search: () -> Unit,
    val settings: () -> Unit,
    val cleanup: (Boolean) -> Unit,
    val fixDefault: () -> Unit,
)

data class ListState(
    val area: Area,
    val tab: Tab,
    val tabs: List<Tab>,
    val rows: List<ListRow>?,
    val unread: Int,
    val labels: List<UserLabel> = emptyList(),
    val selection: Set<Long> = emptySet(),
    val openThread: Long? = null,
    val progress: SortingProgress? = null,
    val isDefault: Boolean = true,
    val cleanupOn: Boolean = false,
    val offerCleanup: Boolean = false,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListScreen(state: ListState, actions: ListActions, scroll: LazyListState, modifier: Modifier = Modifier) {
    val c = Sms.colors
    val codes = state.tab == Tab.Kind(Label.OTP)
    LazyColumn(modifier.fillMaxSize().background(c.ground), scroll, contentPadding = PaddingValues(bottom = 150.dp)) {
        item(key = "title") {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 26.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(state.area.text()), Modifier.semantics { heading() }, style = Sms.title)
                Text(
                    if (state.unread == 0) stringResource(R.string.all_read) else pluralStringResource(R.plurals.unread_messages, state.unread, state.unread),
                    style = Sms.preview, color = c.mute,
                )
            }
        }
        stickyHeader(key = "tabs") { TabRow(state, actions, scroll) }
        item(key = "notes") {
            Column(Modifier.padding(horizontal = 8.dp)) {
                if (!state.isDefault) NoteCard(stringResource(R.string.not_default), stringResource(R.string.fix_this), warn = true, onClick = actions.fixDefault)
                AnimatedVisibility(state.progress != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    state.progress?.let { Progress(it) }
                }
                if (codes && state.offerCleanup) CleanupOffer(actions.cleanup)
                else if (codes) NoteCard(
                    stringResource(if (state.cleanupOn) R.string.cleanup_on else R.string.cleanup_off),
                    stringResource(if (state.cleanupOn) R.string.change else R.string.turn_on),
                ) { if (state.cleanupOn) actions.settings() else actions.cleanup(true) }
            }
        }
        // A key may appear only once, or the list would crash.
        val rows = state.rows?.distinctBy { rowKey(it, state.tab) }
        if (rows != null && rows.isEmpty() && state.progress == null) item(key = "empty") { Empty(state.tab, state.area) }
        itemsIndexed(rows.orEmpty(), key = { _, r -> rowKey(r, state.tab) }) { i, row ->
            val shape = RoundedCornerShape(
                topStart = if (i == 0) 24.dp else 0.dp, topEnd = if (i == 0) 24.dp else 0.dp,
                bottomStart = if (i == rows!!.lastIndex) 24.dp else 0.dp, bottomEnd = if (i == rows.lastIndex) 24.dp else 0.dp,
            )
            Box(Modifier.animateItem().padding(horizontal = 8.dp).clip(shape).background(c.card)) {
                val selecting = state.selection.isNotEmpty()
                val content = @Composable {
                    Column(Modifier.background(c.card)) {
                        if (codes) CodeRow(row, actions)
                        else MessageRowView(row, row.thread.threadId in state.selection, row.thread.threadId == state.openThread, selecting, showLabel = state.tab !is Tab.Kind, actions)
                        if (i != rows.lastIndex) HorizontalDivider(Modifier.padding(start = 66.dp, end = 16.dp), color = c.line)
                    }
                }
                if (codes || selecting) content() else SwipeToArchive(row, actions.archive, content)
            }
        }
    }
}

private fun rowKey(row: ListRow, tab: Tab) =
    if (tab is Tab.Mine || tab == Tab.Kind(Label.OTP)) "message ${row.message.id}" else "thread ${row.thread.threadId}"

@Composable
private fun SwipeToArchive(row: ListRow, archive: (ListRow) -> Unit, content: @Composable () -> Unit) = key(row.thread.threadId, row.thread.archived) {
    val c = Sms.colors
    SwipeToDismissBox(
        state = rememberSwipeToDismissBoxState(),
        backgroundContent = {
            Row(Modifier.fillMaxSize().background(c.soft).padding(horizontal = 24.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                repeat(2) { Icon(Icons.archive, null, Modifier.size(20.dp), c.onSoft) }
            }
        },
        onDismiss = { archive(row) },
        content = { content() },
    )
}

@Composable
private fun TabRow(state: ListState, actions: ListActions, scroll: LazyListState) {
    val c = Sms.colors
    Row(Modifier.fillMaxWidth().background(c.ground).statusBarsPaddingWhenPinned(scroll).padding(start = 12.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            state.tabs.forEach { tab ->
                val on = tab == state.tab
                val back by animateColorAsState(if (on) c.selected else c.ground, label = "tab")
                Box(
                    Modifier.defaultMinSize(minHeight = 48.dp).selectable(on, role = Role.Tab, interactionSource = null, indication = null) { actions.showTab(tab) },
                    Alignment.Center,
                ) {
                    Text(
                        tab.text(state.labels), Modifier.clip(CircleShape).background(back).padding(horizontal = if (on) 14.dp else 10.dp, vertical = 7.dp),
                        style = if (on) Sms.message.strong() else Sms.message, color = if (on) c.ink else c.mute, maxLines = 1,
                    )
                }
            }
            RoundIcon(Icons.plus, stringResource(R.string.new_label), tint = c.mute, onClick = actions.newLabel)
        }
        RoundIcon(Icons.search, stringResource(R.string.search), onClick = actions.search)
        RoundIcon(Icons.gear, stringResource(R.string.settings), onClick = actions.settings)
    }
}

/** The title scrolls away, so the pinned tabs must then clear the status bar themselves. */
@Composable
private fun Modifier.statusBarsPaddingWhenPinned(scroll: LazyListState): Modifier =
    if (scroll.firstVisibleItemIndex > 0) statusBarsPadding() else this

@Composable
fun Tab.text(labels: List<UserLabel>): String = when (this) {
    Tab.Recent -> stringResource(R.string.recent)
    is Tab.Kind -> stringResource(label.text())
    is Tab.Mine -> labels.firstOrNull { it.id == id }?.name.orEmpty()
}

fun Area.text() = when (this) {
    Area.PERSONAL -> R.string.personal
    Area.BUSINESS -> R.string.business
    Area.ALL -> R.string.all
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageRowView(row: ListRow, selected: Boolean, isOpen: Boolean, selecting: Boolean, showLabel: Boolean, actions: ListActions) {
    val c = Sms.colors
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val back by animateColorAsState(if (selected) c.soft else if (isOpen) c.selected else c.card, label = "row")
    val (thread, message) = row
    val unread = row.unread > 0
    Row(
        Modifier.fillMaxWidth().background(back).combinedClickable(
            onClickLabel = stringResource(if (selecting) R.string.select else R.string.open),
            onLongClickLabel = stringResource(R.string.select),
            onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); actions.select(row) },
        ) { if (selecting) actions.select(row) else actions.open(row) }.heightIn(min = 65.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.padding(top = 5.dp)) { Avatar(thread, selected = selected) }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Text(thread.title, Modifier.weight(1f, fill = false), style = if (unread) Sms.name.strong() else Sms.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (thread.pinned) Icon(Icons.pin, stringResource(R.string.pinned), Modifier.size(13.dp), c.mute)
                }
                val label = message.label
                when {
                    message.suspicious -> Text(stringResource(R.string.maybe_scam), Modifier.clip(CircleShape).background(c.warn).padding(horizontal = 7.dp), style = Sms.small, color = c.onWarn, maxLines = 1)
                    thread.unknownSender -> Text(stringResource(R.string.unknown), style = Sms.small, color = c.mute, maxLines = 1)
                    showLabel && label != null -> LabelTag(stringResource(label.text()), label.dot())
                }
                Text(shortTime(context, message.date), style = Sms.small, color = c.mute, maxLines = 1)
            }
            Row(Modifier.padding(top = 1.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                val draft = thread.draft.isNotBlank()
                val failed = message.status == SendStatus.FAILED && !message.incoming
                val words = message.words(context)
                Text(
                    when {
                        draft -> stringResource(R.string.draft_preview, thread.draft)
                        failed -> stringResource(R.string.failed_preview, words)
                        message.incoming -> words
                        else -> stringResource(R.string.you_preview, words)
                    }.replace('\n', ' '),
                    Modifier.weight(1f).align(Alignment.Top).heightIn(min = 34.dp), style = Sms.preview, color = if (failed) c.error else c.mute, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (message.code != null && !selecting) SmallButton(stringResource(R.string.copy), stringResource(R.string.copy_code, message.code), Modifier.slim(28.dp)) { actions.copy(message.code) }
                else if (unread) Badge(row.unread)
            }
        }
    }
}

@Composable
fun Badge(count: Int) {
    val words = pluralStringResource(R.plurals.unread_messages, count, count)
    Box(
        Modifier.defaultMinSize(18.dp, 18.dp).clip(CircleShape).background(Sms.colors.accent).padding(horizontal = 5.dp).semantics { contentDescription = words },
        Alignment.Center,
    ) { Text(if (count > 99) "99+" else "$count", style = Sms.small.strong(), color = Sms.colors.onAccent) }
}

@Composable
private fun CodeRow(row: ListRow, actions: ListActions) {
    val c = Sms.colors
    val news = if (row.unread > 0) pluralStringResource(R.plurals.unread_messages, row.unread, row.unread) else null
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClickLabel = stringResource(R.string.open)) { actions.open(row) }.semantics { if (news != null) stateDescription = news }.heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Avatar(row.thread)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(row.thread.title, Modifier.weight(1f), style = if (row.unread > 0) Sms.name.strong() else Sms.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(shortTime(LocalContext.current, row.message.date), style = Sms.small, color = c.mute, maxLines = 1)
            }
            Text(row.message.code ?: row.message.body, style = if (row.message.code != null) Sms.code else Sms.preview, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        row.message.code?.let { SmallButton(stringResource(R.string.copy), stringResource(R.string.copy_code, it)) { actions.copy(it) } }
    }
}

@Composable
private fun NoteCard(text: String, action: String, warn: Boolean = false, onClick: () -> Unit) {
    val c = Sms.colors
    Row(
        Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (warn) c.warn else c.card).padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f).padding(vertical = 12.dp), style = Sms.preview, color = if (warn) c.onWarn else c.mute)
        Box(Modifier.defaultMinSize(minHeight = 48.dp).clip(RoundedCornerShape(16.dp)).press(onClick = onClick).padding(horizontal = 12.dp), Alignment.Center) {
            Text(action, style = Sms.preview.strong(), color = if (warn) c.onWarn else c.accent)
        }
    }
}

@Composable
private fun CleanupOffer(answer: (Boolean) -> Unit) {
    val c = Sms.colors
    Column(Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.card).padding(18.dp), Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.cleanup_question), style = Sms.heading)
        Text(stringResource(R.string.cleanup_explained), style = Sms.preview, color = c.mute)
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            BigButton(stringResource(R.string.no_thanks), Modifier.weight(1f), Tone.PLAIN) { answer(false) }
            BigButton(stringResource(R.string.turn_on), Modifier.weight(1f), Tone.SOFT) { answer(true) }
        }
    }
}

@Composable
private fun Progress(p: SortingProgress) {
    val c = Sms.colors
    val part by animateFloatAsState(p.done.toFloat() / p.total.coerceAtLeast(1), label = "progress")
    Column(Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.card).padding(18.dp, 13.dp), Arrangement.spacedBy(9.dp)) {
        Text(stringResource(R.string.sorting_progress, p.done, p.total), style = Sms.preview, color = c.mute)
        LinearProgressIndicator({ part }, Modifier.fillMaxWidth().height(4.dp), color = c.accent, trackColor = c.selected, drawStopIndicator = {})
    }
}

@Composable
private fun Empty(tab: Tab, area: Area) {
    val c = Sms.colors
    val (icon, title, text) = when {
        tab == Tab.Kind(Label.OTP) -> Triple(Icons.clock, R.string.empty_codes, R.string.empty_codes_more)
        tab is Tab.Mine -> Triple(Icons.label, R.string.empty_label, R.string.empty_label_more)
        tab is Tab.Kind || area == Area.BUSINESS -> Triple(Icons.shop, R.string.empty_business, R.string.empty_business_more)
        else -> Triple(Icons.person, R.string.empty_personal, R.string.empty_personal_more)
    }
    EmptyNote(icon, stringResource(title), stringResource(text), c)
}

@Composable
fun EmptyNote(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, c: Palette = Sms.colors) =
    Column(Modifier.fillMaxWidth().padding(40.dp, 70.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Box(Modifier.padding(bottom = 10.dp).size(64.dp).clip(CircleShape).background(c.soft), Alignment.Center) { Icon(icon, null, Modifier.size(28.dp), c.onSoft) }
        Text(title, style = Sms.heading, textAlign = TextAlign.Center)
        Text(text, style = Sms.message, color = c.mute, textAlign = TextAlign.Center)
    }
