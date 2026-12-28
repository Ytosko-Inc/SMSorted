package dev.ytosko.smsorted.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.MessageRow
import dev.ytosko.smsorted.data.ThreadRow
import dev.ytosko.smsorted.data.UserLabel
import dev.ytosko.smsorted.data.isGroup
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import dev.ytosko.smsorted.sorting.SenderType
import dev.ytosko.smsorted.sorting.senderType

/** Something the user has to answer or choose, shown over the current screen. */
sealed interface Prompt {
    data class Thread(val thread: ThreadRow) : Prompt
    data class Message(val message: MessageRow) : Prompt
    data class PickLabel(val pick: (Long) -> Unit) : Prompt
    data class EditLabel(val label: UserLabel?, val then: suspend (Long) -> Unit = {}) : Prompt
    data class Confirm(val title: Int, val text: String, val yes: Int, val danger: Boolean = true, val action: () -> Unit) : Prompt
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(close: () -> Unit, content: @Composable () -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Sms.colors.card, contentColor = Sms.colors.ink) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 10.dp)) { content() }
    }

@Composable
fun ConfirmDialog(ask: Prompt.Confirm, close: () -> Unit) = AlertDialog(
    onDismissRequest = close,
    containerColor = Sms.colors.card,
    title = { Text(stringResource(ask.title), style = Sms.heading) },
    text = { Text(ask.text, style = Sms.message, color = Sms.colors.mute) },
    dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel), style = Sms.message.strong(), color = Sms.colors.mute) } },
    confirmButton = {
        TextButton({ close(); ask.action() }) {
            Text(stringResource(ask.yes), style = Sms.message.strong(), color = if (ask.danger) Sms.colors.error else Sms.colors.accent)
        }
    },
)

class ThreadMenuActions(
    val call: () -> Unit, val contact: () -> Unit, val pin: () -> Unit, val move: (Section) -> Unit,
    val label: () -> Unit, val archive: () -> Unit, val block: () -> Unit, val delete: () -> Unit,
)

@Composable
fun ThreadSheet(thread: ThreadRow, actions: ThreadMenuActions, close: () -> Unit) = Sheet(close) {
    val person = !isGroup(thread.address) && senderType(thread.address) != SenderType.NAME
    @Composable
    fun line(text: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, danger: Boolean = false, action: () -> Unit) =
        MenuLine(stringResource(text), icon, danger = danger) { close(); action() }
    Text(thread.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = Sms.heading, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (person) {
        line(R.string.call, Icons.phone, action = actions.call)
        line(if (thread.name == null) R.string.add_contact else R.string.view_contact, Icons.person, action = actions.contact)
    }
    line(if (thread.pinned) R.string.unpin else R.string.pin, Icons.pin, action = actions.pin)
    if (thread.section == Section.PERSONAL) line(R.string.move_to_business, Icons.move) { actions.move(Section.BUSINESS) }
    else line(R.string.move_to_personal, Icons.move) { actions.move(Section.PERSONAL) }
    line(R.string.add_label, Icons.label, action = actions.label)
    line(if (thread.archived) R.string.unarchive else R.string.archive, Icons.archive, action = actions.archive)
    HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = Sms.colors.line)
    line(if (thread.blocked) R.string.unblock else R.string.block, Icons.block, action = actions.block)
    line(R.string.delete_conversation, Icons.trash, danger = true, action = actions.delete)
}

