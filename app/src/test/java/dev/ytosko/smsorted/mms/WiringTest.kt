package dev.ytosko.smsorted.mms

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.app
import dev.ytosko.smsorted.data.SendStatus
import dev.ytosko.smsorted.data.isMms
import dev.ytosko.smsorted.sms.MmsDeliverReceiver
import dev.ytosko.smsorted.sms.mms.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLooper

/** FileProvider compares paths with "/", which never matches when these tests run on Windows. */
@Implements(className = "androidx.core.content.FileProvider\$SimplePathStrategy")
class AnyPathSeparator {
    @Implementation
    fun belongsToRoot(file: String, root: String) = file.replace('\\', '/').startsWith(root.replace('\\', '/') + "/")
}

/** The whole way through the real app, receivers and files included. Only the phone network is played by the test. */
@RunWith(AndroidJUnit4::class)
@Config(shadows = [AnyPathSeparator::class])
class WiringTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val network = shadowOf(context.getSystemService(SmsManager::class.java))
    private val dao by lazy { context.app.database.dao() }

    @Before fun phone() {
        FakePhone.install()
        // It remembers folders for the life of the app, but each test here is a new app with new folders.
        FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null).let { (it as MutableMap<*, *>).clear() }
    }

    private fun <T : Any> eventually(what: String, find: () -> T?): T {
        repeat(200) {
            ShadowLooper.idleMainLooper()
            find()?.let { return it }
            Thread.sleep(25)
        }
        throw AssertionError("never happened: $what")
    }

    private fun answer(intent: PendingIntent, code: Int, reply: ByteArray? = null) {
        assertTrue(shadowOf(intent).isBroadcastIntent)
        val filled = Intent(shadowOf(intent).savedIntent).apply { if (reply != null) putExtra(SmsManager.EXTRA_MMS_DATA, reply) }
        context.sendOrderedBroadcast(filled, null, null, null, code, null, null)
    }

    private fun read(uri: Uri) = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
    private fun files() = File(context.cacheDir, "mms").list().orEmpty().size

    @Test fun `from the push to the saved photo and the acknowledgement`() {
        context.sendBroadcast(
            Intent(Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION).setClass(context, MmsDeliverReceiver::class.java).putExtra("data", notificationPdu()),
        )
        val download = eventually("download") { network.lastDownloadedMultimediaMessageParams }
        assertEquals("http://mmsc.example.test/mms?id=18f3a2bc", download.locationUrl)
        val pdu = retrievedPdu("+15550100001", listOf("+15550100009"), messageParts("Hi", Photo(ByteArray(900) { 5 }, "image/jpeg")))
        context.contentResolver.openOutputStream(download.contentUri)!!.use { it.write(pdu) }
        answer(download.downloadedIntent!!, Activity.RESULT_OK)
        val acknowledgement = eventually("acknowledgement") { network.lastSentMultimediaMessageParams }
        assertArrayEquals(receivedPdu("T18f3a2bc"), read(acknowledgement.contentUri))
        val saved = runBlocking { dao.messages(dao.messageIds()) }.single()
        assertEquals("Hi", saved.body); assertEquals(1, saved.attachments.size)
        answer(acknowledgement.sentIntent!!, Activity.RESULT_OK)
        eventually("no files left behind") { if (files() == 0) true else null }
    }

    @Test fun `from the send button to the network's answer`() = runBlocking {
        val id = context.app.outgoing.send("+15550100001, +15550100002", "Hi both")!!
        assertTrue(id.isMms)
        val sent = network.lastSentMultimediaMessageParams
        assertNull("the phone knows where to send it", sent.locationUrl)
        assertEquals("SendReq", androidReads(read(sent.contentUri))!!.javaClass.simpleName)
        assertEquals("content", sent.contentUri.scheme)
        answer(sent.sentIntent!!, Activity.RESULT_OK, hex("8C 81 98 41 00 8D 92 92 80 8B 61 62 63 00"))
        eventually("sent") { runBlocking { dao.message(id) }?.takeIf { it.status == SendStatus.SENT } }
        assertEquals(1, FakePhone.count("pdu", "m_id = 'abc' AND msg_box = 2"))
    }
}
