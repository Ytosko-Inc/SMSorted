package dev.ytosko.smsorted.mms

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.data.*
import dev.ytosko.smsorted.sms.mms.Photo
import dev.ytosko.smsorted.sorting.Section
import dev.ytosko.smsorted.ui.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class MmsScreenTest {
    @get:Rule val screen = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val group = "+15550100001, +15550100002"
    private val retried = mutableListOf<Long>()
    private val held = mutableListOf<Long>()

    @Before fun phone() = FakePhone.install()

    private fun row(id: Long, body: String, from: String? = null, status: SendStatus = SendStatus.NONE, attachments: List<Attachment> = emptyList()) = MessageRow(
        MMS_IDS + id, 1, from ?: group, body, 1_700_000_000_000 + id * 60_000, from != null, true, status, null, false, null, attachments = attachments,
    )

    private fun show(messages: List<MessageRow>, address: String = group, name: String? = "Ana, Ben") = screen.setContent {
        SmsTheme(Look.LIGHT) {
            ConversationScreen(
                ThreadRow(1, address, name, null, Section.PERSONAL, false), messages, null, emptySet(),
                ConversationActions(
                    null, {}, {}, { retried += it.id }, {}, { held += it.id }, { _, _ -> }, {}, {}, {}, {}, { _: String, _: Photo -> },
                ),
            )
        }
    }

    private fun picture(): Attachment {
        val message = context.contentResolver.insert(Uri.parse("content://mms/inbox"), ContentValues().apply { put("m_type", 132) })!!.lastPathSegment
        val part = context.contentResolver.insert(Uri.parse("content://mms/$message/part"), ContentValues().apply { put("ct", "image/png") })!!
        val bitmap = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        context.contentResolver.openOutputStream(part)!!.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Attachment(part.lastPathSegment!!.toLong(), "image/png", "beach.png")
    }

    @Test fun `a group shows its members, who wrote what, pictures and files`() {
        show(
            listOf(
                row(4, "Me too"), row(3, "", "+15550100002", attachments = listOf(Attachment(99, "text/x-vcard", "ana.vcf"))),
                row(2, "The beach", "+15550100001", attachments = listOf(picture())), row(1, "Hello", "+15550100002"),
            ),
        )
        screen.onNodeWithText("Ana, Ben").assertIsDisplayed()
        screen.onAllNodesWithText("+15550100002").assertCountEquals(2)
        screen.onAllNodesWithText("+15550100001").assertCountEquals(1)
        screen.onNodeWithText("The beach").assertIsDisplayed()
        screen.onNodeWithText("ana.vcf").assertIsDisplayed().assertHasClickAction()
        screen.waitUntil(5_000) {
            ShadowLooper.idleMainLooper()
            screen.onNodeWithContentDescription("Photo").fetchSemanticsNode().size.let { it.width > it.height }
        }
        screen.onNodeWithContentDescription("Photo", useUnmergedTree = true).assertExists()
        screen.onNodeWithContentDescription("Add a photo").assertHasClickAction()
        screen.onNodeWithContentDescription("Photo").performTouchInput { longClick() }
        assertEquals("holding a picture opens the message menu", listOf(MMS_IDS + 2), held)
    }

    @Test fun `a photo that did not arrive can be tapped`() {
        show(listOf(row(1, "", "+15550100001", SendStatus.FAILED)), "+15550100001", "Ana")
        screen.onNodeWithText("Photo message not downloaded. Tap to try again").performClick()
        assertEquals(listOf(MMS_IDS + 1), retried)
        screen.onNodeWithText("Not sent. Tap to retry").assertDoesNotExist()
    }

    @Test fun `a new message can go to several people, each once`() {
        val sent = mutableStateOf("")
        screen.setContent { SmsTheme(Look.LIGHT) { NewMessagePage(Page.NewMessage("+15550100001"), {}) { out -> sent.value = "${out.to}|${out.text}|${out.photo}" } } }
        listOf("+15550100002", "555-010-0001").forEach { number ->
            screen.onNodeWithContentDescription("Add another person").performTextInput(number)
            screen.onNodeWithText("Send to $number").performClick()
        }
        screen.onNodeWithContentDescription("Text message").performTextInput("Hi all")
        screen.onNodeWithContentDescription("Send").performClick()
        assertEquals("+15550100001, +15550100002|Hi all|null", sent.value)
    }

    @Test fun `a chosen photo is shown, can be removed, and can be sent without words`() {
        var sent: Photo? = null
        val start = Page.NewMessage("+15550100001", photo = "content://mms/part/${picture().id}")
        screen.setContent { SmsTheme(Look.LIGHT) { NewMessagePage(start, {}) { out -> sent = out.photo } } }
        screen.waitUntil(5_000) {
            ShadowLooper.idleMainLooper()
            screen.onNodeWithContentDescription("Send").performClick()
            sent != null
        }
        assertEquals("image/jpeg", sent!!.type)
        screen.onNodeWithContentDescription("Remove photo", useUnmergedTree = true).performClick()
        screen.onNodeWithContentDescription("Remove photo", useUnmergedTree = true).assertDoesNotExist()
        sent = null
        screen.onNodeWithContentDescription("Send").performClick()
        assertNull("nothing left to send", sent)
    }
}
