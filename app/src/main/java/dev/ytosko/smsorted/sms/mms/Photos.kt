package dev.ytosko.smsorted.sms.mms

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** A picture ready to be sent. */
class Photo(val bytes: ByteArray, val type: String)

private const val LARGEST_SIDE = 2048
private const val SMALLEST_SIDE = 160

/** Room for the text, the layout and the addresses, and for carriers that count differently. */
fun photoLimit(maxMessageSize: Int): Int = maxMessageSize - max(maxMessageSize / 10, 10 * 1024)

/**
 * Makes a picture small enough for the carrier. It is always written anew, which also drops hidden details
 * such as where it was taken. Null when it cannot be read or made small enough.
 */
fun preparePhoto(context: Context, uri: Uri, limit: Int): Photo? = try {
    movingPicture(context, uri, limit) ?: shrink(decodeScaled(context, uri, LARGEST_SIDE), limit)
} catch (_: Exception) {
    null
} catch (_: OutOfMemoryError) {
    null
}

/** Keeps the shape, turns it the right way up, and never makes it larger than it was. */
fun decodeScaled(context: Context, uri: Uri, side: Int): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = side.toFloat() / max(info.size.width, info.size.height)
        if (scale < 1) decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
    }

/** A GIF loses its movement when written anew, so a small one is sent as it is. */
private fun movingPicture(context: Context, uri: Uri, limit: Int): Photo? {
    if (context.contentResolver.getType(uri) != "image/gif") return null
    val buffer = ByteArray(limit + 1)
    var size = 0
    context.contentResolver.openInputStream(uri)?.use { input ->
        while (size < buffer.size) {
            val read = input.read(buffer, size, buffer.size - size)
            if (read < 0) break
            size += read
        }
    }
    return if (size in 1..limit) Photo(buffer.copyOf(size), "image/gif") else null
}

private fun shrink(original: Bitmap, limit: Int): Photo? {
    // JPEG has no transparency and would turn it black.
    var picture = if (original.hasAlpha()) Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888).also {
        it.eraseColor(Color.WHITE)
        Canvas(it).drawBitmap(original, 0f, 0f, null)
    } else original
    while (true) {
        for (quality in intArrayOf(90, 80, 70, 60)) {
            val out = ByteArrayOutputStream()
            picture.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= limit) return Photo(out.toByteArray(), "image/jpeg")
        }
        if (max(picture.width, picture.height) <= SMALLEST_SIDE) return null
        picture = Bitmap.createScaledBitmap(picture, (picture.width * 0.7f).roundToInt().coerceAtLeast(1), (picture.height * 0.7f).roundToInt().coerceAtLeast(1), true)
    }
}
