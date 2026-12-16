package dev.connect.app.chat

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.connect.app.*
import dev.connect.app.sms.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Photos already on screen must not blink when the list scrolls back. */
internal val thumbnails =
    object : LruCache<Long, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount
    }

@Composable
internal fun MediaTile(media: Media, shape: Shape, report: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val label = mediaLabel(listOf(media))
    fun open() {
        scope.launch {
            if (!openMedia(context, media)) report("No app on this phone can open this file.")
        }
    }
    if (!media.image) {
        Surface(
            Modifier.padding(bottom = 4.dp).widthIn(max = 300.dp),
            shape = shape,
            color = colors.surfaceContainer,
        ) {
            Row(
                Modifier.clickable(enabled = media.opens, onClick = ::open).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.AttachFile, null)
                Column {
                    Text(label)
                    Text(
                        if (media.opens) media.name.orEmpty().ifBlank { "Tap to open" }
                        else "Connect can’t open this type of file.",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        return
    }
    var missing by remember(media.id) { mutableStateOf(false) }
    val bitmap by
        produceState(thumbnails.get(media.id), media.id) {
            if (value == null)
                value =
                    loadPhoto(context, media.id, 720)?.also { thumbnails.put(media.id, it) }
            missing = value == null
        }
    // The size is fixed, so a photo that loads late does not move the conversation.
    Box(
        Modifier.padding(bottom = 4.dp)
            .size(240.dp)
            .clip(shape)
            .background(colors.surfaceContainer)
            .clickable(enabled = bitmap != null, onClickLabel = "Open photo", onClick = ::open),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(
                remember(it) { it.asImageBitmap() },
                "Photo",
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        if (missing) Text("Can’t show this photo", color = colors.onSurfaceVariant)
    }
}

@Composable
internal fun DownloadCard(
    message: Interaction,
    state: Download,
    shape: Shape,
    download: () -> Unit,
) {
    val open = setOf(Download.Waiting, Download.Failed)
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.clickable(enabled = state in open, onClick = download)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state == Download.Running)
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.Photo, null)
            Column {
                Text("Photo message")
                val size = if (message.size > 0) " · ${(message.size + 1023) / 1024} KB" else ""
                Text(
                    when (state) {
                        Download.Running -> "Downloading"
                        Download.Waiting -> "Tap to download$size"
                        Download.Failed -> "Couldn’t download. Tap to try again"
                        Download.Gone -> "No longer available from your carrier"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
internal fun PickedPhoto(file: File, remove: () -> Unit) {
    val bitmap by
        produceState<Bitmap?>(null, file) {
            value =
                withContext(Dispatchers.IO) {
                    runCatching {
                            decode(android.graphics.ImageDecoder.createSource(file), 320)
                        }
                        .getOrNull()
                }
        }
    Box(Modifier.size(84.dp)) {
        Box(
            Modifier.fillMaxSize()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
        ) {
            bitmap?.let {
                Image(
                    remember(it) { it.asImageBitmap() },
                    "Photo to send",
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        SpringIconButton(remove, Modifier.align(Alignment.TopEnd)) {
            Icon(
                Icons.Outlined.Close,
                "Remove photo",
                Modifier.background(MaterialTheme.colorScheme.surface, CircleShape)
                    .padding(4.dp)
                    .size(16.dp),
            )
        }
    }
}
