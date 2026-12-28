package dev.ytosko.smsorted.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.ThreadRow
import dev.ytosko.smsorted.data.samePerson
import dev.ytosko.smsorted.sorting.Section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

/** Who a new message goes to: the chosen people, then a field to add one more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Recipients(chosen: List<PhoneEntry>, change: (List<PhoneEntry>) -> Unit) {
    val context = LocalContext.current
    val c = Sms.colors
    val focus = remember { FocusRequester() }
    var typed by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf(emptyList<PhoneEntry>()) }
    LaunchedEffect(typed) { entries = withContext(Dispatchers.IO) { contacts(context, typed) } }
    LaunchedEffect(chosen.isEmpty()) { if (chosen.isEmpty()) focus.requestFocus() }
    fun choose(entry: PhoneEntry) {
        if (chosen.none { samePerson(it.number, entry.number) }) change(chosen + entry)
        typed = ""
    }

    if (chosen.isNotEmpty()) FlowRow(
        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).heightIn(max = 170.dp).verticalScroll(rememberScrollState()),
        Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp),
    ) {
        chosen.forEach { person ->
            Row(Modifier.clip(CircleShape).background(c.soft).padding(start = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(person.name, style = Sms.name.strong(), color = c.onSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (person.name != person.number) Text(person.number, style = Sms.small, color = c.onSoft, maxLines = 1)
                }
                RoundIcon(Icons.close, stringResource(R.string.remove), tint = c.onSoft) { change(chosen - person) }
            }
        }
    }
    Field(
        typed, { typed = it }, stringResource(if (chosen.isEmpty()) R.string.to_hint else R.string.add_person),
        Modifier.padding(horizontal = 12.dp).focusRequester(focus), KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
    )
    // Once somebody is chosen, the list only comes back when the user looks for another person.
    if (chosen.isEmpty() || typed.isNotBlank()) LazyColumn(contentPadding = PaddingValues(12.dp)) {
        if (looksLikeNumber(typed)) item(key = "typed") {
            MenuLine(stringResource(R.string.send_to, typed), Icons.phone) { choose(PhoneEntry(typed.trim(), typed.trim(), null)) }
        }
        items(entries, key = { it.name + it.number }) { e ->
            Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { choose(e) }.padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Avatar(ThreadRow(0, e.number, e.name, e.photo, Section.PERSONAL, false))
                Column { Text(e.name, style = Sms.name); Text(e.number, style = Sms.preview, color = c.mute) }
            }
        }
    }
}
