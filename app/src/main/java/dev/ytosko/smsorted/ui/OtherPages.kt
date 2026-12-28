package dev.ytosko.smsorted.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ytosko.smsorted.BuildConfig
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.Choices
import dev.ytosko.smsorted.data.ListRow
import dev.ytosko.smsorted.data.Look
import dev.ytosko.smsorted.data.SenderChoice
import dev.ytosko.smsorted.data.ThreadRow
import dev.ytosko.smsorted.data.UserLabel
import dev.ytosko.smsorted.sorting.Section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PageFrame(title: String, back: () -> Unit, content: @Composable () -> Unit) =
    Column(Modifier.fillMaxSize().background(Sms.colors.ground).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            RoundIcon(Icons.back, stringResource(R.string.back), onClick = back)
            Text(title, Modifier.semantics { heading() }, style = Sms.title.copy(fontSize = Sms.heading.fontSize))
        }
        content()
    }

@Composable
private fun Card(title: String? = null, content: @Composable () -> Unit) = Column {
    if (title != null) Text(title, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 7.dp).semantics { heading() }, style = Sms.preview.strong(), color = Sms.colors.mute)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Sms.colors.card).padding(vertical = 5.dp)) { content() }
}

@Composable
private fun Field(value: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier, keyboard: KeyboardOptions = KeyboardOptions.Default, end: @Composable RowScope.() -> Unit = {}) {
    val c = Sms.colors
    BasicTextField(
        value, change, modifier.fillMaxWidth().semantics { contentDescription = hint }, singleLine = true, textStyle = Sms.name.copy(color = c.ink),
        cursorBrush = SolidColor(c.accent), keyboardOptions = keyboard,
        decorationBox = { field ->
            Row(Modifier.heightIn(min = 50.dp).clip(CircleShape).background(c.card).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { if (value.isEmpty()) Text(hint, style = Sms.name, color = c.mute); field() }
                end()
            }
        },
    )
}

@Composable
fun SearchPage(query: String, found: List<ListRow>, search: (String) -> Unit, open: (ListRow) -> Unit, back: () -> Unit) {
    val focus = remember { FocusRequester() }
    val context = LocalContext.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    PageFrame(stringResource(R.string.search), back) {
        Field(query, search, stringResource(R.string.search_hint), Modifier.padding(horizontal = 12.dp).focusRequester(focus), KeyboardOptions(imeAction = ImeAction.Search)) {
            if (query.isNotEmpty()) RoundIcon(Icons.close, stringResource(R.string.clear), tint = Sms.colors.mute) { search("") }
        }
        if (query.isNotBlank() && found.isEmpty()) EmptyNote(Icons.search, stringResource(R.string.nothing_found), stringResource(R.string.nothing_found_more))
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(12.dp)) {
            items(found, key = { it.message.id }) { row ->
                Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { open(row) }.padding(10.dp), Arrangement.spacedBy(14.dp)) {
                    Avatar(row.thread)
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(row.thread.title, Modifier.weight(1f), style = Sms.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(shortTime(context, row.message.date), style = Sms.small, color = Sms.colors.mute)
                        }
                        // Start close to the match, so the reason it was found is visible.
                        val at = row.message.body.indexOf(query.trim(), ignoreCase = true)
                        Text(if (at > 40) "..." + row.message.body.substring(at - 25) else row.message.body, style = Sms.preview, color = Sms.colors.mute, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

data class PhoneEntry(val name: String, val number: String, val photo: String?)

private fun contacts(context: Context, text: String): List<PhoneEntry> {
    if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
    val uri = if (text.isBlank()) Phone.CONTENT_URI else Phone.CONTENT_FILTER_URI.buildUpon().appendPath(text).build()
    val order = if (text.isBlank()) "${Phone.STARRED} DESC, ${Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE" else null
    return context.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.PHOTO_THUMBNAIL_URI), null, null, order)?.use { c ->
        buildList { while (c.moveToNext() && size < 300) add(PhoneEntry(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getString(2))) }
    }.orEmpty().distinctBy { it.name to it.number.filter(Char::isDigit).takeLast(8) }
}

fun looksLikeNumber(text: String) = text.count(Char::isDigit) >= 3 && text.all { it.isDigit() || it in "+-() *#." }

@Composable
fun NewMessagePage(start: Page.NewMessage, back: () -> Unit, send: (String, String) -> Unit) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    var typed by remember { mutableStateOf("") }
    var to by remember { mutableStateOf(start.to.takeIf(String::isNotBlank)?.let { PhoneEntry(it, it, null) }) }
    var text by remember { mutableStateOf(start.text) }
    var entries by remember { mutableStateOf(emptyList<PhoneEntry>()) }
    LaunchedEffect(typed) { entries = withContext(Dispatchers.IO) { contacts(context, typed) } }
    LaunchedEffect(to) { if (to == null) focus.requestFocus() }
    fun choose(entry: PhoneEntry) { to = entry; typed = "" }

    Column(Modifier.fillMaxSize().background(Sms.colors.ground).navigationBarsPadding().imePadding()) {
        Box(Modifier.weight(1f)) {
            PageFrame(stringResource(R.string.new_message), back) {
                val chosen = to
                if (chosen != null) Row(Modifier.padding(horizontal = 12.dp).clip(CircleShape).background(Sms.colors.soft).padding(start = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                    Column { Text(chosen.name, style = Sms.name.strong(), color = Sms.colors.onSoft); if (chosen.name != chosen.number) Text(chosen.number, style = Sms.small, color = Sms.colors.onSoft) }
                    RoundIcon(Icons.close, stringResource(R.string.remove), tint = Sms.colors.onSoft) { to = null }
                } else {
                    Field(typed, { typed = it }, stringResource(R.string.to_hint), Modifier.padding(horizontal = 12.dp).focusRequester(focus), KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next))
                    LazyColumn(contentPadding = PaddingValues(12.dp)) {
                        if (looksLikeNumber(typed)) item(key = "typed") {
                            MenuLine(stringResource(R.string.send_to, typed), Icons.phone) { choose(PhoneEntry(typed.trim(), typed.trim(), null)) }
                        }
                        items(entries, key = { it.name + it.number }) { e ->
                            Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { choose(e) }.padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                                Avatar(ThreadRow(0, e.number, e.name, e.photo, Section.PERSONAL, false))
                                Column { Text(e.name, style = Sms.name); Text(e.number, style = Sms.preview, color = Sms.colors.mute) }
                            }
                        }
                    }
                }
            }
        }
        TextBox(text, { text = it }, stringResource(R.string.text_message), enabled = to != null) { to?.let { send(it.number, text) } }
    }
}

