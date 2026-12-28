package dev.ytosko.smsorted.ui

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.Look
import dev.ytosko.smsorted.sorting.Label

/** Flat colors only. Text and background pairs all pass 4.5:1. */
@Immutable
data class Palette(
    val ground: Color, val card: Color, val ink: Color, val mute: Color, val line: Color,
    val accent: Color, val onAccent: Color, val soft: Color, val onSoft: Color,
    val selected: Color, val floating: Color, val gray: Color, val onGray: Color,
    val bubble: Color, val onBubble: Color, val error: Color,
    val people: List<Pair<Color, Color>>, val dark: Boolean,
) {
    val warn = Color(0xFFFFE9C4)
    val onWarn = Color(0xFF6B4000)
}

private fun pair(back: Long, front: Long) = Color(back) to Color(front)

private val LightPalette = Palette(
    ground = Color(0xFFF4F4F1), card = Color.White, ink = Color(0xFF0B0D0F), mute = Color(0xFF5D6266), line = Color(0xFFE7E7E2),
    accent = Color(0xFF0A6C80), onAccent = Color.White, soft = Color(0xFFDCEDF0), onSoft = Color(0xFF0A5C6D),
    selected = Color(0xFFE3E4DF), floating = Color.White, gray = Color(0xFFECEEF1), onGray = Color(0xFF5F666D),
    bubble = Color(0xFF0A6C80), onBubble = Color.White, error = Color(0xFFB3261E),
    people = listOf(
        pair(0xFFE9E5FA, 0xFF5443B0), pair(0xFFE0F0E6, 0xFF276B43), pair(0xFFFAE8E0, 0xFF97401F),
        pair(0xFFDDEEF1, 0xFF0A6072), pair(0xFFF7E3EE, 0xFF8D3163), pair(0xFFE1E9F8, 0xFF31549F),
    ),
    dark = false,
)

private val DarkPalette = Palette(
    ground = Color.Black, card = Color(0xFF1A1C1F), ink = Color(0xFFF5F6F7), mute = Color(0xFFA0A6AD), line = Color(0xFF2E3136),
    accent = Color(0xFF7FD6E6), onAccent = Color(0xFF04323D), soft = Color(0xFF16383F), onSoft = Color(0xFFA9DDE7),
    selected = Color(0xFF41464C), floating = Color(0xFF26292D), gray = Color(0xFF2A2D31), onGray = Color(0xFFA9AFB6),
    bubble = Color(0xFF0E5F70), onBubble = Color.White, error = Color(0xFFFFB4AB),
    people = listOf(
        pair(0xFF322C52, 0xFFCFC6FA), pair(0xFF1F3A2A, 0xFFB9E3C8), pair(0xFF472A1F, 0xFFF7C9B4),
        pair(0xFF16383F, 0xFFA9DDE7), pair(0xFF45243A, 0xFFF3BEDA), pair(0xFF22304E, 0xFFBFD0F5),
    ),
    dark = true,
)

fun Label.dot() = Color(
    when (this) {
        Label.OTP -> 0xFFF07A1F
        Label.BANK -> 0xFF12988F
        Label.DELIVERY -> 0xFF7A5CF0
        Label.BILL -> 0xFF2F78E0
        Label.PROMO -> 0xFFD9468B
    },
)

val userLabelColors = listOf(0xFFD9468B, 0xFFF07A1F, 0xFF2F78E0, 0xFF12988F, 0xFF7A5CF0, 0xFF6B8E23).map { it.toInt() }

private val LocalPalette = staticCompositionLocalOf { LightPalette }

/** True when the user has turned animations off in the phone's settings. */
val LocalStill = staticCompositionLocalOf { false }

@OptIn(ExperimentalTextApi::class)
private fun weight(w: Int) = Font(R.font.figtree, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
private val figtree = FontFamily(weight(400), weight(500), weight(600), weight(700))

private fun style(size: Int, line: Int, weight: Int = 400) =
    TextStyle(fontFamily = figtree, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight))

object Sms {
    val colors: Palette @Composable get() = LocalPalette.current
    val hero = style(30, 37, 600)
    val title = style(25, 32, 600)
    val heading = style(17, 23, 600)
    val name = style(15, 19, 500)
    val message = style(14, 19)
    val preview = style(13, 17)
    val small = style(12, 16)
    val code = style(18, 24, 600).copy(letterSpacing = 0.8.sp)
}

fun TextStyle.strong() = copy(fontWeight = FontWeight(600))

/** Lines of similar length, so no single word is left alone on the last one. */
fun TextStyle.balanced() = copy(lineBreak = LineBreak.Heading)

@Composable
fun SmsTheme(look: Look = Look.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (look) { Look.SYSTEM -> isSystemInDarkTheme(); Look.LIGHT -> false; Look.DARK -> true }
    val p = if (dark) DarkPalette else LightPalette
    val context = LocalContext.current
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent, background = p.ground, onBackground = p.ink, surface = p.card, onSurface = p.ink,
        onSurfaceVariant = p.mute, surfaceContainerHigh = p.card, surfaceContainerLow = p.card, surfaceContainer = p.card,
        surfaceContainerHighest = p.selected, outline = p.mute, outlineVariant = p.line, error = p.error,
        secondaryContainer = p.soft, onSecondaryContainer = p.onSoft, inverseSurface = p.ink, inverseOnSurface = p.card, inversePrimary = if (dark) Color(0xFF0A6C80) else Color(0xFF7FD6E6),
    )
    // The app can be dark while the phone is light, so the clock and battery icons follow the app.
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        }
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides p, LocalStill provides still, LocalContentColor provides p.ink, LocalTextStyle provides Sms.message, content = content,
        )
    }
}
