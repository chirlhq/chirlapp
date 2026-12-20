package app.chirl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import app.chirl.data.PrivateStore
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Text on an avatar. The avatar colours stay light in both themes. */
internal val AvatarInk = Color(0xff193c30)

/** Marks a photo in Chirl's own encrypted storage. Any other value is a device photo's address. */
internal const val OWN_PHOTO = "own:"

private val faces =
    object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

/** Device photos keep their address when they change, so a contacts change must clear them. */
internal fun forgetFaces() = faces.evictAll()

internal fun readPhoto(context: Context, photo: String): ByteArray? =
    runCatching {
            if (photo.startsWith(OWN_PHOTO)) PrivateStore(context).readBytes("photo." + photo)
            else context.contentResolver.openInputStream(photo.toUri())?.use { it.readBytes() }
        }
        .getOrNull()

private fun square(source: ImageDecoder.Source, edge: Int): Bitmap =
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val shortest = minOf(info.size.width, info.size.height)
        if (shortest > edge)
            decoder.setTargetSize(
                maxOf(1, info.size.width * edge / shortest),
                maxOf(1, info.size.height * edge / shortest),
            )
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

/** Makes a picked or received picture small and removes its location. Null when it isn't one. */
internal suspend fun shrinkPhoto(source: ImageDecoder.Source): ByteArray? =
    withContext(Dispatchers.Default) {
        runCatching {
                val bitmap = square(source, 480)
                ByteArrayOutputStream()
                    .also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    .toByteArray()
            }
            .getOrNull()
    }

internal fun newPhotoKey() = OWN_PHOTO + UUID.randomUUID()

@Composable
private fun facePhoto(photo: String?, large: Boolean): Bitmap? {
    if (photo == null) return null
    val context = LocalContext.current
    val key = photo + if (large) "#large" else ""
    val bitmap by
        produceState(faces.get(key), key) {
            if (value == null)
                value =
                    withContext(Dispatchers.IO) {
                        runCatching {
                                val bytes = readPhoto(context, photo) ?: return@runCatching null
                                square(
                                    ImageDecoder.createSource(ByteBuffer.wrap(bytes)),
                                    if (large) 480 else 160,
                                )
                            }
                            .getOrNull()
                    }
                        ?.also { faces.put(key, it) }
        }
    return bitmap
}

/**
 * A person's photo, or their initials until it loads and when there is none. A bank or shop that
 * is not a saved contact gets a building, the same in every list. [number] is who wrote or called.
 */
@Composable
internal fun Face(
    person: Person?,
    size: Dp = 48.dp,
    group: Boolean = false,
    shape: Shape = CircleShape,
    modifier: Modifier = Modifier,
    number: String = "",
) {
    val unsaved = person == null || person.name == person.phone
    val service = unsaved && app.chirl.smart.isService(number.ifBlank { person?.phone.orEmpty() })
    val photo = facePhoto(person?.photo, size > 72.dp)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(avatarPalette[(person?.hue ?: 3).mod(avatarPalette.size)]),
        contentAlignment = Alignment.Center,
    ) {
        when {
            group -> Icon(Icons.Outlined.Group, null, Modifier.size(size / 2), tint = AvatarInk)
            service -> Icon(Icons.Outlined.Business, null, Modifier.size(size / 2), tint = AvatarInk)
            photo != null ->
                Image(
                    remember(photo) { photo.asImageBitmap() },
                    null,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            // A number has no initials.
            person == null || person.name.none(Char::isLetter) ->
                Icon(Icons.Outlined.Person, null, Modifier.size(size / 2), tint = AvatarInk)
            else ->
                Text(
                    initials(person.name),
                    color = AvatarInk,
                    fontSize = (size.value * .34f).sp,
                    fontWeight = FontWeight.SemiBold,
                )
        }
    }
}
