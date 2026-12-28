package dev.ytosko.smsorted.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.app
import dev.ytosko.smsorted.sms.mms.Photo
import dev.ytosko.smsorted.sms.mms.photoLimit
import dev.ytosko.smsorted.sms.mms.preparePhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The picture that goes with the message being written. [ready] is null until it fits the carrier's limit. */
class PhotoChoice(val uri: String?, val ready: Photo?, val pick: () -> Unit, val remove: () -> Unit)

@Composable
fun rememberPhotoChoice(key: Any, start: String? = null): PhotoChoice {
    val context = LocalContext.current
    var uri by rememberSaveable(key) { mutableStateOf(start) }
    var ready by remember(key, uri) { mutableStateOf<Photo?>(null) }
    LaunchedEffect(key, uri) {
        val chosen = uri ?: return@LaunchedEffect
        // Prepared before sending, so a picture that cannot be used is noticed while the text is still there.
        ready = withContext(Dispatchers.IO) { preparePhoto(context, Uri.parse(chosen), photoLimit(context.app.mmsGateway.maxSize)) }
        if (ready == null) {
            uri = null
            Toast.makeText(context, R.string.photo_unreadable, Toast.LENGTH_LONG).show()
        }
    }
    // Android's own picker shows the pictures, so the app needs no access to them.
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { if (it != null) uri = it.toString() }
    return PhotoChoice(
        uri, ready,
        pick = {
            try { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            catch (_: ActivityNotFoundException) { Toast.makeText(context, R.string.no_app_for_this, Toast.LENGTH_LONG).show() }
        },
        remove = { uri = null },
    )
}

@Composable
fun PhotoPreview(photo: PhotoChoice) {
    val uri = photo.uri ?: return
    val c = Sms.colors
    Box(Modifier.padding(start = 6.dp, bottom = 8.dp)) {
        val picture = rememberPicture(uri, 320)
        Box(Modifier.padding(top = 10.dp, end = 10.dp).size(96.dp).clip(RoundedCornerShape(16.dp)).background(c.selected), Alignment.Center) {
            if (picture != null) Image(picture, stringResource(R.string.photo), Modifier.size(96.dp), contentScale = ContentScale.Crop)
            if (photo.ready == null) CircularProgressIndicator(Modifier.size(28.dp), c.accent, trackColor = c.card)
        }
        // Small to look at, full size to touch.
        Box(Modifier.align(Alignment.TopEnd).size(48.dp).press(label = stringResource(R.string.remove_photo), onClick = photo.remove), Alignment.TopEnd) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(c.floating), Alignment.Center) {
                androidx.compose.material3.Icon(Icons.close, stringResource(R.string.remove_photo), Modifier.size(15.dp), c.ink)
            }
        }
    }
}