class MessageMenuActions(
    val copy: () -> Unit, val forward: () -> Unit, val setLabel: (Label?, Boolean) -> Unit,
    val addLabel: () -> Unit, val report: () -> Unit, val delete: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageSheet(message: MessageRow, sender: String, actions: MessageMenuActions, close: () -> Unit) = Sheet(close) {
    val c = Sms.colors
    if (message.incoming) {
        var always by remember { mutableStateOf(false) }
        Text(stringResource(R.string.what_is_this), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = Sms.heading)
        FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            (Label.entries + null).forEach { label ->
                val on = label == message.label
                Box(Modifier.heightIn(min = 48.dp).selectable(on, role = Role.RadioButton) { close(); actions.setLabel(label, always) }, Alignment.Center) {
                    Row(
                        Modifier.clip(CircleShape).background(if (on) c.soft else c.ground).padding(horizontal = 14.dp, vertical = 9.dp),
                        Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
                    ) {
                        if (label != null) Dot(label.dot(), 8.dp)
                        Text(stringResource(label?.text() ?: R.string.no_label), style = Sms.message, color = if (on) c.onSoft else c.ink)
                    }
                }
            }
        }
        SwitchLine(stringResource(R.string.always_for, sender), null, always) { always = it }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = c.line)
    }
    if (message.body.isNotEmpty()) MenuLine(stringResource(R.string.copy_text), Icons.copy) { close(); actions.copy() }
    MenuLine(stringResource(R.string.forward), Icons.forward) { close(); actions.forward() }
    MenuLine(stringResource(R.string.add_label), Icons.label) { close(); actions.addLabel() }
    if (message.incoming) MenuLine(stringResource(R.string.report_wrong), Icons.shield, stringResource(R.string.report_wrong_detail)) { close(); actions.report() }
    MenuLine(stringResource(R.string.delete_message), Icons.trash, danger = true) { close(); actions.delete() }
}

@Composable
fun SwitchLine(text: String, detail: String?, on: Boolean, change: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 54.dp).toggleable(on, role = Role.Switch, onValueChange = change).padding(horizontal = 20.dp, vertical = 9.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(text, style = Sms.name)
        if (detail != null) Text(detail, style = Sms.preview, color = Sms.colors.mute)
    }
    Switch(on, null)
}

@Composable
fun PickLabelSheet(labels: List<UserLabel>, pick: (Long) -> Unit, create: () -> Unit, close: () -> Unit) = Sheet(close) {
    Text(stringResource(R.string.add_label), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = Sms.heading)
    labels.forEach { label ->
        MenuLine(label.name, detail = if (label.keepOut) stringResource(R.string.works_like_folder) else null, end = { Dot(Color(label.color), 12.dp) }) { close(); pick(label.id) }
    }
    MenuLine(stringResource(R.string.new_label), Icons.plus) { close(); create() }
}

@Composable
fun EditLabelSheet(label: UserLabel?, save: (UserLabel) -> Unit, delete: (() -> Unit)?, close: () -> Unit) = Sheet(close) {
    val c = Sms.colors
    var name by remember { mutableStateOf(label?.name.orEmpty()) }
    var color by remember { mutableIntStateOf(label?.color ?: userLabelColors.first()) }
    var folder by remember { mutableStateOf(label?.keepOut ?: false) }
    val hint = stringResource(R.string.label_name)
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp)) {
        Text(stringResource(if (label == null) R.string.new_label else R.string.edit_label), Modifier.padding(top = 8.dp), style = Sms.heading)
        BasicTextField(
            name, { name = it.take(24) }, Modifier.fillMaxWidth().semantics { contentDescription = hint }, singleLine = true,
            textStyle = Sms.name.copy(color = c.ink), cursorBrush = SolidColor(c.accent),
            decorationBox = {
                Box(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(CircleShape).background(c.ground).padding(horizontal = 18.dp), Alignment.CenterStart) {
                    if (name.isEmpty()) Text(hint, style = Sms.name, color = c.mute)
                    it()
                }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            userLabelColors.forEachIndexed { i, option ->
                val words = stringResource(R.string.color_number, i + 1)
                Box(Modifier.size(48.dp).selectable(option == color, role = Role.RadioButton) { color = option }.semantics { contentDescription = words }, Alignment.Center) {
                    Box(Modifier.size(30.dp).then(if (option == color) Modifier.border(2.dp, c.ink, CircleShape) else Modifier).padding(5.dp).clip(CircleShape).background(Color(option)))
                }
            }
        }
    }
    SwitchLine(stringResource(R.string.keep_out), stringResource(R.string.keep_out_detail), folder) { folder = it }
    Row(Modifier.padding(20.dp, 10.dp), Arrangement.spacedBy(8.dp)) {
        if (delete != null) BigButton(stringResource(R.string.delete), Modifier.weight(1f), Tone.PLAIN) { close(); delete() }
        BigButton(stringResource(R.string.save), Modifier.weight(1f), enabled = name.isNotBlank()) {
            close(); save(UserLabel(label?.id ?: 0, name.trim(), color, folder))
        }
    }
}
