package dev.ytosko.smsorted.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.SmsortedApp
import dev.ytosko.smsorted.data.BackupState
import dev.ytosko.smsorted.data.Problem
import dev.ytosko.smsorted.data.Step
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SHORTEST = 8

/** Which question the page is asking. */
enum class BackupForm { CHOOSE, SAVE, RESTORE }

class BackupActions(
    val back: () -> Unit, val makeDefault: () -> Unit, val show: (BackupForm) -> Unit, val save: (CharArray) -> Unit,
    val pickFile: () -> Unit, val restore: (CharArray) -> Unit, val dismiss: () -> Unit,
)

/** Connects the page to the work, which goes on when the page is closed, and to the phone's own file picker. */
@Composable
fun BackupScreen(app: SmsortedApp, makeDefault: () -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val state by app.backup.state.collectAsStateWithLifecycle()
    var form by rememberSaveable { mutableStateOf(BackupForm.CHOOSE) }
    var file by rememberSaveable { mutableStateOf<String?>(null) }
    val fileName by produceState<String?>(null, file) { value = file?.let { withContext(Dispatchers.IO) { app.backup.nameOf(Uri.parse(it)) } } }
    var isDefault by remember { mutableStateOf(app.isDefault) }
    LifecycleResumeEffect(Unit) { isDefault = app.isDefault; onPauseOrDispose {} }
    val create = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { app.backup.save(it) }
    val open = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) { file = it.toString(); form = BackupForm.RESTORE } }
    fun <T> ActivityResultLauncher<T>.start(input: T) =
        try { launch(input) } catch (_: ActivityNotFoundException) { Toast.makeText(context, R.string.no_app_for_this, Toast.LENGTH_LONG).show() }

    BackHandler(form != BackupForm.CHOOSE && state == BackupState.Idle) { form = BackupForm.CHOOSE }
    BackupPage(
        state, if (form == BackupForm.RESTORE && file == null) BackupForm.CHOOSE else form, fileName, isDefault,
        BackupActions(
            back = { if (form == BackupForm.CHOOSE || state != BackupState.Idle) back() else form = BackupForm.CHOOSE },
            makeDefault = makeDefault, show = { form = it },
            save = { app.backup.keep(it); create.start("SMSorted backup ${LocalDate.now()}.smsorted") },
            pickFile = { open.start(arrayOf("*/*")) },
            restore = { password -> file?.let { app.backup.restore(Uri.parse(it), password) } },
            dismiss = {
                // A wrong password is the one mistake that is fixed right where the user was.
                if ((state as? BackupState.Failed)?.problem != Problem.WRONG_PASSWORD) { form = BackupForm.CHOOSE; file = null }
                app.backup.dismiss()
            },
        ),
    )
}

