package dev.ytosko.smsorted.ui

import android.content.Context
import android.telephony.SmsMessage
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.MessageRow
import dev.ytosko.smsorted.data.SendStatus
import dev.ytosko.smsorted.data.ThreadRow
import dev.ytosko.smsorted.data.isGroup
import dev.ytosko.smsorted.data.isMms
import dev.ytosko.smsorted.sms.mms.Photo
import dev.ytosko.smsorted.sorting.SenderType
import dev.ytosko.smsorted.sorting.senderType
import java.text.DateFormat
import java.util.Calendar
import kotlinx.coroutines.launch

class ConversationActions(
    val back: (() -> Unit)?,
    val menu: () -> Unit,
    val send: (String) -> Unit,
    val retry: (MessageRow) -> Unit,
    val copy: (String) -> Unit,
    val hold: (MessageRow) -> Unit,
    val openLink: (String, risky: Boolean) -> Unit,
    val block: () -> Unit,
    val trust: () -> Unit,
    val loadMore: () -> Unit,
    val draft: (String) -> Unit,
    val sendPhoto: (String, Photo) -> Unit = { _, _ -> },
    /** Set when another app is the SMS app, which makes sending impossible. */
    val notDefault: (() -> Unit)? = null,
    /** The SIM button, on phones with two. */
    val sim: (@Composable () -> Unit)? = null,
)

fun canReply(address: String) = isGroup(address) || senderType(address) != SenderType.NAME

private fun day(date: Long) = Calendar.getInstance().run { timeInMillis = date; get(Calendar.YEAR) * 1000 + get(Calendar.DAY_OF_YEAR) }

