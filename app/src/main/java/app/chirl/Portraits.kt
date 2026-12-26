package app.chirl

import app.chirl.look.*
import android.app.Notification
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Icon
import androidx.annotation.DrawableRes
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import java.nio.ByteBuffer

/*
 * The same faces and tiles as inside Chirl, drawn as pictures for the places that Android draws
 * itself: notifications and the home screen.
 */

internal fun Context.night() =
    resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

private fun canvas(edge: Int, draw: Canvas.(Paint) -> Unit): Bitmap =
    Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888).also {
        Canvas(it).draw(Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

/** The person's pebble, with their photo or their initials in their own colour. */
internal fun portrait(context: Context, person: Person, edge: Int = 192): Bitmap {
    val photo =
        person.photo?.let { readPhoto(context, it) }?.let { bytes ->
            runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                        decoder.setTargetSampleSize(maxOf(1, minOf(info.size.width, info.size.height) / edge))
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }
                .getOrNull()
        }
    val hue = huesFor(context.night(), strong = false).let { it[person.hue.mod(it.size)] }
    val shape = Pebble.of(person.name).path(Size(edge.toFloat(), edge.toFloat())).asAndroidPath()
    val center = edge / 2f
    return canvas(edge) { paint ->
        if (photo != null) {
            val scale = edge.toFloat() / minOf(photo.width, photo.height)
            val clamp = Shader.TileMode.CLAMP
            paint.shader =
                BitmapShader(photo, clamp, clamp).apply {
                    setLocalMatrix(
                        Matrix().apply {
                            setScale(scale, scale)
                            postTranslate(center - photo.width * scale / 2, center - photo.height * scale / 2)
                        }
                    )
                }
            drawPath(shape, paint)
        } else {
            paint.color = hue.shape.toArgb()
            drawPath(shape, paint)
            paint.color = hue.ink.toArgb()
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = edge * .36f
            paint.typeface = Typeface.create(Typeface.DEFAULT, 650, false)
            drawText(initials(person.name), center, center - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }
}

/** What an alert is about, on the rounded tile that everything but a person gets. */
internal fun emblem(context: Context, @DrawableRes icon: Int, warm: Boolean = false, quiet: Boolean = false, edge: Int = 192): Bitmap {
    val back = context.getColor(if (warm) R.color.widget_warm else if (quiet) R.color.widget_quiet else R.color.widget_tile)
    val ink = context.getColor(if (warm) R.color.widget_on_warm else if (quiet) R.color.widget_soft else R.color.widget_on_tile)
    return canvas(edge) { paint ->
        paint.color = back
        drawRoundRect(0f, 0f, edge.toFloat(), edge.toFloat(), edge * .36f, edge * .36f, paint)
        val pad = (edge * .29f).toInt()
        context.getDrawable(icon)!!.mutate().apply {
            setTint(ink)
            setBounds(pad, pad, edge - pad, edge - pad)
            draw(this@canvas)
        }
    }
}

/** The bird and Chirl's green, the same on every alert. What it is about stands at the other end. */
internal fun Notification.Builder.asChirl(context: Context): Notification.Builder =
    setSmallIcon(R.drawable.ic_bird).setColor(context.getColor(R.color.ic_launcher_background))

/** For an alert about [person], or about a number that is not saved. */
internal fun faceIcon(context: Context, person: Person?): Icon =
    Icon.createWithBitmap(person?.let { portrait(context, it) } ?: emblem(context, R.drawable.ic_stat_person))

/** Who an alert is from, with the picture that Android puts beside the words. */
internal fun alertPerson(context: Context, name: String, person: Person?): android.app.Person =
    android.app.Person.Builder().setName(name).setIcon(faceIcon(context, person)).setImportant(person != null).build()