@Composable
fun BackupPage(state: BackupState, form: BackupForm, fileName: String?, isDefault: Boolean, actions: BackupActions) =
    PageFrame(stringResource(R.string.backup), actions.back) {
        // A phone that falls asleep may stop the work halfway.
        val view = LocalView.current
        val busy = state is BackupState.Running
        DisposableEffect(busy) { view.keepScreenOn = busy; onDispose { view.keepScreenOn = false } }
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            when (state) {
                is BackupState.Running -> Working(state)
                is BackupState.SaveDone -> Result(
                    Icons.check, stringResource(R.string.backup_saved),
                    listOf(pluralStringResource(R.plurals.backup_saved_count, state.result.messages, state.result.messages), stringResource(R.string.backup_saved_more)),
                    stringResource(R.string.done), actions.dismiss,
                )
                is BackupState.RestoreDone -> state.result.let { r ->
                    Result(
                        Icons.check, stringResource(R.string.backup_restored),
                        listOfNotNull(
                            pluralStringResource(R.plurals.backup_added, r.added, r.added),
                            if (r.skipped > 0) pluralStringResource(R.plurals.backup_skipped, r.skipped, r.skipped) else null,
                            if (r.labels > 0) pluralStringResource(R.plurals.backup_labels, r.labels, r.labels) else null,
                            if (r.failed > 0) pluralStringResource(R.plurals.backup_not_added, r.failed, r.failed) else null,
                        ),
                        stringResource(R.string.done), actions.dismiss,
                    )
                }
                is BackupState.Failed -> Result(
                    Icons.warning, stringResource(if (state.saving) R.string.backup_save_failed else state.problem.title()),
                    listOf(stringResource(if (state.saving && state.problem == Problem.FAILED) R.string.backup_save_failed_more else state.problem.advice())),
                    stringResource(if (state.problem == Problem.WRONG_PASSWORD) R.string.backup_try_again else R.string.ok), actions.dismiss, bad = true,
                )
                BackupState.Idle -> when {
                    !isDefault -> Block(Icons.warning, stringResource(R.string.backup), stringResource(R.string.backup_not_default)) {
                        BigButton(stringResource(R.string.make_default), Modifier.fillMaxWidth(), onClick = actions.makeDefault)
                    }
                    form == BackupForm.SAVE -> SaveForm(actions)
                    form == BackupForm.RESTORE -> RestoreForm(fileName, actions)
                    else -> {
                        Block(Icons.shield, stringResource(R.string.backup_save), stringResource(R.string.backup_save_text)) {
                            BigButton(stringResource(R.string.backup_save), Modifier.fillMaxWidth()) { actions.show(BackupForm.SAVE) }
                        }
                        Block(Icons.folder, stringResource(R.string.backup_restore), stringResource(R.string.backup_restore_text)) {
                            BigButton(stringResource(R.string.backup_choose_file), Modifier.fillMaxWidth(), Tone.SOFT, onClick = actions.pickFile)
                        }
                    }
                }
            }
        }
    }

private fun Problem.title() = when (this) {
    Problem.WRONG_PASSWORD -> R.string.backup_wrong_password
    Problem.DAMAGED -> R.string.backup_damaged
    Problem.NOT_A_BACKUP -> R.string.backup_not_ours
    Problem.TOO_NEW -> R.string.backup_too_new
    Problem.NOT_DEFAULT, Problem.FAILED -> R.string.backup_restore_failed
}

private fun Problem.advice() = when (this) {
    Problem.WRONG_PASSWORD -> R.string.backup_wrong_password_more
    Problem.DAMAGED -> R.string.backup_damaged_more
    Problem.NOT_A_BACKUP -> R.string.backup_not_ours_more
    Problem.TOO_NEW -> R.string.backup_too_new_more
    Problem.NOT_DEFAULT -> R.string.backup_not_default
    Problem.FAILED -> R.string.backup_restore_failed_more
}

@Composable
private fun Block(icon: ImageVector, title: String, text: String?, content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Sms.colors.card).padding(20.dp), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp), Sms.colors.accent)
            Text(title, Modifier.weight(1f).semantics { heading() }, style = Sms.heading)
        }
        if (text != null) Text(text, style = Sms.message, color = Sms.colors.mute)
        content()
    }

@Composable
private fun SaveForm(actions: BackupActions) {
    val first = rememberPassword()
    val second = rememberPassword()
    val longEnough = first.text.length >= SHORTEST
    val same = first.text.contentEquals(second.text)
    Block(Icons.shield, stringResource(R.string.backup_make_password), stringResource(R.string.backup_make_password_text)) {
        PasswordField(first, stringResource(R.string.backup_password))
        PasswordField(second, stringResource(R.string.backup_password_again))
        val hint = when {
            !longEnough -> stringResource(R.string.backup_password_short, SHORTEST)
            !same && second.text.isNotEmpty() -> stringResource(R.string.backup_password_differs)
            else -> null
        }
        if (hint != null) Text(hint, style = Sms.preview, color = Sms.colors.mute)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Sms.colors.warn).padding(14.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.warning, null, Modifier.size(22.dp), Sms.colors.onWarn)
            Text(stringResource(R.string.backup_warning), Modifier.weight(1f), style = Sms.message, color = Sms.colors.onWarn)
        }
        BigButton(stringResource(R.string.backup_choose_place), Modifier.fillMaxWidth(), enabled = longEnough && same) { actions.save(first.typed()) }
    }
}

