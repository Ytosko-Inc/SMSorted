package dev.ytosko.smsorted.ui

import androidx.compose.foundation.layout.defaultMinSize
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.sorting.Label
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class SetupState(val isDefault: Boolean, val contacts: Boolean, val notifications: Boolean, val fromGoogleMessages: Boolean)
class SetupActions(val makeDefault: () -> Unit, val contacts: () -> Unit, val notifications: () -> Unit, val finish: () -> Unit, val privacy: () -> Unit)

private const val SETUP = 3

@Composable
fun WelcomeScreen(state: SetupState, actions: SetupActions, startPage: Int = 0) {
    val c = Sms.colors
    val pager = rememberPagerState(startPage) { SETUP + 1 }
    val scope = rememberCoroutineScope()
    fun go(page: Int) { scope.launch { pager.animateScrollToPage(page) } }
    BackHandler(pager.currentPage > 0) { go(pager.currentPage - 1) }

    BoxWithConstraints(Modifier.fillMaxSize().background(c.ground).safeDrawingPadding()) {
        val wide = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), Alignment.CenterEnd) {
                if (pager.currentPage < SETUP) {
                    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).press { go(SETUP) }.padding(horizontal = 16.dp), Alignment.Center) {
                        Text(stringResource(R.string.skip), style = Sms.message.strong(), color = c.mute)
                    }
                }
            }
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                // Only the page being looked at moves.
                val active = pager.settledPage == page
                when (page) {
                    0 -> Story(wide, R.string.welcome_sorted, R.string.welcome_sorted_more) { SortingScene(active) }
                    1 -> Story(wide, R.string.welcome_codes, R.string.welcome_codes_more) { CodeScene(active) }
                    2 -> Story(wide, R.string.welcome_private, R.string.welcome_private_more) { PrivateScene(active) }
                    else -> Setup(state, actions)
                }
            }
            Column(Modifier.fillMaxWidth().padding(20.dp, 10.dp, 20.dp, 20.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
                Dots(pager.currentPage, SETUP + 1)
                val setup = pager.currentPage == SETUP
                BigButton(
                    stringResource(if (!setup) R.string.next else if (state.isDefault) R.string.start_reading else R.string.make_default),
                    Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 54.dp),
                ) { if (!setup) go(pager.currentPage + 1) else if (state.isDefault) actions.finish() else actions.makeDefault() }
            }
        }
    }
}

@Composable
private fun Dots(current: Int, count: Int) {
    val words = stringResource(R.string.page_of, current + 1, count)
    Row(Modifier.semantics { contentDescription = words }, Arrangement.spacedBy(7.dp)) {
        repeat(count) {
            val width by animateDpAsState(if (it == current) 22.dp else 7.dp, spring(Spring.DampingRatioLowBouncy), label = "dot")
            Box(Modifier.size(width, 7.dp).clip(CircleShape).background(if (it == current) Sms.colors.accent else Sms.colors.selected))
        }
    }
}

@Composable
private fun Story(wide: Boolean, title: Int, text: Int, scene: @Composable () -> Unit) {
    val words = @Composable { align: TextAlign ->
        Text(stringResource(title), Modifier.semantics { heading() }, style = Sms.hero.balanced(), textAlign = align)
        Text(stringResource(text), Modifier.padding(top = 10.dp), style = Sms.name.copy(lineHeight = Sms.heading.lineHeight).balanced(), color = Sms.colors.mute, textAlign = align)
    }
    if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 40.dp), Arrangement.spacedBy(48.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        scene()
        Column(Modifier.widthIn(max = 420.dp)) { words(TextAlign.Start) }
    } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        scene()
        Column(Modifier.padding(top = 26.dp).widthIn(max = 400.dp), horizontalAlignment = Alignment.CenterHorizontally) { words(TextAlign.Center) }
    }
}

private class Chip(val text: Int, val label: Label?, val messy: Triple<Int, Int, Float>, val tidy: Pair<Int, Int>)

