package dev.ytosko.smsorted.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.app
import dev.ytosko.smsorted.data.Attachment
import dev.ytosko.smsorted.data.MessageRow
import dev.ytosko.smsorted.sms.mms.MmsFiles
import dev.ytosko.smsorted.sms.mms.MmsStore
import dev.ytosko.smsorted.sms.mms.decodeScaled
import dev.ytosko.smsorted.sms.mms.describe
import dev.ytosko.smsorted.sms.mms.isWaiting
import dev.ytosko.smsorted.sms.mms.words
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Recently shown pictures, so scrolling back does not decode them again. Uses at most an eighth of the app's memory. */
private val pictures = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
    override fun sizeOf(key: String, value: ImageBitmap) = (value.width * value.height * 4 / 1024).coerceAtLeast(1)
}

@Composable
fun rememberPicture(uri: String, side: Int): ImageBitmap? {
    val context = LocalContext.current
    val key = "$side $uri"
    val picture by produceState(pictures.get(key), key) {
        value = pictures.get(key) ?: withContext(Dispatchers.IO) {
            runCatching { decodeScaled(context, Uri.parse(uri), side).asImageBitmap() }.getOrNull()
        }?.also { pictures.put(key, it) }
    }
    return picture
}

/** The first picture, for forwarding. */
fun MessageRow.pictureUri(): String? = attachments.firstOrNull { it.isImage }?.let { MmsStore.partUri(it.id).toString() }

/** Whose message this is, in a group. */
@Composable
fun SenderName(address: String) {
    val context = LocalContext.current
    val name by produceState(address, address) { value = withContext(Dispatchers.IO) { context.app.contacts.find(address)?.name } ?: address }
    Text(name, Modifier.padding(start = 14.dp, top = 8.dp), style = Sms.small, color = Sms.colors.mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The parts of an MMS that are not its text. Holding one works like holding the bubble around it. */
@Composable
fun MmsContent(m: MessageRow, ink: Color, hold: () -> Unit) = Column(Modifier.padding(bottom = if (m.body.isEmpty() || m.attachments.isEmpty()) 0.dp else 6.dp), Arrangement.spacedBy(6.dp)) {
    val context = LocalContext.current
    if (m.isWaiting || (m.body.isEmpty() && m.attachments.isEmpty())) {
        Row(Modifier.heightIn(min = 32.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(Icons.picture, null, Modifier.size(20.dp), ink)
            Text(m.words(context), style = Sms.message, color = ink)
        }
    }
    m.attachments.forEach { if (it.isImage) Picture(it, hold) else FileChip(it, hold) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.tapOrHold(hold: () -> Unit, tap: () -> Unit) = combinedClickable(
    onClickLabel = stringResource(R.string.open), role = Role.Button, onLongClickLabel = stringResource(R.string.message_options), onLongClick = hold, onClick = tap,
)

@Composable
private fun Picture(attachment: Attachment, hold: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picture = rememberPicture(MmsStore.partUri(attachment.id).toString(), 1000)
    val ratio = picture?.let { (it.width.toFloat() / it.height).coerceIn(0.5f, 2.5f) } ?: 1f
    Box(
        Modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(12.dp)).background(Sms.colors.selected)
            .tapOrHold(hold) { scope.launch { open(context, attachment) } },
        Alignment.Center,
    ) {
        if (picture != null) Image(picture, stringResource(R.string.photo), Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.picture, stringResource(R.string.photo), Modifier.size(28.dp), Sms.colors.mute)
    }
}

@Composable
private fun FileChip(attachment: Attachment, hold: () -> Unit) {
    val c = Sms.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).background(c.soft).tapOrHold(hold) { scope.launch { open(context, attachment) } }.padding(horizontal = 16.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.folder, null, Modifier.size(18.dp), c.onSoft)
        Text(attachment.name.ifBlank { describe(context, "", listOf(attachment)) }, Modifier.weight(1f, fill = false), style = Sms.preview.strong(), color = c.onSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Other apps cannot read messages, so they get a copy of just this file. */
private suspend fun open(context: Context, attachment: Attachment) {
    val uri = withContext(Dispatchers.IO) {
        runCatching {
            val folder = File(context.cacheDir, "opened").apply { deleteRecursively(); mkdirs() }
            // The name was chosen by the sender, so nothing that could point to another folder stays in it.
            val file = File(folder, attachment.name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").trimStart('.').takeLast(80).ifBlank { "file" })
            context.contentResolver.openInputStream(MmsStore.partUri(attachment.id))!!.use { input -> file.outputStream().use(input::copyTo) }
            MmsFiles(context).uri(file)
        }.getOrNull()
    }
    try {
        if (uri == null) throw ActivityNotFoundException()
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, attachment.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.no_app_for_this, Toast.LENGTH_LONG).show()
    }
}
