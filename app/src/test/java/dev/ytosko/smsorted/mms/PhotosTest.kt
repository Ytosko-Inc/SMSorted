package dev.ytosko.smsorted.mms

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.sms.mms.*
import java.io.File
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** Real pictures need Android's real graphics code. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotosTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `big pictures shrink to fit, broken ones are refused`() {
        val noise = Random(1)
        val big = Bitmap.createBitmap(IntArray(1600 * 1200) { noise.nextInt() or (0xFF shl 24) }, 1600, 1200, Bitmap.Config.ARGB_8888)
        val file = File(context.cacheDir, "big.png").apply { outputStream().use { big.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val limit = photoLimit(300 * 1024)
        assertTrue(limit < 300 * 1024 && file.length() > limit)
        val photo = preparePhoto(context, Uri.fromFile(file), limit)!!
        assertTrue("${photo.bytes.size} > $limit", photo.bytes.size <= limit)
        assertEquals("image/jpeg", photo.type)
        val seen = BitmapFactory.decodeByteArray(photo.bytes, 0, photo.bytes.size)
        assertEquals(4f / 3, seen.width.toFloat() / seen.height, 0.02f)
        val request = SendRequest("T1", listOf("+15550100001", "+15550100002"), messageParts("x".repeat(500), photo), 1, false)
        assertTrue(request.toPdu().size < 300 * 1024)
        file.writeText("not a picture")
        assertNull(preparePhoto(context, Uri.fromFile(file), limit))
        assertNull(preparePhoto(context, Uri.parse("content://nowhere/1"), limit))
    }

    @Test fun `see-through pictures get a white background, small ones are not enlarged`() {
        val clear = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
        val file = File(context.cacheDir, "clear.png").apply { outputStream().use { clear.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val photo = preparePhoto(context, Uri.fromFile(file), 100_000)!!
        val seen = BitmapFactory.decodeByteArray(photo.bytes, 0, photo.bytes.size)
        assertEquals(40 to 20, seen.width to seen.height)
        assertEquals(Color.WHITE, seen.getPixel(20, 10))
    }
}
