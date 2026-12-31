package dev.ytosko.smsorted.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** With the phone sideways, the camera and the button bar are at the sides. Nothing to read or tap may be under them. */
@Composable
fun Modifier.clearOfSides(sides: WindowInsets = WindowInsets.displayCutout.union(WindowInsets.navigationBars)): Modifier =
    fillMaxSize().background(Sms.colors.ground).windowInsetsPadding(sides.only(WindowInsetsSides.Horizontal))