private fun dayName(context: Context, date: Long): String =
    if (DateUtils.isToday(date) || DateUtils.isToday(date + DateUtils.DAY_IN_MILLIS))
        DateUtils.getRelativeTimeSpanString(date, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()
    else DateUtils.formatDateTime(context, date, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)

/**
 * [messages] are newest first, which is also how they are laid out: the newest sits by the text box.
 * [expiring] are the codes that cleanup will delete. Nothing else may promise that.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ConversationScreen(thread: ThreadRow, messages: List<MessageRow>, focus: Long?, expiring: Set<Long>, actions: ConversationActions, modifier: Modifier = Modifier) {
    val c = Sms.colors
    val context = LocalContext.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val newest = messages.firstOrNull()?.id
    // Messages that were already here when the screen opened do not animate in.
    val opened = remember(thread.threadId) { System.currentTimeMillis() }
    var before by remember(thread.threadId) { mutableStateOf<Long?>(null) }
    LaunchedEffect(newest) {
        if (before != null && list.firstVisibleItemIndex < 3) list.animateScrollToItem(0)
        before = newest
    }
    // The message someone searched for may only be loaded after a while. Go there once, then leave the scrolling to them.
    var arrived by remember(focus) { mutableStateOf(focus == null) }
    LaunchedEffect(focus, messages) {
        val at = if (arrived) -1 else messages.indexOfFirst { it.id == focus }
        if (at >= 0) { arrived = true; if (at > 0) list.scrollToItem(at) }
    }
    val timeWidth = rememberTimeWidth()
    LaunchedEffect(list.canScrollForward, messages.size) { if (!list.canScrollForward && messages.size >= 60) actions.loadMore() }

    Column(modifier.fillMaxSize().background(c.ground).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Header(thread, actions)
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(12.dp, 8.dp), reverseLayout = true) {
                itemsIndexed(messages, key = { _, m -> m.id }) { i, m ->
                    val older = messages.getOrNull(i + 1)
                    val newer = messages.getOrNull(i - 1)
                    Column(Modifier.animateItem(fadeInSpec = null)) {
                        if (older == null || day(older.date) != day(m.date)) {
                            Text(dayName(context, m.date), Modifier.align(Alignment.CenterHorizontally).padding(vertical = 10.dp), style = Sms.small, color = c.mute)
                        }
                        val joined = older != null && older.incoming == m.incoming && m.date - older.date < 5 * DateUtils.MINUTE_IN_MILLIS
                        val showTime = newer == null || newer.incoming != m.incoming || newer.date - m.date >= DateUtils.MINUTE_IN_MILLIS || m.status == SendStatus.FAILED
                        if (m.incoming && isGroup(thread.address)) SenderName(m.address)
                        Box(Modifier.padding(top = if (joined) 3.dp else 8.dp)) {
                            Bubble(m, if (isGroup(thread.address)) null else thread.title, animate = m.date > opened, highlight = m.id == focus && i > 0, showTime, timeWidth, m.id in expiring, actions)
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(list.firstVisibleItemIndex > 4, Modifier.align(Alignment.BottomEnd).padding(12.dp), scaleIn() + fadeIn(), scaleOut() + fadeOut()) {
                RoundIcon(Icons.back, stringResource(R.string.newest), Modifier.graphicsLayer { rotationZ = -90f }, back = c.floating) { scope.launch { list.animateScrollToItem(0) } }
            }
        }
        AnimatedVisibility(messages.any { it.suspicious }, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { ScamCard(actions) }
        if (actions.notDefault != null) NotDefault(actions.notDefault)
        else if (canReply(thread.address)) Composer(thread, actions)
        else Box(Modifier.padding(12.dp, 6.dp, 12.dp, 14.dp).fillMaxWidth().heightIn(min = 46.dp).clip(CircleShape).background(c.card), Alignment.Center) {
            Text(stringResource(R.string.no_replies), style = Sms.preview, color = c.mute)
        }
    }
}

@Composable
private fun Header(thread: ThreadRow, actions: ConversationActions) {
    val c = Sms.colors
    Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        actions.back?.let { RoundIcon(Icons.back, stringResource(R.string.back), back = c.card, onClick = it) }
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).background(c.card).press(label = stringResource(R.string.more_options), onClick = actions.menu).padding(start = 9.dp, end = 16.dp, top = 5.dp, bottom = 5.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Avatar(thread, 32.dp)
            Column {
                Text(thread.title, Modifier.semantics { heading() }, style = Sms.name.strong(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (thread.unknownSender) Text(stringResource(R.string.unknown_sender), style = Sms.small, color = c.mute, maxLines = 1)
                else if (thread.name != null) Text(thread.address, style = Sms.small, color = c.mute, maxLines = 1)
            }
        }
        RoundIcon(Icons.more, stringResource(R.string.more_options), back = c.card, onClick = actions.menu)
    }
}

private val webLink = Regex("(?i)\\b(?:https?://|www\\.)[^\\s<>\"]+[^\\s<>\".,;:!?)]")

fun linked(text: String, color: androidx.compose.ui.graphics.Color, open: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    var at = 0
    webLink.findAll(text).forEach { found ->
        append(text.substring(at, found.range.first))
        val url = if (found.value.startsWith("www.", true)) "https://${found.value}" else found.value
        pushLink(LinkAnnotation.Clickable(url, TextLinkStyles(SpanStyle(color, textDecoration = TextDecoration.Underline))) { open(url) })
        append(found.value)
        pop()
        at = found.range.last + 1
    }
    append(text.substring(at))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(m: MessageRow, sender: String?, animate: Boolean, highlight: Boolean, showTime: Boolean, timeWidth: Dp, expires: Boolean, actions: ConversationActions) {
    val c = Sms.colors
    val still = LocalStill.current
    val haptics = LocalHapticFeedback.current
    val out = !m.incoming
    // Colour and side say who wrote it. A screen reader needs the name. In groups it already stands above.
    val who = if (out) stringResource(R.string.you) else sender
    val grow = remember { Animatable(if (animate && !still) 0f else 1f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(0.72f, Spring.StiffnessMediumLow)) }
    val nudge = remember { Animatable(1f) }
    LaunchedEffect(highlight) { if (highlight && !still) { nudge.animateTo(1.04f); nudge.animateTo(1f, spring(Spring.DampingRatioMediumBouncy)) } }
    val shape = RoundedCornerShape(18.dp, 18.dp, if (out) 5.dp else 18.dp, if (out) 18.dp else 5.dp)
    val time = remember(m.date) { DateFormat.getTimeInstance(DateFormat.SHORT) }.format(m.date)
    val status = when (m.status) {
        SendStatus.SENDING -> stringResource(R.string.sending)
        SendStatus.FAILED -> stringResource(R.string.not_sent)
        SendStatus.DELIVERED -> stringResource(R.string.delivered)
        else -> null
    }
    // The time always has its place, even when it is not shown, so that all long bubbles end at the same edge.
    val stamp = @Composable {
        Box(Modifier.width(timeWidth), if (out) Alignment.CenterEnd else Alignment.CenterStart) { if (showTime) Text(time, style = Sms.small, color = c.mute, maxLines = 1, softWrap = false) }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (out) Alignment.End else Alignment.Start) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Bottom) {
            if (out) stamp()
            Column(
                Modifier.weight(1f, fill = false).widthIn(max = 420.dp)
                    .graphicsLayer {
                        val s = (0.7f + 0.3f * grow.value) * nudge.value
                        scaleX = s; scaleY = s; alpha = grow.value.coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(if (out) 1f else 0f, 1f)
                    }
                    .clip(shape).background(if (out) c.bubble else c.card)
                    .then(if (out) Modifier else Modifier.border(BorderStroke(1.dp, c.line), shape))
                    .combinedClickable(
                        onLongClickLabel = stringResource(R.string.message_options),
                        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); actions.hold(m) },
                    ) { if (m.status == SendStatus.FAILED) actions.retry(m) }
                    .semantics { if (who != null) stateDescription = who }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                val ink = if (out) c.onBubble else c.ink
                val linkColor = if (out) c.onBubble else c.accent
                if (m.id.isMms) MmsContent(m, ink) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); actions.hold(m) }
                val text = remember(m.body, m.suspicious, linkColor) { linked(m.body, linkColor) { actions.openLink(it, m.suspicious) } }
                if (m.body.isNotEmpty() || !m.id.isMms) Text(text, style = Sms.message, color = ink)
                m.code?.let { code ->
                    HorizontalDivider(Modifier.padding(top = 8.dp), color = c.line)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(code, style = Sms.code)
                        Text(if (expires) stringResource(R.string.deleted_in_a_day) else "", Modifier.weight(1f, fill = false), style = Sms.small, color = c.mute)
                        SmallButton(stringResource(R.string.copy), stringResource(R.string.copy_code, code), Modifier.slim(36.dp)) { actions.copy(code) }
                    }
                }
            }
            if (!out) stamp()
        }
        if (out && showTime && status != null) {
            val failed = m.status == SendStatus.FAILED
            Text(
                status, (if (failed) Modifier.press { actions.retry(m) } else Modifier).padding(horizontal = 4.dp, vertical = 2.dp),
                style = Sms.small, color = if (failed) c.error else c.mute,
            )
        }
    }
}

/** The room the longest time needs on this phone, such as "10:58 PM", in the user's language and text size. */
@Composable
private fun rememberTimeWidth(): Dp {
    val measurer = rememberTextMeasurer()
    val style = Sms.small
    val density = LocalDensity.current
    val locale = LocalConfiguration.current.locales[0]
    return remember(measurer, style, density, locale) {
        val format = DateFormat.getTimeInstance(DateFormat.SHORT)
        val morningAndEvening = listOf(10, 22).map { hour -> format.format(Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour) }.time) }
        // Digits are not all equally wide, so every one of them is tried.
        val widest = morningAndEvening.flatMap { time -> (0..9).map { digit -> time.map { if (it.isDigit()) it - Character.getNumericValue(it) + digit else it }.joinToString("") } }
            .maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
        with(density) { widest.toDp() }
    }
}

