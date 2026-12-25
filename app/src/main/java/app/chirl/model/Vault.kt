package app.chirl.model

import android.content.Context
import android.net.Uri
import android.util.Base64
import app.chirl.Content
import app.chirl.OWN_PHOTO
import app.chirl.Repositories
import app.chirl.data.ArchiveException
import app.chirl.data.Backup
import app.chirl.data.Merged
import app.chirl.data.PrivateStore
import app.chirl.data.SavedText
import app.chirl.data.decode
import app.chirl.data.encode
import app.chirl.data.merge
import app.chirl.data.openArchive
import app.chirl.data.portable
import app.chirl.data.sealArchive
import app.chirl.matchNumber
import app.chirl.sms.Hold
import app.chirl.sms.Planned
import app.chirl.sms.PlannedTexts
import java.io.IOException
import kotlinx.coroutines.ensureActive
import java.security.MessageDigest
import java.io.InputStream
import java.io.File
import android.provider.Telephony
import app.chirl.sms.recipients
import app.chirl.sms.partUri
import app.chirl.sms.TrashedMessage
import app.chirl.sms.PhotoMessages
import app.chirl.data.writeBox
import app.chirl.data.readPhotos
import app.chirl.data.readHead
import app.chirl.data.keyFor
import android.content.ContentValues
import android.provider.Telephony.Sms
import app.chirl.data.ArchiveKey
import app.chirl.data.DeviceContacts
import app.chirl.data.KeptText
import app.chirl.deviceRepositories
import app.chirl.sms.isSmsApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** For work that runs without a screen, such as the backup Android starts at night. */
internal fun vaultOf(context: Context) =
    context.applicationContext.let { Vault(it, deviceRepositories(it), PlannedTexts(it), LinkKeeper(it, DeviceContacts(it))) }

/**
 * Backs up what exists only in Chirl and, if the person wants it, the texts in Android's store.
 * Calls and device contacts stay with Android. Drafts, keys and SIM choices stay out.
 */
