package dev.ytosko.smsorted

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.data.*
import dev.ytosko.smsorted.mms.FakePhone
import dev.ytosko.smsorted.notify.*
import dev.ytosko.smsorted.sms.*
import dev.ytosko.smsorted.sorting.*
import dev.ytosko.smsorted.ui.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h844dp-xhdpi")
class ReviewFindingsTest {
    @get:Rule val screen = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val now = System.currentTimeMillis()
    private fun message(id: Long, thread: Long, body: String, label: Label? = null, code: String? = null, address: String = "MYBANK") =
        MessageRow(id, thread, address, body, now - id * 600_000, true, true, SendStatus.NONE, label, false, code)
    private fun thread(id: Long, address: String) = ThreadRow(id, address, null, null, Section.BUSINESS, false)
    private val la = ListActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {})

    @Test fun `replying from a notification does not crash`() {
        FakePhone.install()
        val errors = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> errors += e }
        try {
            val i = Intent(AndroidNotifier.REPLY, Uri.parse("smsorted://1/1"), context, NotificationActions::class.java)
                .putExtra(MainActivity.THREAD, 1L).putExtra(AndroidNotifier.ADDRESS, "+15550100001")
            android.app.RemoteInput.addResultsToIntent(arrayOf(android.app.RemoteInput.Builder(AndroidNotifier.TEXT).build()), i, Bundle().apply { putCharSequence(AndroidNotifier.TEXT, "ok") })
            context.sendBroadcast(i)
            repeat(120) { ShadowLooper.idleMainLooper(); Thread.sleep(25) }
        } finally { Thread.setDefaultUncaughtExceptionHandler(old) }
        assertTrue("$errors", errors.isEmpty())
        assertEquals("the reply went out once", 1, FakePhone.count("sms", "body = 'ok'"))
    }

    @Test fun `leaving the OTP tab does not crash`() {
        val rows = listOf(ListRow(thread(5, "MYBANK"), message(1, 5, "a", Label.OTP, "111111"), 0), ListRow(thread(5, "MYBANK"), message(2, 5, "b", Label.OTP, "222222"), 0))
        val scroll = mapOf<Any, LazyListState>(Tab.Recent to LazyListState(), Tab.Kind(Label.OTP) to LazyListState())
        var tab by mutableStateOf<Tab>(Tab.Kind(Label.OTP))
        screen.setContent { SmsTheme { ListScreen(ListState(Area.BUSINESS, tab, listOf(Tab.Recent, Tab.Kind(Label.OTP)), rows, 0), la, scroll.getValue(tab)) } }
        screen.waitForIdle()
        tab = Tab.Recent
        val e = runCatching { screen.waitForIdle() }.exceptionOrNull()
        assertNull(e)
    }

    @Test fun `a conversation and its message may share a label`() {
        val r = ListRow(thread(5, "MYBANK"), message(1, 5, "a"), 0)
        val e = runCatching { screen.setContent { SmsTheme { ListScreen(ListState(Area.PERSONAL, Tab.Mine(1), listOf(Tab.Recent, Tab.Mine(1)), listOf(r, r), 0), la, LazyListState()) } }; screen.waitForIdle() }.exceptionOrNull()
        assertNull(e)
    }

    @Test fun `a search result far back opens at that message`() {
        val all = (1L..300).map { message(it, 5, "text number $it", address = "+15550100001") }
        var shown by mutableStateOf(emptyList<MessageRow>())
        val none = ConversationActions({}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {})
        screen.setContent { SmsTheme { ConversationScreen(thread(5, "+15550100001"), shown, 150L, emptySet(), none) } }
        screen.waitForIdle(); shown = all.take(80); screen.waitForIdle(); shown = all.take(160); screen.waitForIdle()
        val there = runCatching { screen.onNodeWithText("text number 150").assertIsDisplayed() }.isSuccess
        assertTrue(there)
    }

    @Test fun `a second request replaces the first person and text`() {
        var page by mutableStateOf<Page>(Page.NewMessage("+15550100001", "first text"))
        var sent = ""
        screen.setContent { SmsTheme { androidx.compose.animation.AnimatedContent(page, contentKey = { (it as Page.NewMessage).id }, label = "") { p -> NewMessagePage(p as Page.NewMessage, {}) { sent = "${it.to}|${it.text}" } } } }
        screen.waitForIdle()
        page = Page.NewMessage("+15550100002", "second text"); screen.waitForIdle()
        screen.onNodeWithContentDescription("Send").performClick(); screen.onNodeWithContentDescription("Send").performClick()
        assertEquals("+15550100002|second text", sent)
    }

    private fun says(words: String) = SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, words)

    @Test fun `a screen reader says who wrote each message`() {
        val none = ConversationActions({}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {})
        val texts = listOf(message(1, 5, "mine", address = "+15550100001").copy(incoming = false), message(2, 5, "theirs", address = "+15550100001"))
        screen.setContent { SmsTheme { ConversationScreen(thread(5, "+15550100001").copy(name = "Maya"), texts, null, emptySet(), none) } }
        screen.onNode(hasText("mine")).assert(says("You"))
        screen.onNode(hasText("theirs")).assert(says("Maya"))
    }

    @Test fun `only a code that will really be deleted says so`() {
        val none = ConversationActions({}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {})
        val codes = listOf(message(1, 5, "482913 is your login code", Label.OTP, "482913"), message(2, 5, "Gate code 7788, needed on Friday", Label.OTP, "7788"))
        screen.setContent { SmsTheme { ConversationScreen(thread(5, "MYBANK"), codes, null, setOf(1L), none) } }
        screen.onAllNodesWithText("Deleted in 24 hours").assertCountEquals(1)
    }

    @Test fun `a screen reader says which codes are new`() {
        val rows = listOf(ListRow(thread(5, "MYBANK"), message(1, 5, "a", Label.OTP, "111111"), 1), ListRow(thread(6, "SHOP"), message(2, 6, "b", Label.OTP, "222222"), 0))
        screen.setContent { SmsTheme { ListScreen(ListState(Area.BUSINESS, Tab.Kind(Label.OTP), listOf(Tab.Recent, Tab.Kind(Label.OTP)), rows, 1), la, LazyListState()) } }
        screen.onAllNodes(says("1 unread message")).assertCountEquals(1)
    }

    @Test fun `one tap sends once`() {
        var sends = 0
        screen.setContent { SmsTheme { NewMessagePage(Page.NewMessage("+15550100001", "hello"), {}) { sends++ } } }
        repeat(2) { screen.onNodeWithContentDescription("Send").performClick() }
        assertEquals(1, sends)
    }

    @Test fun `rows always belong to the tab that is shown`() {
        FakePhone.install()
        val vm = MainViewModel(context as android.app.Application)
        runBlocking { vm.dao.save(thread(5, "MYBANK")); vm.dao.save(listOf(message(1, 5, "a", Label.OTP, "111111"), message(2, 5, "b", Label.OTP, "222222"))) }
        val job = CoroutineScope(Dispatchers.Main.immediate).launch { vm.shown.collect {} }
        vm.show(Area.BUSINESS); vm.show(Tab.Kind(Label.OTP))
        repeat(80) { ShadowLooper.idleMainLooper(); Thread.sleep(10) }
        assertEquals(2, vm.shown.value!!.rows.size)
        vm.show(Tab.Recent); ShadowLooper.idleMainLooper()
        val shown = vm.shown.value!!
        assertEquals(if (shown.tab == Tab.Recent) 1 else 2, shown.rows.size)
        job.cancel()
    }

    @Test fun `hidden message text hides the code too`() {
        context.app.settings.change { it.copy(hidePreviews = true) }
        org.robolectric.Shadows.shadowOf(context as android.app.Application).grantPermissions("android.permission.POST_NOTIFICATIONS")
        context.app.notifier.show(Alert(5, 1, "MYBANK", "MYBANK", "482913 is your login code", Channel.CODES, "482913"))
        val n = context.getSystemService(android.app.NotificationManager::class.java).activeNotifications.single().notification
        assertTrue(n.actions.none { "482913" in it.title })
        context.app.settings.change { it.copy(hidePreviews = false) }
    }

    @Test fun `a code does not cover a bank alert from the same sender`() {
        org.robolectric.Shadows.shadowOf(context as android.app.Application).grantPermissions("android.permission.POST_NOTIFICATIONS")
        context.app.notifier.show(Alert(5, 1, "MYBANK", "MYBANK", "You paid $40", Channel.BUSINESS))
        context.app.notifier.show(Alert(5, 2, "MYBANK", "MYBANK", "482913 is your login code", Channel.CODES, "482913"))
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        assertEquals(2, manager.activeNotifications.size)
        AndroidNotifier.clear(context, 5); assertEquals(0, manager.activeNotifications.size)
    }

    @Test fun `sms links keep every character and every person`() {
        assertEquals("+15550100001" to "Tom & Jerry #1", readSmsLink(Uri.parse("sms:+15550100001?body=Tom%20%26%20Jerry%20%231")))
        assertEquals("+1555, +1666" to "", readSmsLink(Uri.parse("smsto:%2B1555;%2B1666")))
    }
}