@Composable
private fun ScamCard(actions: ConversationActions) {
    val c = Sms.colors
    Column(Modifier.padding(12.dp, 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.card).padding(16.dp, 14.dp), Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(c.warn), Alignment.Center) { Icon(Icons.warning, null, Modifier.size(18.dp), c.onWarn) }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.scam_title), style = Sms.name.strong())
                Text(stringResource(R.string.scam_text), style = Sms.preview, color = c.mute)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton(stringResource(R.string.it_is_safe), Modifier.weight(1f), Tone.PLAIN, onClick = actions.trust)
            BigButton(stringResource(R.string.block_number), Modifier.weight(1f), Tone.WARN, onClick = actions.block)
        }
    }
}

@Composable
private fun NotDefault(fix: () -> Unit) =
    Row(Modifier.padding(12.dp, 6.dp, 12.dp, 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Sms.colors.warn).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.not_default), Modifier.weight(1f).padding(vertical = 12.dp), style = Sms.preview, color = Sms.colors.onWarn)
        SmallButton(stringResource(R.string.fix_this), modifier = Modifier.padding(horizontal = 10.dp), onClick = fix)
    }

@Composable
private fun Composer(thread: ThreadRow, actions: ConversationActions) {
    var text by remember(thread.threadId) { mutableStateOf(thread.draft) }
    LaunchedEffect(text) {
        kotlinx.coroutines.delay(400)
        actions.draft(text)
    }
    val photo = rememberPhotoChoice(thread.threadId)
    TextBox(text, { text = it }, stringResource(R.string.text_message), photo = photo, mms = isGroup(thread.address), sim = actions.sim) {
        photo.ready?.let { actions.sendPhoto(text, it) } ?: actions.send(text)
        photo.remove(); text = ""
    }
}