/** A pile of mixed messages slides into two tidy groups, over and over. */
@Composable
private fun SortingScene(active: Boolean) {
    val c = Sms.colors
    val still = LocalStill.current
    var tidy by remember { mutableStateOf(still) }
    LaunchedEffect(active) {
        if (still) return@LaunchedEffect
        tidy = false
        while (active) { delay(1300); tidy = true; delay(3400); tidy = false }
    }
    val chips = remember {
        listOf(
            Chip(R.string.demo_dinner, null, Triple(70, 34, -7f), 8 to 46),
            Chip(R.string.demo_code, Label.OTP, Triple(14, 82, 6f), 156 to 46),
            Chip(R.string.demo_bank, Label.BANK, Triple(120, 108, -4f), 156 to 92),
            Chip(R.string.demo_photo, null, Triple(30, 146, 5f), 8 to 92),
            Chip(R.string.demo_sale, Label.PROMO, Triple(142, 176, 8f), 156 to 184),
            Chip(R.string.demo_parcel, Label.DELIVERY, Triple(62, 208, -6f), 156 to 138),
            Chip(R.string.demo_soon, null, Triple(108, 66, 4f), 8 to 138),
        )
    }
    val shown by animateFloatAsState(if (tidy) 1f else 0f, tween(500), label = "groups")
    Box(Modifier.size(304.dp, 262.dp).clearAndSetSemantics {}) {
        listOf(R.string.personal to 0, R.string.business to 148).forEach { (name, x) ->
            Column(
                Modifier.offset(x.dp).width(if (x == 0) 140.dp else 156.dp).fillMaxHeight()
                    .graphicsLayer { alpha = shown; scaleX = 0.94f + 0.06f * shown; scaleY = scaleX }.clip(RoundedCornerShape(24.dp)).background(c.selected).padding(14.dp, 13.dp),
            ) { Text(stringResource(name), style = Sms.message.strong()) }
        }
        chips.forEachIndexed { i, chip ->
            val move = spring<Dp>(0.74f, 170f - i * 12f)
            val x by animateDpAsState(if (tidy) chip.tidy.first.dp else chip.messy.first.dp, move, label = "x")
            val y by animateDpAsState(if (tidy) chip.tidy.second.dp else chip.messy.second.dp, move, label = "y")
            val turn by animateFloatAsState(if (tidy) 0f else chip.messy.third, spring(0.6f, 170f - i * 12f), label = "turn")
            Row(
                Modifier.offset(x, y).width(if (chip.label == null) 124.dp else 140.dp).height(40.dp).graphicsLayer { rotationZ = turn }
                    .shadow(if (tidy) 0.dp else 3.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(c.card).padding(horizontal = 12.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Dot(chip.label?.dot() ?: c.accent, 8.dp)
                Text(stringResource(chip.text), style = Sms.preview.copy(fontSize = Sms.small.fontSize), maxLines = 1)
            }
        }
    }
}

/** A code arrives, gets copied with one tap, and is done. */
@Composable
private fun CodeScene(active: Boolean) {
    val c = Sms.colors
    val still = LocalStill.current
    var step by remember { mutableIntStateOf(if (still) 2 else 0) }
    LaunchedEffect(active) {
        if (still) return@LaunchedEffect
        while (active) { step = 0; delay(500); step = 1; delay(1500); step = 2; delay(1900); step = 3; delay(700) }
    }
    val y by animateDpAsState(when (step) { 0 -> (-70).dp; 3 -> (-20).dp; else -> 0.dp }, spring(0.68f, 240f), label = "drop")
    val alpha by animateFloatAsState(if (step == 1 || step == 2) 1f else 0f, tween(260), label = "alpha")
    Box(Modifier.size(304.dp, 262.dp).clearAndSetSemantics {}, Alignment.Center) {
        Box(Modifier.size(196.dp, 262.dp).clip(RoundedCornerShape(34.dp)).background(c.selected).padding(8.dp)) {
            Column(Modifier.fillMaxSize().clip(RoundedCornerShape(27.dp)).background(c.ground).padding(top = 116.dp, start = 16.dp, end = 16.dp), Arrangement.spacedBy(14.dp)) {
                listOf(0.9f, 0.7f, 0.8f).forEach { Box(Modifier.fillMaxWidth(it).height(9.dp).clip(CircleShape).background(c.line)) }
            }
        }
        Row(
            Modifier.offset(y = y - 60.dp).graphicsLayer { this.alpha = alpha }.width(288.dp).shadow(10.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(c.card).padding(16.dp, 13.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(c.soft), Alignment.Center) { Icon(Icons.shop, null, Modifier.size(20.dp), c.onSoft) }
            Column(Modifier.weight(1f)) {
                LabelTag(stringResource(R.string.label_otp), Label.OTP.dot())
                Text("482913", style = Sms.code.copy(fontSize = Sms.title.fontSize))
            }
            AnimatedContent(step == 2, transitionSpec = { (scaleIn(spring(0.5f, 400f), 0.6f) + fadeIn()) togetherWith fadeOut(tween(90)) }, label = "copy") { copied ->
                Row(
                    Modifier.clip(CircleShape).background(if (copied) c.accent else c.soft).padding(horizontal = 14.dp, vertical = 9.dp),
                    Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
                ) {
                    if (copied) Icon(Icons.check, null, Modifier.size(15.dp), c.onAccent)
                    Text(stringResource(if (copied) R.string.copied else R.string.copy), style = Sms.preview.strong(), color = if (copied) c.onAccent else c.onSoft)
                }
            }
        }
    }
}

/** Messages circle inside the phone's own space and never leave it. */
@Composable
private fun PrivateScene(active: Boolean) {
    val c = Sms.colors
    val still = LocalStill.current
    val turn = if (active && !still) rememberInfiniteTransition(label = "orbit").animateFloat(0f, 360f, infiniteRepeatable(tween(16_000, easing = LinearEasing)), label = "turn").value else 24f
    val beat = remember { Animatable(1f) }
    LaunchedEffect(active) { while (active && !still) { delay(1800); beat.animateTo(1.06f, tween(180)); beat.animateTo(1f, spring(0.4f, 300f)) } }
    Box(Modifier.size(304.dp, 262.dp).clearAndSetSemantics {}, Alignment.Center) {
        Box(Modifier.size(248.dp).clip(CircleShape).background(c.card).border(2.dp, c.soft, CircleShape))
        Box(Modifier.size(104.dp).graphicsLayer { scaleX = beat.value; scaleY = beat.value }.clip(RoundedCornerShape(34.dp)).background(c.accent), Alignment.Center) {
            Icon(Icons.shield, null, Modifier.size(52.dp), c.onAccent)
        }
        listOf<Pair<ImageVector, Color>>(Icons.person to c.accent, Icons.clock to Label.OTP.dot(), Icons.shop to Label.BANK.dot(), Icons.label to Label.PROMO.dot()).forEachIndexed { i, (icon, color) ->
            val angle = Math.toRadians((turn + i * 90).toDouble())
            Box(
                Modifier.offset((cos(angle) * 90).dp, (sin(angle) * 90).dp).size(40.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(c.card), Alignment.Center,
            ) { Icon(icon, null, Modifier.size(19.dp), color) }
        }
    }
}

@Composable
private fun Setup(state: SetupState, actions: SetupActions) {
    val c = Sms.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 460.dp), Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.setup_title), Modifier.fillMaxWidth().semantics { heading() }, style = Sms.hero, textAlign = TextAlign.Center)
            Text(stringResource(R.string.setup_text), Modifier.fillMaxWidth().padding(bottom = 14.dp), style = Sms.name.balanced(), color = c.mute, textAlign = TextAlign.Center)
            Step(1, stringResource(R.string.step_default), stringResource(R.string.step_default_why), state.isDefault, true, actions.makeDefault)
            Step(2, stringResource(R.string.step_contacts), stringResource(R.string.step_contacts_why), state.contacts, state.isDefault, actions.contacts)
            Step(3, stringResource(R.string.step_notifications), stringResource(R.string.step_notifications_why), state.notifications, state.isDefault, actions.notifications)
            if (state.fromGoogleMessages && !state.isDefault) {
                Row(Modifier.clip(RoundedCornerShape(20.dp)).background(c.warn).padding(16.dp, 13.dp), Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.warning, null, Modifier.size(20.dp), c.onWarn)
                    Text(stringResource(R.string.rcs_note), style = Sms.preview, color = c.onWarn)
                }
            }
            Box(Modifier.align(Alignment.CenterHorizontally).defaultMinSize(minHeight = 48.dp).clip(CircleShape).press(onClick = actions.privacy).padding(horizontal = 16.dp), Alignment.Center) {
                Text(stringResource(R.string.privacy), style = Sms.preview, color = c.accent)
            }
        }
    }
}

@Composable
private fun Step(number: Int, title: String, why: String, done: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = Sms.colors
    val mark by animateColorAsState(if (done) c.accent else c.soft, label = "mark")
    val status = stringResource(if (done) R.string.done else R.string.not_done)
    Row(
        Modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.55f }.clip(RoundedCornerShape(22.dp)).background(c.card)
            .press(enabled && !done, onClick = onClick).semantics { contentDescription = "$title. $status" }.padding(16.dp, 14.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(mark), Alignment.Center) {
            AnimatedContent(done, transitionSpec = { (scaleIn(spring(0.45f, 380f), 0.3f) + fadeIn()) togetherWith fadeOut() }, label = "done") {
                if (it) Icon(Icons.check, null, Modifier.size(21.dp), c.onAccent) else Text("$number", style = Sms.name.strong(), color = c.onSoft)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Sms.name.strong())
            Text(why, style = Sms.preview, color = c.mute)
        }
        if (!done && enabled) Icon(Icons.next, null, Modifier.size(18.dp), c.mute)
    }
}