internal class Vault(
    private val context: Context,
    private val repos: Repositories,
    private val planned: PlannedTexts,
    private val links: LinkKeeper,
) {
    private val store = PrivateStore(context)
    private val photoMessages = PhotoMessages(context)

    /** Where the pictures of the backup that was opened last can be read again. */
    private var opened: Pair<Uri, ArchiveKey>? = null

    private fun <T> Content<List<T>>.list(): List<T> =
        when (this) {
            is Content.Ready -> value
            Content.Empty -> emptyList()
            // A backup with a part missing would look complete.
            else -> throw IOException("unreadable")
        }

    private suspend fun collect(texts: Boolean = false, pictures: List<TrashedMessage> = emptyList()): Backup {
        // Without access to device contacts only Chirl's own are listed, which are all that count.
        val people = repos.contacts.load().list().filter { it.lookupUri == null }
        val photos =
            people.mapNotNull { it.photo }
                .filter { it.startsWith(OWN_PHOTO) }
                .mapNotNull { key ->
                    store.readBytes("photo.$key")?.let { key to Base64.encodeToString(it, Base64.NO_WRAP) }
                }
                .toMap()
        return Backup(
            made = System.currentTimeMillis(),
            people = people,
            photos = photos,
            notes = repos.notes.load().list(),
            reminders = repos.reminders.load().list(),
            preferences = repos.settings.preferences(),
            links = links.all(),
            scheduled =
                planned.load().list().filter { !it.sending }
                    .map { SavedText(it.id, it.number, it.body, it.at) },
            texts = if (texts) keptTexts() else emptyList(),
            pictures = pictures,
        )
    }

    /** Everything received and sent. Without access, a backup that asks for texts must fail, not look whole. */
    private fun keptTexts(): List<KeptText> =
        context.contentResolver
            .query(
                Sms.CONTENT_URI,
                arrayOf(Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.TYPE, Sms.READ),
                "${Sms.TYPE} IN (${Sms.MESSAGE_TYPE_INBOX}, ${Sms.MESSAGE_TYPE_SENT})",
                null,
                Sms.DATE,
            )
            ?.use {
                buildList(it.count) {
                    while (it.moveToNext())
                        add(
                            KeptText(
                                it.getString(0).orEmpty(),
                                it.getString(1).orEmpty(),
                                it.getLong(2),
                                it.getInt(3) == Sms.MESSAGE_TYPE_SENT,
                                it.getInt(4) != 0,
                            )
                        )
                }
            } ?: throw IOException("no texts")

    private val draft = File(context.noBackupFilesDir, "backup.part")

    /**
     * Writes the backup to a hidden file and opens it there, so the last good one is only replaced by
     * one that works. Returns how many texts are in it. [deliver] then puts it in its place.
     */
    suspend fun prepare(key: ArchiveKey, texts: Boolean): Int =
        withContext(Dispatchers.IO) {
            val parts = mutableListOf<Long>()
            val pictures =
                if (!texts) emptyList()
                else {
                    val members = recipients(context)
                    photoMessages.all().map { message ->
                        ensureActive()
                        photoMessages.whole(message, members) { part -> parts.size.also { parts += part } }
                    }
                }
            val content = portable(collect(texts, pictures))
            val head = sealArchive(encode(content).toByteArray(), key)
            if (decode(String(openArchive(head, key))) != content) throw IOException("not the same")
            // Under another name until it is checked: the draft before may be the only whole copy left.
            val next = File(context.noBackupFilesDir, "backup.next")
            try {
                val sums = parts.map { ByteArray(0) }.toMutableList()
                next.outputStream().buffered().use { out ->
                    if (parts.isEmpty()) out.write(head)
                    else
                        writeBox(
                            out, head, key,
                            parts.asSequence().mapIndexed { i, part ->
                                ensureActive()
                                context.contentResolver.openInputStream(partUri(part))!!.use { it.readBytes() }.also { sums[i] = sum(it) }
                            },
                        )
                }
                next.inputStream().buffered().use { input ->
                    val (again, more) = readHead(input)
                    if (!again.contentEquals(head) || more != parts.isNotEmpty()) throw IOException("not the same")
                    if (more)
                        readPhotos(input, head, key, parts.size).forEachIndexed { i, photo ->
                            if (!sum(photo).contentEquals(sums[i])) throw IOException("not the same")
                        }
                }
                if (!next.renameTo(draft)) throw IOException("not kept")
            } finally {
                next.delete()
            }
            content.texts.size + content.pictures.size
        }

    /**
     * Copies the prepared backup over [target] and compares the two. The old one is gone from the
     * first byte on, so the prepared file stays until they match, and this can simply run again.
     */
    suspend fun deliver(target: Uri) =
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(target, "wt")!!.use { out -> draft.inputStream().use { it.copyTo(out) } }
            val saved = context.contentResolver.openInputStream(target)!!.use(::sum)
            if (!saved.contentEquals(draft.inputStream().use(::sum))) throw IOException("not the same")
            draft.delete()
        }

    /** Forgets a prepared backup that no longer belongs to the chosen place or passphrase. */
    fun discard() {
        draft.delete()
    }

    private fun sum(bytes: ByteArray) = sum(bytes.inputStream())

    private fun sum(input: InputStream): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) return digest.digest()
            digest.update(buffer, 0, size)
        }
    }

    private fun <T> read(source: Uri, use: (InputStream) -> T): T =
        context.contentResolver.openInputStream(source)!!.buffered().use(use)

    /** Nothing is written here. The result shows what a restore would add. Every picture is checked. */
    suspend fun open(source: Uri, passphrase: CharArray): Merged =
        withContext(Dispatchers.IO) {
            val all =
                read(source) { input ->
                    val (head, more) = readHead(input)
                    val key = keyFor(head, passphrase)
                    val content =
                        try {
                            decode(String(openArchive(head, key)))
                        } catch (e: IllegalArgumentException) {
                            throw ArchiveException(ArchiveException.Reason.WrongPassphraseOrDamaged)
                        }
                    if (more) readPhotos(input, head, key, content.files).forEach { ensureActive() }
                    else if (content.files > 0) throw ArchiveException(ArchiveException.Reason.WrongPassphraseOrDamaged)
                    opened = source to key
                    content
                }
            // Android lets only the SMS app add texts, so the others are named instead of promised.
            val able = isSmsApp(context)
            val theirs = if (able) all else all.copy(texts = emptyList(), pictures = emptyList())
            val mine =
                collect(
                    texts = theirs.texts.isNotEmpty(),
                    pictures = if (theirs.pictures.isEmpty()) emptyList() else photoMessages.all(),
                )
            val merged = merge(mine, theirs, System.currentTimeMillis(), ::matchNumber, links::find)
            if (able) merged else merged.copy(change = merged.change.copy(held = all.texts.size + all.pictures.size))
        }

    /** Adds all of it, or puts everything back as it was. */
    suspend fun restore(merged: Merged) =
        withContext(Dispatchers.IO + NonCancellable) {
            // Read again, because another restore may have finished since the preview was made.
            val before =
                collect(
                    texts = merged.backup.texts.isNotEmpty(),
                    pictures = if (merged.backup.pictures.isEmpty()) emptyList() else photoMessages.all(),
                )
            val old = KEYS.associateWith { store.readBytes(it) }
            val content = merged.backup
            if (context.filesDir.usableSpace < 4L * encode(content).length)
                throw IOException("no room")
            fun <T> added(all: List<T>, now: List<T>, id: (T) -> String): List<T> {
                val have = now.map(id).toSet()
                return all.filter { id(it) !in have }
            }
            val people = added(content.people, before.people) { it.id }
            val photos =
                people.mapNotNull { it.photo }
                    .mapNotNull { key ->
                        content.photos[key]?.let { key to Base64.decode(it, Base64.NO_WRAP) }
                    }
                    .toMap()
            val here = before.texts.mapTo(HashSet()) { Triple(it.number, it.at, it.body) }
            val missing = content.texts.filter { here.add(Triple(it.number, it.at, it.body)) }
            val known = before.pictures.mapTo(HashSet()) { it.key }
            val added = mutableListOf<Uri>()
            val newest = newestText()
            try {
                if (people.isNotEmpty())
                    repos.contacts.addAll(
                        people.map { if (it.photo in photos) it else it.copy(photo = null) },
                        photos,
                    )
                added(content.notes, before.notes) { it.id }.forEach { repos.notes.put(it) }
                added(content.reminders, before.reminders) { it.id }
                    .forEach { repos.reminders.put(it) }
                // A text from another time must never go out on its own.
                val texts =
                    added(content.scheduled, before.scheduled) { it.id }
                        .map { Planned(it.id, it.number, it.body, it.at, -1, Hold.Restored) }
                if (texts.isNotEmpty()) planned.putAll(texts)
                links.add(content.links)
                repos.settings.update(content.preferences)
                // Last, because Android keeps them outside of what can be put back here.
                addPictures(content.pictures.filter { known.add(it.key) }, added)
                addTexts(missing)
            } catch (e: Exception) {
                runCatching { removeTexts(missing, newest) }
                added.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
                photos.keys.forEach { runCatching { store.remove("photo.$it") } }
                old.forEach { (key, value) ->
                    runCatching { if (value == null) store.remove(key) else store.writeBytes(key, value) }
                }
                repos.settings.preferences()
                throw e
            }
        }

    /** Only the SMS app may add to Android's texts. Each one is quiet: it is history, not news. */
    private fun addTexts(texts: List<KeptText>) {
        if (!isSmsApp(context)) return
        texts.chunked(200).forEach { some ->
            val rows =
                some.map {
                    ContentValues().apply {
                        put(Sms.ADDRESS, it.number)
                        put(Sms.BODY, it.body)
                        put(Sms.DATE, it.at)
                        put(Sms.TYPE, if (it.sent) Sms.MESSAGE_TYPE_SENT else Sms.MESSAGE_TYPE_INBOX)
                        put(Sms.READ, 1)
                        put(Sms.SEEN, 1)
                    }
                }
            val kept = context.contentResolver.bulkInsert(Sms.CONTENT_URI, rows.toTypedArray())
            if (kept < rows.size) throw IOException("texts not kept")
        }
    }

    private fun newestText(): Long =
        context.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID), null, null, "_id DESC LIMIT 1")
            ?.use { if (it.moveToFirst()) it.getLong(0) else 0 } ?: 0

    /** Takes back what [addTexts] added after row [newest]. A text that arrived meanwhile stays. */
    private fun removeTexts(texts: List<KeptText>, newest: Long) {
        if (texts.isEmpty() || !isSmsApp(context)) return
        val ours = texts.mapTo(HashSet()) { Triple(it.number, it.at, it.body) }
        val rows =
            context.contentResolver
                .query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.ADDRESS, Sms.DATE, Sms.BODY), "_id > ?", arrayOf("$newest"), null)
                ?.use {
                    buildList {
                        while (it.moveToNext())
                            if (Triple(it.getString(1).orEmpty(), it.getLong(2), it.getString(3).orEmpty()) in ours) add(it.getLong(0))
                    }
                }
                .orEmpty()
        rows.chunked(400).forEach { context.contentResolver.delete(Sms.CONTENT_URI, "_id IN (${it.joinToString(",")})", null) }
    }

    /** Reads the backup's pictures once more, from first to last, and keeps those of [messages]. */
    private fun addPictures(messages: List<TrashedMessage>, added: MutableList<Uri>) {
        if (messages.isEmpty() || !isSmsApp(context)) return
        val (source, key) = requireNotNull(opened)
        val threads = HashMap<Set<String>, Long>()
        fun put(message: TrashedMessage, files: Map<Int, ByteArray>) {
            val people = message.recipients.toSet()
            val thread = threads.getOrPut(people) { Telephony.Threads.getOrCreateThreadId(context, people) }
            // A SIM's number in Android means nothing on another phone. These are history, not news.
            val quiet = message.copy(values = message.values - "sub_id" + mapOf("read" to "1", "seen" to "1"))
            added += photoMessages.put(quiet, thread, message.parts.map { part -> part.file?.let(files::getValue) })
        }
        val (plain, pictured) = messages.partition { message -> message.parts.none { it.file != null } }
        plain.forEach { put(it, emptyMap()) }
        if (pictured.isEmpty()) return
        val last = pictured.associateBy { message -> message.parts.maxOf { it.file ?: -1 } }
        val wanted = pictured.flatMap { it.parts }.mapNotNull { it.file }.toSet()
        read(source) { input ->
            val (head, _) = readHead(input)
            val count = decode(String(openArchive(head, key))).files
            val files = HashMap<Int, ByteArray>()
            readPhotos(input, head, key, count).forEachIndexed { i, photo ->
                if (i in wanted) files[i] = photo
                last[i]?.let {
                    put(it, files)
                    files.clear()
                }
            }
        }
    }

    private companion object {
        val KEYS =
            listOf("people.v1", "notes.v1", "reminders.v1", "planned.v1", "links.v1", "preferences.v1")
    }
}