/** Shared by conversations and new messages. Warns before one long text becomes several charged ones. */
@Composable
fun TextBox(text: String, change: (String) -> Unit, hint: String, enabled: Boolean = true, photo: PhotoChoice? = null, mms: Boolean = false, sim: (@Composable () -> Unit)? = null, send: () -> Unit) {
    val c = Sms.colors
    val haptics = LocalHapticFeedback.current
    val ready = enabled && if (photo?.uri != null) photo.ready != null else text.isNotBlank()
    val scale by animateFloatAsState(if (ready) 1f else 0.86f, spring(Spring.DampingRatioMediumBouncy), label = "send")
    val asMms = mms || photo?.uri != null
    val parts = remember(text, asMms) { if (asMms || text.length < 60) 1 else SmsMessage.calculateLength(text, false)[0] }
    Column(Modifier.padding(12.dp, 6.dp, 12.dp, 14.dp)) {
        if (photo != null) PhotoPreview(photo)
        AnimatedVisibility(parts > 1) {
            Text(stringResource(R.string.sent_as_parts, parts), Modifier.padding(start = 18.dp, bottom = 5.dp), style = Sms.small, color = c.mute)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Bottom) {
            sim?.invoke()
            BasicTextField(
                text, change,
                Modifier.weight(1f).semantics { contentDescription = hint },
                textStyle = Sms.message.copy(color = c.ink, fontSize = Sms.name.fontSize), cursorBrush = SolidColor(c.accent), maxLines = 6,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                decorationBox = { field ->
                    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(c.card), verticalAlignment = Alignment.Bottom) {
                        if (photo != null) RoundIcon(Icons.picture, stringResource(R.string.add_photo), tint = c.mute, onClick = photo.pick)
                        Box(Modifier.weight(1f).heightIn(min = 48.dp).padding(start = if (photo != null) 2.dp else 18.dp, end = 18.dp, top = 12.dp, bottom = 12.dp), Alignment.CenterStart) {
                            if (text.isEmpty()) Text(hint, style = Sms.name.copy(fontWeight = FontWeight.Normal), color = c.mute)
                            field()
                        }
                    }
                },
            )
            Box(
                Modifier.size(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(if (ready) c.accent else c.selected)
                    .press(ready, stringResource(R.string.send)) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); send() },
                Alignment.Center,
            ) { Icon(Icons.send, stringResource(R.string.send), Modifier.size(20.dp), if (ready) c.onAccent else c.mute) }
        }
    }
}
