package dev.ytosko.smsorted

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.data.*
import dev.ytosko.smsorted.ui.BackupActions
import dev.ytosko.smsorted.ui.BackupForm
import dev.ytosko.smsorted.ui.BackupPage
import dev.ytosko.smsorted.ui.SmsTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupPageTest {
    @get:Rule val compose = createComposeRule()
    private var typed: String? = null
    private val actions = BackupActions({}, {}, {}, { typed = String(it) }, {}, { typed = String(it) }, {})
    private fun show(state: BackupState, form: BackupForm = BackupForm.CHOOSE, isDefault: Boolean = true) =
        compose.setContent { SmsTheme { BackupPage(state, form, "my file.smsorted", isDefault, actions) } }

    @Test fun `saving needs the same long password twice`() {
        show(BackupState.Idle, BackupForm.SAVE)
        val button = compose.onNodeWithText("Choose where to save it")
        val first = compose.onNodeWithContentDescription("Password"); val second = compose.onNodeWithContentDescription("Same password again")
        first.performTextInput("short"); second.performTextInput("short")
        button.assertIsNotEnabled()
        compose.onNodeWithText("Use at least 8 characters.").assertExists()
        first.performTextReplacement("long enough"); second.performTextReplacement("long enougj")
        button.assertIsNotEnabled()
        compose.onNodeWithText("The two passwords are not the same yet.").assertExists()
        second.performTextReplacement("long enough")
        button.assertIsEnabled().performScrollTo().performClick()
        assertEquals("long enough", typed)
    }

    @Test fun `the warning about a forgotten password is there`() {
        show(BackupState.Idle, BackupForm.SAVE)
        compose.onNodeWithText("Write this password down", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun `restoring shows the file and passes the password on`() {
        show(BackupState.Idle, BackupForm.RESTORE)
        compose.onNodeWithText("File: my file.smsorted").assertExists()
        compose.onNodeWithText("Restore a backup").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Password").performTextInput("abc")
        compose.onNodeWithText("Restore a backup").performScrollTo().performClick()
        assertEquals("abc", typed)
    }

    @Test fun `the result has clear counts`() {
        show(BackupState.RestoreDone(Restored(added = 12, skipped = 1, labels = 0, failed = 0)))
        listOf("12 messages were added.", "1 was already on this phone.").forEach { compose.onNodeWithText(it, substring = true, useUnmergedTree = true).assertExists() }
        compose.onNodeWithText("label", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun `without the SMS role nothing can be started`() {
        show(BackupState.Idle, isDefault = false)
        compose.onNodeWithText("Save a backup").assertDoesNotExist()
        compose.onNodeWithText("Make SMSorted my SMS app").assertExists()
    }
}
