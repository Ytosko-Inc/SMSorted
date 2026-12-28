package dev.ytosko.smsorted.ui

import android.telephony.SubscriptionManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.sms.Sim
import dev.ytosko.smsorted.sms.activeSims

/** Looked up again whenever the screen comes back, since SIM cards can be swapped. */
@Composable
fun rememberSims(): List<Sim> {
    val context = LocalContext.current
    var sims by remember { mutableStateOf(activeSims(context)) }
    LifecycleResumeEffect(Unit) { sims = activeSims(context); onPauseOrDispose {} }
    return sims
}

fun usualSim(): Int = SubscriptionManager.getDefaultSmsSubscriptionId()

/** Shows which SIM a text leaves from. One tap switches to the other. */
@Composable
fun SimButton(sims: List<Sim>, current: Int?, choose: (Int) -> Unit) {
    val at = sims.indexOfFirst { it.id == current }.coerceAtLeast(0)
    val sim = sims[at]
    val words = stringResource(R.string.sim_button, sim.slot, sim.name)
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Sms.colors.soft).press { choose(sims[(at + 1) % sims.size].id) }.semantics { contentDescription = words },
        Alignment.Center,
    ) {
        AnimatedContent(sim.slot, Modifier.clearAndSetSemantics {}, label = "sim") { slot ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("SIM", style = Sms.small, color = Sms.colors.onSoft)
                Text("$slot", style = Sms.name.strong(), color = Sms.colors.onSoft)
            }
        }
    }
}