@Composable
private fun RestoreForm(fileName: String?, actions: BackupActions) {
    val password = rememberPassword()
    Block(Icons.folder, stringResource(R.string.backup_enter_password), stringResource(R.string.backup_enter_password_text)) {
        if (fileName != null) Text(stringResource(R.string.backup_file, fileName), style = Sms.message)
        PasswordField(password, stringResource(R.string.backup_password))
        BigButton(stringResource(R.string.backup_restore), Modifier.fillMaxWidth(), enabled = password.text.isNotEmpty()) { actions.restore(password.typed()) }
        BigButton(stringResource(R.string.backup_other_file), Modifier.fillMaxWidth(), Tone.PLAIN, onClick = actions.pickFile)
    }
}

/** Not remembered anywhere else on purpose: Android writes saved page state to disk, and a password must not end up there. */
@Composable
private fun rememberPassword(): TextFieldState {
    val state = remember { TextFieldState() }
    DisposableEffect(state) { onDispose { state.clearText() } }
    return state
}

/** Copied letter by letter, so no text object with the password is left behind. */
private fun TextFieldState.typed(): CharArray = text.let { typed -> CharArray(typed.length) { typed[it] } }

@Composable
private fun PasswordField(state: TextFieldState, hint: String) {
    val c = Sms.colors
    var visible by remember { mutableStateOf(false) }
    BasicSecureTextField(
        state, Modifier.fillMaxWidth().semantics { contentDescription = hint }, textStyle = Sms.name.copy(color = c.ink), cursorBrush = SolidColor(c.accent),
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        decorator = { field ->
            Row(Modifier.heightIn(min = 50.dp).clip(CircleShape).background(c.ground).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { if (state.text.isEmpty()) Text(hint, style = Sms.name, color = c.mute); field() }
                if (state.text.isNotEmpty()) SmallButton(stringResource(if (visible) R.string.backup_hide else R.string.backup_show)) { visible = !visible }
            }
        },
    )
}

@Composable
private fun Working(state: BackupState.Running) =
    Block(if (state.saving) Icons.shield else Icons.folder, stringResource(if (state.saving) R.string.backup_saving else R.string.backup_restoring), null) {
        val words = when (state.step) {
            Step.PREPARING -> stringResource(R.string.backup_step_preparing)
            Step.SAVING -> stringResource(R.string.backup_step_saving, state.done, state.total)
            Step.CHECKING -> stringResource(R.string.backup_step_checking)
            Step.ADDING -> stringResource(R.string.backup_step_adding, state.done, state.total)
            Step.SORTING -> stringResource(R.string.sorting_progress, state.done, state.total)
        }
        Text(words, style = Sms.name)
        val bar = Modifier.fillMaxWidth()
        if (state.step == Step.PREPARING || state.total == 0) LinearProgressIndicator(bar, Sms.colors.accent, Sms.colors.selected)
        else LinearProgressIndicator({ state.done.toFloat() / state.total }, bar, Sms.colors.accent, Sms.colors.selected)
        Text(stringResource(R.string.backup_keep_open), style = Sms.message, color = Sms.colors.mute)
    }

@Composable
private fun Result(icon: ImageVector, title: String, lines: List<String>, button: String, done: () -> Unit, bad: Boolean = false) {
    val c = Sms.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.card).padding(20.dp, 28.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(if (bad) c.warn else c.soft), Alignment.Center) { Icon(icon, null, Modifier.size(28.dp), if (bad) c.onWarn else c.onSoft) }
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            Text(title, style = Sms.heading, textAlign = TextAlign.Center)
            lines.forEach { Text(it, style = Sms.message, color = c.mute, textAlign = TextAlign.Center) }
        }
        BigButton(button, Modifier.fillMaxWidth().padding(top = 8.dp), onClick = done)
    }
}
