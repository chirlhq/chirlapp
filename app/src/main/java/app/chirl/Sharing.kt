package app.chirl

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.net.Uri
import app.chirl.data.Card
import app.chirl.data.readCards
import app.chirl.data.writeCards
import app.chirl.sms.mmsFolder
import app.chirl.sms.shareable
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val CARD_TYPE = "text/x-vcard"
private const val CARD_LIMIT = 20 * 1024 * 1024

internal fun Person.card(photo: ByteArray? = null) =
    Card(name, numbers, listOf(email).filter(String::isNotBlank), company, cardBirthday(birthday), photo = photo)

/** A birthday as cards write it. One typed in words keeps its day, month and year. */
internal fun cardBirthday(typed: String): String =
    if (typed.isBlank() || runCatching { java.time.LocalDate.parse(typed) }.isSuccess) typed
    else
        app.chirl.reminders.parseBirthday(typed)?.toString()?.let { day ->
            // The day is written "--04-12", and the year takes the place of the first two marks.
            Regex("\\b\\d{4}\\b").find(typed)?.let { it.value + day.drop(1) } ?: day
        } ?: typed

/** The same details as plain words, for a text or an app without contact cards. */
internal fun Person.words() =
    (listOf(name) + numbers + listOf(email, company)).filter(String::isNotBlank).joinToString("\n")

/** Writes a contact card that other apps can open. Private notes are never part of it. */
internal suspend fun cardFile(context: Context, person: Person): File =
    withContext(Dispatchers.IO) {
        val name = person.name.filter { it.isLetterOrDigit() || it == ' ' }.trim().ifBlank { "Contact" }
        val folder = File(mmsFolder(context), UUID.randomUUID().toString()).apply { mkdirs() }
        File(folder, "$name.vcf").apply { writeText(writeCards(listOf(person.card()))) }
    }

internal suspend fun shareCard(context: Context, person: Person) {
    val uri = shareable(context, cardFile(context, person))
    launchExternal(
        context,
        Intent.createChooser(
            Intent(Intent.ACTION_SEND)
                .setType(CARD_TYPE)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = ClipData.newRawUri(null, uri) },
            null,
        ),
    )
}

internal fun shareWords(context: Context, person: Person) =
    launchExternal(
        context,
        Intent.createChooser(
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, person.words()),
            null,
        ),
    )

/** Null when the file cannot be read or is far too large to be contacts. */
internal suspend fun readCardFile(context: Context, uri: Uri): List<Card>? =
    withContext(Dispatchers.IO) {
        runCatching {
                context.contentResolver.openInputStream(uri)!!.use { input ->
                    val bytes = input.readNBytesUpTo(CARD_LIMIT + 1)
                    require(bytes.size <= CARD_LIMIT)
                    readCards(String(bytes))
                }
            }
            .getOrNull()
    }

/** [java.io.InputStream.readNBytes] needs Android 13. */
private fun java.io.InputStream.readNBytesUpTo(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** Returns false when the file could not be written completely. */
internal suspend fun exportCards(context: Context, people: List<Person>, uri: Uri): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
                val text =
                    writeCards(people.map { it.card(it.photo?.let { p -> readPhoto(context, p) }) })
                context.contentResolver.openOutputStream(uri, "wt")!!.use {
                    it.write(text.toByteArray())
                }
            }
            .isSuccess
    }

/** Copies a shared card, because access to the original ends soon. Null when it holds nobody. */
internal suspend fun keepCard(context: Context, uri: Uri): File? {
    val cards = readCardFile(context, uri)?.takeIf { it.isNotEmpty() } ?: return null
    return withContext(Dispatchers.IO) {
        runCatching {
                File(mmsFolder(context), "pick-" + UUID.randomUUID() + ".vcf").apply {
                    writeText(writeCards(cards))
                }
            }
            .getOrNull()
    }
}

/** Turns cards into Chirl contacts. A card without a number cannot be called or texted. */
internal suspend fun people(cards: List<Card>): Pair<List<Person>, Map<String, ByteArray>> {
    val photos = mutableMapOf<String, ByteArray>()
    val people =
        cards.mapNotNull { card ->
            val numbers = card.phones.map(String::trim).filter { it.any(Char::isDigit) }
            val first = numbers.firstOrNull() ?: return@mapNotNull null
            val photo =
                card.photo
                    ?.let { shrinkPhoto(ImageDecoder.createSource(ByteBuffer.wrap(it))) }
                    ?.let { bytes -> newPhotoKey().also { photos[it] = bytes } }
            val id = UUID.randomUUID().toString()
            Person(
                id,
                card.name.trim().ifBlank { first },
                first,
                card.emails.firstOrNull().orEmpty(),
                card.company,
                card.birthday,
                id.hashCode().mod(5),
                numbers.drop(1),
                photo = photo,
            )
        }
    return people to photos
}
