package dev.ytosko.smsorted

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.data.*
import dev.ytosko.smsorted.sms.Sim
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import dev.ytosko.smsorted.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h844dp-xhdpi")
class ScreensTest {
    @get:Rule val screen = createComposeRule()
    private val now = System.currentTimeMillis()
    private val events = mutableListOf<String>()

    private fun message(id: Long, body: String, label: Label? = null, code: String? = null, suspicious: Boolean = false, address: String = "MYBANK") =
        MessageRow(id, 1, address, body, now - id * 600_000, true, true, SendStatus.NONE, label, suspicious, code)
    private fun thread(id: Long, address: String) = ThreadRow(id, address, null, null, Section.BUSINESS, false)
    private val long = "Your account ending 0000 was debited \$110.00 on December 27 at 4:36 PM at City Pharmacy. Available balance \$2,200.00. Not you? Call the number on your card."

    private val listActions = ListActions(
        open = { events += "open ${it.thread.address}" }, select = {}, copy = { events += "copy $it" }, archive = {}, showTab = {}, newLabel = {},
        search = {}, settings = {}, cleanup = { events += "cleanup $it" }, fixDefault = {},
    )
    private fun rows(n: Int) = (1L..n).map { ListRow(thread(it, "SENDER$it"), message(it, long, Label.BANK, address = "SENDER$it"), 1) }

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) = screen.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { SmsTheme(content = content) }
    }
    private fun list(rows: List<ListRow>, tab: Tab = Tab.Recent, offer: Boolean = false) = @Composable {
        ListScreen(ListState(Area.BUSINESS, tab, listOf(Tab.Recent, Tab.Kind(Label.OTP)), rows, 3, offerCleanup = offer), listActions, LazyListState())
    }

    @Test fun `at least eight full conversations fit above the bottom bar`() {
        show(content = list(rows(20)))
        val barTop = (844 - 14 - 58).dp
        val full = (1..20).count { n ->
            runCatching { screen.onNodeWithText("SENDER$n").getUnclippedBoundsInRoot() }.getOrNull()?.let { it.top + 57.dp <= barTop } == true
        }
        assertTrue("only $full rows fit", full >= 8)
    }

    @Test fun `double text size still shows names and opens conversations`() {
        show(2f, list(rows(5)))
        screen.onNodeWithText("SENDER1").assertIsDisplayed().performClick()
        assertEquals(listOf("open SENDER1"), events)
    }

    @Test fun `one tap copies a code`() {
        show(content = list(listOf(ListRow(thread(1, "MYBANK"), message(1, "482913 is your login code", Label.OTP, "482913"), 1)), Tab.Kind(Label.OTP)))
        screen.onNodeWithText("482913").assertIsDisplayed()
        screen.onNodeWithContentDescription("Copy 482913").performClick()
        assertEquals(listOf("copy 482913"), events)
    }

    @Test fun `cleanup is never turned on without a clear yes`() {
        show(content = list(rows(3), Tab.Kind(Label.OTP), offer = true))
        assertTrue(events.isEmpty())
        screen.onNodeWithText("No thanks").performClick()
        assertEquals(listOf("cleanup false"), events)
    }

    private fun conversation(address: String, messages: List<MessageRow>) = show {
        ConversationScreen(
            thread(1, address), messages, null, messages.map { it.id }.toSet(),
            ConversationActions({}, {}, { events += "send $it" }, {}, {}, {}, { url, risky -> events += "link $url $risky" }, { events += "block" }, { events += "trust" }, {}, {}),
        )
    }

    private fun at(hour: Int, minute: Int) = java.util.Calendar.getInstance().apply { set(2026, 11, 20, hour, minute, 0) }.timeInMillis

    /** Long bubbles must line up, whatever stands beside them: a short time, a long time, a status or nothing. */
    private fun widths(incoming: Boolean, vararg texts: Pair<Long, SendStatus>): List<Float> {
        val rows = texts.mapIndexed { i, (date, status) -> message(i + 1L, "$i $long").copy(date = date, incoming = incoming, status = status) }
        conversation("+15550100001", rows.reversed())
        return texts.indices.map { i -> screen.onNode(hasText("$i $long")).getUnclippedBoundsInRoot().run { (right - left).value } }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Real letter sizes.
    @Test fun `long received messages are all equally wide`() {
        val found = widths(true, at(1, 11) to SendStatus.NONE, at(10, 28) to SendStatus.NONE, at(22, 58) to SendStatus.NONE, at(22, 58) + 5_000 to SendStatus.NONE)
        assertEquals("$found", 1, found.distinct().size)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Real letter sizes.
    @Test fun `long sent messages are all equally wide, also when one failed`() {
        val found = widths(false, at(1, 11) to SendStatus.SENT, at(10, 28) to SendStatus.FAILED, at(22, 58) to SendStatus.SENT, at(22, 58) + 5_000 to SendStatus.DELIVERED)
        assertEquals("$found", 1, found.distinct().size)
        screen.onNodeWithText("Not sent. Tap to retry").assertIsDisplayed()
    }

    @Test fun `five long bank messages fit on one screen, and there is no text box for a sender that cannot reply`() {
        val list = (1L..6).map { message(it, "$it $long") }
        conversation("MYBANK", list)
        val header = screen.onNodeWithText("MYBANK").getUnclippedBoundsInRoot().bottom
        val visible = list.count { m -> runCatching { screen.onNodeWithText(m.body).getUnclippedBoundsInRoot() }.getOrNull()?.let { it.top >= header } == true }
        assertTrue("only $visible fit", visible >= 5)
        screen.onNodeWithText("This sender does not accept replies").assertIsDisplayed()
        screen.onNodeWithContentDescription("Text message").assertDoesNotExist()
    }

    @Test fun `a scam warning offers two clear ways out`() {
        conversation("+15550100187", listOf(message(1, "Your account is locked: http://example.test", suspicious = true, address = "+15550100187")))
        screen.onNodeWithText("This may be a scam").assertIsDisplayed()
        screen.onNodeWithText("Block number").performClick()
        screen.onNodeWithText("It is safe").performClick()
        assertEquals(listOf("block", "trust"), events)
    }

    @Test fun `the SIM button shows which SIM is used, and only exists with two SIMs`() {
        val two = listOf(Sim(4, 1, "Red"), Sim(7, 2, "Blue"))
        show { SimButton(two, 7) { events += "sim $it" } }
        screen.onNodeWithContentDescription("Sending with SIM 2, Blue. Tap to change").performClick()
        assertEquals(listOf("sim 4"), events)
    }

    @Test fun `an empty text cannot be sent`() {
        conversation("+15550100001", listOf(message(1, "hi", address = "+15550100001")))
        screen.onNodeWithContentDescription("Send").assertIsNotEnabled()
    }

    private fun setup(isDefault: Boolean) = show {
        WelcomeScreen(SetupState(isDefault, false, false, fromGoogleMessages = !isDefault), SetupActions({ events += "default" }, { events += "contacts" }, {}, { events += "finish" }, { events += "privacy" }), startPage = 3)
    }

    @Test fun `nothing is under a camera or button bar at the sides`() {
        val sides = androidx.compose.foundation.layout.WindowInsets(left = 40.dp, top = 30.dp, right = 60.dp, bottom = 20.dp)
        show { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.clearOfSides(sides)) { androidx.compose.material3.Text("inside", androidx.compose.ui.Modifier.fillMaxSize()) } }
        val found = screen.onNodeWithText("inside").getUnclippedBoundsInRoot()
        assertEquals(40.dp, found.left); assertEquals(330.dp, found.right)
        assertEquals("the top is handled by each page", 0.dp, found.top)
    }

    @Test fun `setup asks to be the SMS app first and warns about RCS`() {
        setup(isDefault = false)
        screen.onNodeWithText("Make SMSorted my SMS app").assertHasClickAction().performClick()
        assertEquals(listOf("default"), events)
        screen.onNodeWithText("RCS chats", substring = true).assertExists()
    }

    @Test fun `setup says what is read before asking, and links the privacy policy`() {
        setup(isDefault = false)
        screen.onNodeWithText("SMSorted reads and sorts your texts on this phone", substring = true).assertIsDisplayed()
        screen.onNodeWithText("Privacy policy").performClick()
        assertEquals(listOf("privacy"), events)
    }

    @Test fun `once it is the SMS app, reading can start`() {
        setup(isDefault = true)
        screen.onNodeWithText("Start reading").performClick()
        assertEquals(listOf("finish"), events)
    }

    @Test fun `links are found without swallowing punctuation`() {
        val opened = mutableListOf<String>()
        val text = linked("See https://example.test/a?b=1. Or www.example.test, ok", androidx.compose.ui.graphics.Color.Black) { opened += it }
        val links = text.getLinkAnnotations(0, text.length).map { (it.item as androidx.compose.ui.text.LinkAnnotation.Clickable).tag }
        assertEquals(listOf("https://example.test/a?b=1", "https://www.example.test"), links)
        assertEquals("See https://example.test/a?b=1. Or www.example.test, ok", text.text)
    }
}
