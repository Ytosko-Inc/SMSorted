package dev.ytosko.smsorted.ui

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.ThreadRow
import dev.ytosko.smsorted.sorting.Label
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun Label.text(): Int = when (this) {
    Label.OTP -> R.string.label_otp
    Label.BANK -> R.string.label_bank
    Label.BILL -> R.string.label_bill
    Label.DELIVERY -> R.string.label_delivery
    Label.PROMO -> R.string.label_promo
}

val ThreadRow.title get() = name ?: address

/** Today shows a time, this year a day, older a full date, always in the phone's own format. */
fun shortTime(context: Context, date: Long, now: Long = System.currentTimeMillis()): String = when {
    DateUtils.isToday(date) -> DateFormat.getTimeFormat(context).format(date)
    now - date in 0..(300L * DateUtils.DAY_IN_MILLIS) ->
        DateUtils.formatDateTime(context, date, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)
    else -> DateUtils.formatDateTime(context, date, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR)
}

/** Buttons sink slightly under the finger, so a tap always feels answered. */
@Composable
fun Modifier.press(enabled: Boolean = true, label: String? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "press")
    return scale(scale).clickable(source, ripple(), enabled, label, Role.Button, onClick)
}

@Composable
fun Avatar(thread: ThreadRow, size: Dp = 36.dp, selected: Boolean = false) {
    val colors = Sms.colors
    val photo = rememberPhoto(thread.photo)
    val letter = thread.title.firstOrNull { it.isLetter() }?.uppercase()?.takeIf { thread.name != null || thread.address.any(Char::isLetter) }
    val (back, front) = when {
        selected -> colors.accent to colors.onAccent
        letter == null -> colors.gray to colors.onGray
        else -> colors.people[(thread.address.hashCode() % colors.people.size).absoluteValue]
    }
    Box(Modifier.size(size).clip(CircleShape).background(back).clearAndSetSemantics {}, Alignment.Center) {
        when {
            selected -> Icon(Icons.check, null, Modifier.size(size * 0.55f), front)
            photo != null -> Image(photo, null, Modifier.size(size), contentScale = ContentScale.Crop)
            letter != null -> Text(letter, color = front, style = if (size > 40.dp) Sms.heading else Sms.name.strong())
            else -> Icon(Icons.person, null, Modifier.size(size * 0.55f), front)
        }
    }
}

@Composable
private fun rememberPhoto(uri: String?): ImageBitmap? {
    val context = LocalContext.current
    val photo by produceState<ImageBitmap?>(null, uri) {
        value = uri?.let {
            withContext(Dispatchers.IO) {
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(it))) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    return photo
}

@Composable
fun Dot(color: Color, size: Dp = 6.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

@Composable
fun LabelTag(text: String, color: Color) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Dot(color)
    Text(text, style = Sms.small, color = Sms.colors.mute, maxLines = 1)
}

@Composable
fun RoundIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, back: Color = Color.Transparent, tint: Color = Sms.colors.ink, size: Dp = 48.dp, onClick: () -> Unit) =
    Box(modifier.size(size).clip(CircleShape).background(back).press(label = label, onClick = onClick), Alignment.Center) {
        Icon(icon, label, Modifier.size(20.dp), tint)
    }

enum class Tone { MAIN, SOFT, PLAIN, WARN }

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.MAIN, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Sms.colors
    val (back, front) = when (tone) {
        Tone.MAIN -> c.accent to c.onAccent
        Tone.SOFT -> c.soft to c.onSoft
        Tone.PLAIN -> c.ground to c.ink
        Tone.WARN -> c.warn to c.onWarn
    }
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(25.dp)).background(if (enabled) back else c.selected)
            .press(enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        Alignment.Center,
    ) { Text(text, style = Sms.name.strong(), color = if (enabled) front else c.mute, textAlign = TextAlign.Center) }
}

/** Small to look at, full size to touch. */
@Composable
fun SmallButton(text: String, description: String = text, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.defaultMinSize(minWidth = 52.dp, minHeight = 48.dp).press(onClick = onClick).semantics { contentDescription = description }, Alignment.Center) {
        Text(
            text, Modifier.clearAndSetSemantics {}.clip(CircleShape).background(Sms.colors.soft).padding(horizontal = 12.dp, vertical = 5.dp),
            style = Sms.preview.strong(), color = Sms.colors.onSoft, maxLines = 1,
        )
    }

/** Takes less room in the layout than it offers to the finger, so a button does not stretch its row. */
fun Modifier.slim(height: Dp): Modifier = layout { measurable, constraints ->
    val placed = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val wanted = height.roundToPx()
    layout(placed.width, wanted) { placed.place(0, (wanted - placed.height) / 2) }
}

/** One tappable line in a menu or settings card. */
@Composable
fun MenuLine(text: String, icon: ImageVector? = null, detail: String? = null, danger: Boolean = false, end: @Composable () -> Unit = {}, onClick: () -> Unit) {
    val c = Sms.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 9.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(21.dp), if (danger) c.error else c.mute)
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(text, style = Sms.name, color = if (danger) c.error else c.ink)
            if (detail != null) Text(detail, style = Sms.preview, color = c.mute)
        }
        end()
    }
}
