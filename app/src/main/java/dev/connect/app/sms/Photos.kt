package dev.connect.app.sms

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.Telephony.Mms
import androidx.core.content.FileProvider
import dev.connect.app.Media
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val MAX_PHOTOS = 4
private const val MAX_PICK = 60L * 1024 * 1024

private fun folder(context: Context, name: String) = File(context.cacheDir, name).apply { mkdirs() }

internal fun mmsFolder(context: Context) = folder(context, "mms")

internal fun shareable(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, context.packageName + ".files", file)

/** Copies a picked photo, because access to the original ends with this screen. */
suspend fun keepPhoto(context: Context, uri: Uri): File? =
    withContext(Dispatchers.IO) {
        val file = File(mmsFolder(context), "pick-" + UUID.randomUUID())
        try {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= MAX_PICK)
                        out.write(buffer, 0, read)
                    }
                }
            }
            // Proves that it is a photo this phone can read.
            decode(ImageDecoder.createSource(file), 64)
            file
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

internal fun decode(source: ImageDecoder.Source, edge: Int): Bitmap =
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val longest = maxOf(info.size.width, info.size.height)
        if (longest > edge)
            decoder.setTargetSize(
                maxOf(1, info.size.width * edge / longest),
                maxOf(1, info.size.height * edge / longest),
            )
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

/**
 * Shrinks a photo to the carrier's limit. Re-encoding also removes the location and camera details
 * that the original may contain.
 */
internal fun fitPhoto(file: File, budget: Int, edge: Int): MmsPart {
    var type = ""
    val source = ImageDecoder.createSource(file)
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        type = info.mimeType
        decoder.setTargetSize(1, 1)
    }
    // Re-encoding would stop the animation.
    if (type == "image/gif" && file.length() <= budget)
        return MmsPart(type, "photo.gif", file.readBytes())
    var bitmap = decode(source, edge)
    if (bitmap.hasAlpha()) {
        val flat = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        bitmap = flat
    }
    repeat(12) {
        for (quality in listOf(90, 80, 70, 60)) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= budget) return MmsPart("image/jpeg", "photo.jpg", out.toByteArray())
        }
        bitmap =
            Bitmap.createScaledBitmap(
                bitmap,
                maxOf(1, bitmap.width * 3 / 4),
                maxOf(1, bitmap.height * 3 / 4),
                true,
            )
    }
    error("Photo does not fit")
}

internal fun partUri(id: Long): Uri = Uri.withAppendedPath(Mms.CONTENT_URI, "part/$id")

suspend fun loadPhoto(context: Context, id: Long, edge: Int): Bitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
                decode(ImageDecoder.createSource(context.contentResolver, partUri(id)), edge)
            }
            .getOrNull()
    }

/** Opens received media in a viewer. Other file types stay closed, because anyone can send one. */
suspend fun openMedia(context: Context, media: Media): Boolean {
    if (!media.opens) return false
    val file =
        withContext(Dispatchers.IO) {
            runCatching {
                    val extension =
                        android.webkit.MimeTypeMap.getSingleton()
                            .getExtensionFromMimeType(media.type) ?: "bin"
                    val file = File(folder(context, "open"), "media-${media.id}.$extension")
                    context.contentResolver.openInputStream(partUri(media.id))!!.use { input ->
                        file.outputStream().use(input::copyTo)
                    }
                    file
                }
                .getOrNull()
        } ?: return false
    return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(shareable(context, file), media.type)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        }
        .isSuccess
}

internal fun clearOldFiles(context: Context) {
    val limit = System.currentTimeMillis() - 24 * 3_600_000L
    listOf("mms", "open").forEach { name ->
        folder(context, name).listFiles()?.filter { it.lastModified() < limit }?.forEach {
            it.deleteRecursively()
        }
    }
}