class SettingsActions(
    val back: () -> Unit, val open: (Page) -> Unit, val cleanup: (Boolean) -> Unit, val clearOld: () -> Unit, val sortAgain: () -> Unit,
    val change: ((Choices) -> Choices) -> Unit, val notifications: () -> Unit, val emergency: () -> Unit, val link: (String) -> Unit,
)

const val WEBSITE = "https://smsorted.ytosko.dev"
const val SOURCE = "https://github.com/Ytosko-Inc/smsorted"

@Composable
fun SettingsPage(choices: Choices, actions: SettingsActions) = PageFrame(stringResource(R.string.settings), actions.back) {
    val next = @Composable { androidx.compose.material3.Icon(Icons.next, null, Modifier, Sms.colors.mute) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
        Card(stringResource(R.string.set_sorting)) {
            MenuLine(stringResource(R.string.my_labels), Icons.label, stringResource(R.string.my_labels_detail)) { actions.open(Page.Labels) }
            MenuLine(stringResource(R.string.saved_choices), Icons.check, stringResource(R.string.saved_choices_detail)) { actions.open(Page.Choices) }
            MenuLine(stringResource(R.string.sort_again), Icons.move, stringResource(R.string.sort_again_detail), onClick = actions.sortAgain)
        }
        Card(stringResource(R.string.set_codes)) {
            SwitchLine(stringResource(R.string.cleanup_question_short), stringResource(R.string.cleanup_explained), choices.cleanupSince != null, actions.cleanup)
            MenuLine(stringResource(R.string.clear_old_codes), Icons.trash, stringResource(R.string.clear_old_codes_detail), onClick = actions.clearOld)
        }
        Card(stringResource(R.string.set_notifications)) {
            MenuLine(stringResource(R.string.sounds), Icons.bell, stringResource(R.string.sounds_detail), onClick = actions.notifications)
            SwitchLine(stringResource(R.string.hide_previews), stringResource(R.string.hide_previews_detail), choices.hidePreviews) { on -> actions.change { it.copy(hidePreviews = on) } }
        }
        Card(stringResource(R.string.set_places)) {
            MenuLine(stringResource(R.string.archived), Icons.archive) { actions.open(Page.Archived) }
            MenuLine(stringResource(R.string.blocked), Icons.block) { actions.open(Page.Blocked) }
        }
        Card(stringResource(R.string.set_look)) {
            Row(Modifier.fillMaxWidth().padding(14.dp, 6.dp), Arrangement.spacedBy(6.dp)) {
                listOf(Look.SYSTEM to R.string.look_system, Look.LIGHT to R.string.look_light, Look.DARK to R.string.look_dark).forEach { (look, name) ->
                    val on = choices.look == look
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).background(if (on) Sms.colors.soft else Sms.colors.ground).selectable(on, role = Role.RadioButton) { actions.change { it.copy(look = look) } },
                        Alignment.Center,
                    ) { Text(stringResource(name), style = if (on) Sms.message.strong() else Sms.message, color = if (on) Sms.colors.onSoft else Sms.colors.ink) }
                }
            }
        }
        Card(stringResource(R.string.backup)) {
            MenuLine(stringResource(R.string.backup_line), Icons.folder, stringResource(R.string.backup_line_detail)) { actions.open(Page.Backup) }
        }
        Card(stringResource(R.string.set_advanced)) {
            SwitchLine(stringResource(R.string.delivery_reports), stringResource(R.string.delivery_reports_detail), choices.deliveryReports) { on -> actions.change { it.copy(deliveryReports = on) } }
            MenuLine(stringResource(R.string.emergency_alerts), Icons.warning, stringResource(R.string.emergency_alerts_detail), onClick = actions.emergency)
        }
        Card(stringResource(R.string.set_about)) {
            MenuLine(stringResource(R.string.privacy), Icons.shield, stringResource(R.string.privacy_detail)) { actions.link("$WEBSITE/privacy") }
            MenuLine(stringResource(R.string.source_code), Icons.folder, stringResource(R.string.source_code_detail)) { actions.link(SOURCE) }
            Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), Modifier.padding(20.dp, 10.dp), style = Sms.preview, color = Sms.colors.mute)
        }
    }
}

