package app.chirl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.core.net.toUri
import app.chirl.data.PrivateStore
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The colour of a person's shape, of the initials on it, and a strong one for plain ground. */
internal data class Hue(val shape: Color, val ink: Color, val strong: Color)

/**
 * By [Person.hue]. Every pair keeps the initials easy to read. The order is saved with people, so
 * a new colour goes last.
 */
internal val dayHues =
    listOf(
        Hue(Color(0xFFA5F3CA), Color(0xFF002F1D), Color(0xFF006C4A)),
        Hue(Color(0xFFFFDDB3), Color(0xFF392300), Color(0xFF825500)),
        Hue(Color(0xFFE4DFFF), Color(0xFF200088), Color(0xFF594CC3)),
        Hue(Color(0xFFFFDADA), Color(0xFF580013), Color(0xFFA83541)),
        Hue(Color(0xFFCDE5FF), Color(0xFF002A45), Color(0xFF00639A)),
        Hue(Color(0xFFE3E98D), Color(0xFF272A00), Color(0xFF5D6300)),
    )
private val nightHues =
    listOf(
        Hue(Color(0xFF005236), Color(0xFF8EFEC8), Color(0xFF6BDBA8)),
        Hue(Color(0xFF624000), Color(0xFFFFE4C3), Color(0xFFFFB94F)),
        Hue(Color(0xFF453F7B), Color(0xFFEAE5FF), Color(0xFFC6BFFF)),
        Hue(Color(0xFF743136), Color(0xFFFFE1E1), Color(0xFFFFB3B5)),
        Hue(Color(0xFF004A75), Color(0xFFD8EAFF), Color(0xFF95CCFF)),
        Hue(Color(0xFF464A00), Color(0xFFE8F069), Color(0xFFC6CE4A)),
    )
private val dayHuesHigh =
    listOf(
        Hue(Color(0xFF005236), Color(0xFFFFFFFF), Color(0xFF006C4A)),
        Hue(Color(0xFF624000), Color(0xFFFFFFFF), Color(0xFF825500)),
        Hue(Color(0xFF453F7B), Color(0xFFFFFFFF), Color(0xFF594CC3)),
        Hue(Color(0xFF743136), Color(0xFFFFFFFF), Color(0xFFA83541)),
        Hue(Color(0xFF004A75), Color(0xFFFFFFFF), Color(0xFF00639A)),
        Hue(Color(0xFF464A00), Color(0xFFFFFFFF), Color(0xFF5D6300)),
    )
private val nightHuesHigh =
    listOf(
        Hue(Color(0xFF8AD6AF), Color(0xFF00150B), Color(0xFF6BDBA8)),
        Hue(Color(0xFFF6BC69), Color(0xFF1B0E00), Color(0xFFFFB94F)),
        Hue(Color(0xFFC6BFFF), Color(0xFF0D0048), Color(0xFFC6BFFF)),
        Hue(Color(0xFFFFB3B5), Color(0xFF2C0006), Color(0xFFFFB3B5)),
        Hue(Color(0xFF96CCFE), Color(0xFF001222), Color(0xFF95CCFF)),
        Hue(Color(0xFFC7CC74), Color(0xFF111200), Color(0xFFC6CE4A)),
    )

internal fun huesFor(dark: Boolean, strong: Boolean) =
    if (dark) if (strong) nightHuesHigh else nightHues else if (strong) dayHuesHigh else dayHues

/** Leans towards the wallpaper's colour, never so far that two people start to look alike. */
internal fun Hue.towards(main: Color): Hue {
    val target = FloatArray(3).also { ColorUtils.colorToHSL(main.toArgb(), it) }
    if (target[1] < .08f) return this
    fun lean(color: Color): Color {
        val own = FloatArray(3).also { ColorUtils.colorToHSL(color.toArgb(), it) }
        val apart = (target[0] - own[0] + 540f) % 360f - 180f
        own[0] = (own[0] + (apart / 2).coerceIn(-15f, 15f) + 360f) % 360f
        return Color(ColorUtils.HSLToColor(own))
    }
    return Hue(lean(shape), lean(ink), lean(strong))
}

internal val LocalHues = staticCompositionLocalOf { dayHues }

@Composable internal fun hues(): List<Hue> = LocalHues.current

/** Somebody you have not saved, and a business, have no colour of their own. */
@Composable
private fun nobody() = MaterialTheme.colorScheme.let { Hue(it.secondaryContainer, it.onSecondaryContainer, it.primary) }

/** Only a number, or a caller who hides it: a stand-in made for a list, and nobody's contact. */
private val Person.unsaved
    get() = id == "unknown" || name == phone

/** The colour that stands for this person everywhere. */
@Composable
internal fun hueOf(person: Person?): Hue =
    if (person == null || person.unsaved) nobody() else hues().let { it[person.hue.mod(it.size)] }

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
    shape: Shape? = null,
    modifier: Modifier = Modifier,
    number: String = "",
    /** Dark on light turned round, for a face on its own colour. */
    flip: Boolean = false,
) {
    val unsaved = person == null || person.unsaved
    val service = unsaved && app.chirl.smart.isService(number.ifBlank { person?.phone.orEmpty() })
    val colors = MaterialTheme.colorScheme
    val hue =
        if (service) nobody() else hueOf(person)
    val back = if (flip) hue.ink else hue.shape
    val ink = if (flip) hue.shape else hue.ink
    val outline =
        shape
            // A business is not a person, so it gets the square tile that other things get.
            ?: if (service) RoundedCornerShape(size * .37f)
            else remember(person?.name, number) { Pebble.of(person?.name ?: number) }
    val photo = facePhoto(person?.photo, size > 72.dp)
    val trail = LocalFaceTrail.current
    val id = person?.id.orEmpty()
    Box(
        modifier
            .then(if (trail != null && !flip && id.isNotEmpty()) Modifier.onPlaced { trail.mark(id, it) } else Modifier)
            .size(size)
            .clip(outline)
            .background(back),
        contentAlignment = Alignment.Center,
    ) {
        when {
            group -> Icon(Glyph.People, null, Modifier.size(size / 2), tint = ink)
            service -> Icon(Glyph.Shop, null, Modifier.size(size / 2), tint = ink)
            photo != null ->
                Image(
                    remember(photo) { photo.asImageBitmap() },
                    null,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            // A number has no initials.
            unsaved || person.name.none(Char::isLetter) ->
                Icon(Glyph.Person, null, Modifier.size(size / 2), tint = ink)
            else ->
                Text(
                    initials(person.name),
                    color = ink,
                    fontSize = (size.value * .34f).sp,
                    fontWeight = FontWeight.SemiBold,
                )
        }
    }
}
