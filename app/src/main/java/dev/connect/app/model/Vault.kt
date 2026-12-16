package dev.connect.app.model

import android.content.Context
import android.net.Uri
import android.util.Base64
import dev.connect.app.Content
import dev.connect.app.OWN_PHOTO
import dev.connect.app.Repositories
import dev.connect.app.data.ArchiveException
import dev.connect.app.data.Backup
import dev.connect.app.data.Merged
import dev.connect.app.data.PrivateStore
import dev.connect.app.data.SavedText
import dev.connect.app.data.decode
import dev.connect.app.data.encode
import dev.connect.app.data.merge
import dev.connect.app.data.openArchive
import dev.connect.app.data.portable
import dev.connect.app.data.sealArchive
import dev.connect.app.matchNumber
import dev.connect.app.sms.Hold
import dev.connect.app.sms.Planned
import dev.connect.app.sms.PlannedTexts
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Backs up what exists only in Chirl. Calls, texts and device contacts belong to Android. Codes,
 * drafts, keys and SIM choices stay out.
 */
internal class Vault(
    private val context: Context,
    private val repos: Repositories,
    private val planned: PlannedTexts,
    private val links: LinkKeeper,
) {
    private val store = PrivateStore(context)

    private fun <T> Content<List<T>>.list(): List<T> =
        when (this) {
            is Content.Ready -> value
            Content.Empty -> emptyList()
            // A backup with a part missing would look complete.
            else -> throw IOException("unreadable")
        }

    private suspend fun collect(): Backup {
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
        )
    }

    /** Reads the finished file again, so "saved" means that it can really be opened. */
    suspend fun save(target: Uri, passphrase: CharArray) =
        withContext(Dispatchers.IO) {
            val content = portable(collect())
            val sealed = sealArchive(encode(content).toByteArray(), passphrase)
            context.contentResolver.openOutputStream(target, "wt")!!.use { it.write(sealed) }
            if (decode(String(openArchive(read(target), passphrase))) != content)
                throw IOException("not the same")
        }

    private fun read(source: Uri): ByteArray =
        context.contentResolver.openInputStream(source)!!.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                if (out.size() + size > LIMIT)
                    throw ArchiveException(ArchiveException.Reason.TooLarge)
                out.write(buffer, 0, size)
            }
            out.toByteArray()
        }

    /** Nothing is written here. The result shows what a restore would add. */
    suspend fun open(source: Uri, passphrase: CharArray): Merged =
        withContext(Dispatchers.IO) {
            val theirs =
                try {
                    decode(String(openArchive(read(source), passphrase)))
                } catch (e: IllegalArgumentException) {
                    throw ArchiveException(ArchiveException.Reason.WrongPassphraseOrDamaged)
                }
            merge(collect(), theirs, System.currentTimeMillis(), ::matchNumber, links::find)
        }

    /** Adds all of it, or puts everything back as it was. */
    suspend fun restore(merged: Merged) =
        withContext(Dispatchers.IO + NonCancellable) {
            val before = collect()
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
            } catch (e: Exception) {
                photos.keys.forEach { runCatching { store.remove("photo.$it") } }
                old.forEach { (key, value) ->
                    runCatching { if (value == null) store.remove(key) else store.writeBytes(key, value) }
                }
                repos.settings.preferences()
                throw e
            }
        }

    private companion object {
        const val LIMIT = 64 * 1024 * 1024
        val KEYS =
            listOf("people.v1", "notes.v1", "reminders.v1", "planned.v1", "links.v1", "preferences.v1")
    }
}
