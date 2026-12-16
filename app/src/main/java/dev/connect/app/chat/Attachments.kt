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
internal fun MediaTile(
    media: Media,
    shape: Shape,
    go: (Screen) -> Unit,
    report: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val label = mediaLabel(listOf(media))
    fun open() {
        scope.launch {
            if (!openMedia(context, media)) report("No app on this phone can open this file.")
        }
    }
    if (media.type.contains("vcard", true)) {
        CardTile(partUri(media.id), shape, go)
        return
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
                        else "Chirl can’t open this type of file.",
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

/** Names the person, so it is clear who arrived before anything is saved. */
@Composable
private fun CardTile(source: android.net.Uri, shape: Shape, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val card by
        produceState<Pair<String, String>?>(null, source) {
            val cards = readCardFile(context, source).orEmpty()
            val first = cards.firstOrNull()
            value =
                if (first == null) "Contact card" to "Can’t read this card"
                else if (cards.size > 1) "${cards.size} contacts" to "View contacts"
                else first.name.ifBlank { "Contact" } to first.phones.firstOrNull().orEmpty()
        }
    Surface(
        { go(Screen(Page.Import, source.toString())) },
        Modifier.padding(bottom = 4.dp).widthIn(min = 200.dp, max = 300.dp),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Face(null)
            Column {
                Text(card?.first ?: "Contact card", maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    card?.second.orEmpty(),
                    maxLines = 1,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PickedCard(file: File, remove: () -> Unit) {
    val name by
        produceState("Contact", file) {
            value =
                withContext(Dispatchers.IO) {
                    runCatching { dev.connect.app.data.readCards(file.readText()).first().name }
                        .getOrNull()
                }
                    .orEmpty()
                    .ifBlank { "Contact" }
        }
    InputChip(
        true,
        remove,
        { Text(name, maxLines = 1) },
        leadingIcon = { Icon(Icons.Outlined.Person, null, Modifier.size(18.dp)) },
        trailingIcon = { Icon(Icons.Outlined.Close, "Remove contact", Modifier.size(18.dp)) },
    )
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
                val size = if (message.size > 0) " / ${(message.size + 1023) / 1024} KB" else ""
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
    if (file.extension == "vcf") {
        PickedCard(file, remove)
        return
    }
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