@Composable
fun LabelsPage(labels: List<UserLabel>, edit: (UserLabel?) -> Unit, back: () -> Unit) = PageFrame(stringResource(R.string.my_labels), back) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp), Arrangement.spacedBy(12.dp)) {
        if (labels.isEmpty()) EmptyNote(Icons.label, stringResource(R.string.no_labels), stringResource(R.string.no_labels_more))
        else Card { labels.forEach { l -> MenuLine(l.name, detail = if (l.keepOut) stringResource(R.string.works_like_folder) else null, end = { Dot(Color(l.color), 12.dp) }) { edit(l) } } }
        BigButton(stringResource(R.string.new_label), Modifier.fillMaxWidth(), Tone.SOFT) { edit(null) }
    }
}

@Composable
fun ChoicesPage(choices: List<SenderChoice>, forget: (String) -> Unit, back: () -> Unit) = PageFrame(stringResource(R.string.saved_choices), back) {
    if (choices.isEmpty()) EmptyNote(Icons.check, stringResource(R.string.no_choices), stringResource(R.string.no_choices_more))
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        items(choices, key = { it.address }) { choice ->
            val section = choice.section?.let { stringResource(if (it == Section.PERSONAL) R.string.personal else R.string.business) }
            val label = if (choice.hasLabel) stringResource(choice.label?.text() ?: R.string.no_label) else null
            Box(Modifier.animateItem()) {
                MenuLine(choice.address, detail = listOfNotNull(section, label).joinToString(", "), end = { SmallButton(stringResource(R.string.remove)) { forget(choice.address) } }) {}
            }
        }
    }
}

/** Archived and blocked conversations: a plain list with one way back for each. */
@Composable
fun ShelfPage(title: String, rows: List<ListRow>, emptyTitle: String, emptyText: String, action: String, act: (ListRow) -> Unit, open: (ListRow) -> Unit, back: () -> Unit) = PageFrame(title, back) {
    if (rows.isEmpty()) EmptyNote(Icons.archive, emptyTitle, emptyText)
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        items(rows, key = { it.thread.threadId }) { row ->
            Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { open(row) }.padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Avatar(row.thread)
                Column(Modifier.weight(1f)) {
                    Text(row.thread.title, style = Sms.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(row.message.body, style = Sms.preview, color = Sms.colors.mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SmallButton(action) { act(row) }
            }
        }
    }
}
