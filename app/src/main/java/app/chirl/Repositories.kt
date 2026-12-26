package app.chirl

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asStateFlow
import app.chirl.model.byLetter
import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import app.chirl.data.PrivateStore
import app.chirl.data.moved
import app.chirl.data.readNotes
import app.chirl.data.without
import app.chirl.data.written
import app.chirl.reminders.LocalReminders
import app.chirl.reminders.RemindersRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class Person(
    val id: String,
    val name: String,
    val phone: String,
    val email: String = "",
    val company: String = "",
    val birthday: String = "",
    val hue: Int = 0,
    val otherNumbers: List<String> = emptyList(),
    val lookupUri: String? = null,
    val starred: Boolean = false,
    /** A device photo's address, or the key of one in Chirl's own storage. */
    val photo: String? = null,
)

@Serializable
data class Preferences(
    val onboarded: Boolean = false,
    val theme: String = "System",
    /** Colours from the wallpaper, on Android 12 and newer. */
    val wallpaper: Boolean = false,
    /** A black background in the dark theme. */
    val black: Boolean = false,
    val reducedMotion: Boolean = false,
    /** Touch feedback. Android can also turn it off for every app. */
    val haptics: Boolean = true,
    /** No longer used: a sideways swipe now moves between tabs. Kept so old backups still read. */
    val swipes: Boolean = true,
    /** Swipe a conversation to call or archive. Off, because a sideways swipe moves between tabs. */
    val rowSwipes: Boolean = false,
    /** Saved as "pip", its name in older versions and backups. */
    @kotlinx.serialization.SerialName("pip") val suggestions: Boolean = true,
    /** Summaries made on this device. Off until the person turns them on. */
    val summaries: Boolean = false,
    val favourites: Map<String, Boolean> = emptyMap(),
    val preferred: Map<String, String> = emptyMap(),
    val dismissed: Set<String> = emptySet(),
    /** Sending SIM chosen for a conversation, by normalized address. */
    val lines: Map<String, Int> = emptyMap(),
    /** SIM for calls. Empty leaves it to Android, and "ask" asks each time. */
    val callLine: String = "",
    /** SIM for calls to one number, by normalized address. */
    val callLines: Map<String, String> = emptyMap(),
    /** Numbers behind a long press on the keys 2 to 9. */
    val speedDial: Map<String, String> = emptyMap(),
    val filterSpam: Boolean = false,
    val silenceUnknown: Boolean = false,
    val silencePrivate: Boolean = false,
    /** Addresses the person marked as not spam. */
    val trusted: Set<String> = emptySet(),
    /** Conversations by normalized address, or by "thread:" and its number for groups. */
    val pinned: Set<String> = emptySet(),
    /** Time of archiving. A newer message brings the conversation back on its own. */
    val shelved: Map<String, Long> = emptyMap(),
    val muted: Set<String> = emptySet(),
    /** Corrected kinds of money texts by message. "None" is not about money. */
    val money: Map<String, String> = emptyMap(),
    /** Lanes the person chose, by normalized address, as [app.chirl.smart.Lane] names. */
    val lanes: Map<String, String> = emptyMap(),
    /** Offers older than this many days move to Trash. 0 keeps them. */
    val offersFor: Int = 0,
    /** Login and payment codes older than this many days move to Trash. 0 keeps them. */
    val codesFor: Int = 1,
    /** Texts from blocked numbers older than this many days move to Trash. 0 keeps them. */
    val blockedFor: Int = 0,
    /** The lane Messages opens on, as [app.chirl.smart.Lane] names. */
    val firstLane: String = "Personal",
    /** Added under every text the person sends. Empty adds nothing. */
    val signature: String = "",
    /** Starred texts, as [app.chirl.chat.starKey] names them. */
    val stars: Set<String> = emptySet(),
    /** The page that shows where the texts went has been seen. */
    val movedIn: Boolean = false,
    /** When What’s new was last looked at. The bell has a dot for anything newer. */
    val newsSeen: Long = 0,
    /** When it was last cleared. A bill from before is still in Money, but no longer new. */
    val newsCleared: Long = 0,
    /** Where new contacts are saved: empty for auto, "device", "chirl", or "<type>\n<name>". */
    val saveAccount: String = "",
)

/** One picture, video or file in a photo message. */
data class Media(val id: Long, val type: String, val name: String?) {
    val image
        get() = type.startsWith("image/")

    val opens
        get() =
            image ||
                type.startsWith("video/") ||
                type.startsWith("audio/") ||
                type.contains("vcard", true)
}

/** Types that Chirl can also send. */
internal val Media.forwards
    get() = image || type.contains("vcard", true)

enum class Download {
    Waiting,
    Running,
    /** It can be tried again. */
    Failed,
    /** The carrier no longer has it. */
    Gone,
}

data class Interaction(
    val id: String,
    val personId: String,
    val label: String,
    val time: String,
    val number: String = "",
    val timestamp: Long = 0,
    val incoming: Boolean = false,
    val missed: Boolean = false,
    val unread: Boolean = false,
    val failed: Boolean = false,
    val pending: Boolean = false,
    /** Normalized [number], filled in when history loads. */
    val address: String = "",
    val delivered: Boolean = false,
    /** No send result arrived, so the message may or may not have gone. */
    val unconfirmed: Boolean = false,
    /** It left the phone, but the network says it did not arrive. */
    val undelivered: Boolean = false,
    val line: Int? = null,
    val thread: Long = 0,
    val media: List<Media> = emptyList(),
    /** Text sent with [media]. Null for a plain text, where [label] is the whole message. */
    val caption: String? = null,
    /** Set while the content is still on the carrier's server. */
    val download: Download? = null,
    val size: Long = 0,
    /** Everyone in a group conversation. Empty for one person. */
    val members: List<String> = emptyList(),
    /** Who wrote this group message. */
    val sender: String? = null,
    /** A login or delivery code in this received text. */
    val code: app.chirl.smart.Code? = null,
    val codeExpiry: Long? = null,
    /** SIM of a call, as its [app.chirl.phone.key]. */
    val via: String = "",
) {
    /** For lists outside Messages, where a code must not show. */
    val summary
        get() = if (code == null) label else "Code"

    /** What the person wrote, without labels such as "Photo". */
    val written
        get() = if (download != null) "" else caption ?: label
}

@Serializable
data class Note(
    val id: String,
    /** Empty for a note about nobody. */
    val personId: String,
    val text: String,
    /** When it was first written. */
    val timestamp: Long = 0,
    /** When the days in [text] were written, if that was later. "Saturday" counts from here. */
    val said: Long = 0,
)

sealed interface Content<out T> {
    data object Loading : Content<Nothing>

    data object Empty : Content<Nothing>

    data class Denied(val access: Access) : Content<Nothing>

    data object Retry : Content<Nothing>

    data class Ready<T>(val value: T) : Content<T>
}

fun <T> List<T>.content(): Content<List<T>> = if (isEmpty()) Content.Empty else Content.Ready(this)

fun interface Feed<T> {
    suspend fun load(): Content<List<T>>
}

/** A feed that can give its newest rows before it has read everything. */
interface NewestFeed<T> : Feed<T> {
    suspend fun newest(count: Int): Content<List<T>>
}

/** A feed that can also read a few of its rows again, by their row in the phone's own table. */
interface RowFeed<T> : Feed<T> {
    /** Those of [ids] still there. Null when only a full read can tell. */
    suspend fun rows(ids: Set<Long>): List<T>?

    /** How many rows of this table a full read gives. Null when unknown. */
    suspend fun count(): Int?
}

interface ContactsRepository : Feed<Person> {
    /** The one person with this number. Null when nobody or more than one person has it. */
    suspend fun find(number: String): Person?

    /** Whether anyone has this number, also when several people share it. */
    suspend fun known(number: String): Boolean

    /** [photo] is saved under [Person.photo], which must be one of Chirl's own when saving privately. */
    suspend fun add(
        person: Person,
        photo: ByteArray? = null,
        target: app.chirl.model.ContactTarget = app.chirl.model.ContactTarget.Chirl,
    ): Person

    /** Saves all of them at once, or none when saving privately. [photos] is by [Person.photo]. */
    suspend fun addAll(
        people: List<Person>,
        photos: Map<String, ByteArray>,
        target: app.chirl.model.ContactTarget = app.chirl.model.ContactTarget.Chirl,
    ): List<Person>

    suspend fun delete(person: Person)

    /** Saves [whole] in place of itself and [gone]. Only for contacts saved in Chirl. */
    suspend fun replace(whole: Person, gone: Person)
}

interface NotesRepository : Feed<Note> {
    suspend fun put(note: Note)

    /** Saves the words only. Someone else may own a note by now, as after a merge. */
    suspend fun write(note: Note)

    suspend fun move(from: String, to: String)

    suspend fun deleteOf(person: String)

    suspend fun delete(id: String)
}

interface SettingsRepository {
    suspend fun preferences(): Preferences

    suspend fun update(value: Preferences)
}

data class Repositories(
    val calls: Feed<Interaction>,
    val contacts: ContactsRepository,
    val messages: Feed<Interaction>,
    val notes: NotesRepository,
    val reminders: RemindersRepository,
    val settings: SettingsRepository,
)

private class LocalData(private val context: Context) : ContactsRepository, SettingsRepository {
    private val store = PrivateStore(context)
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun preferences() =
        withContext(Dispatchers.IO) {
            (store.read("preferences.v1")?.let { json.decodeFromString<Preferences>(it) }
                    ?: Preferences())
                .also { app.chirl.phone.CallSettings.set(context, it) }
        }

    override suspend fun update(value: Preferences) =
        withContext(Dispatchers.IO) {
            store.write("preferences.v1", json.encodeToString(value))
            app.chirl.phone.CallSettings.set(context, value)
        }

    private fun local() =
        store.read("people.v1")?.let { json.decodeFromString<List<Person>>(it) }.orEmpty()

    private suspend fun modify(change: (List<Person>) -> List<Person>) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val before = local()
                val after = change(before)
                store.write("people.v1", json.encodeToString(after))
                // A photo is useless without its person. One that is in use is never removed.
                val used = after.mapNotNull { it.photo }.toSet()
                before.mapNotNull { it.photo }.filter { it !in used && it.startsWith(OWN_PHOTO) }
                    .forEach { store.remove("photo." + it) }
            }
        }

    override suspend fun add(
        person: Person,
        photo: ByteArray?,
        target: app.chirl.model.ContactTarget,
    ): Person {
        if (target !is app.chirl.model.ContactTarget.Chirl) {
            return withContext(Dispatchers.IO) {
                app.chirl.data.DeviceContacts(context).create(person, photo, target)
            }
        }
        if (photo != null)
            withContext(Dispatchers.IO) { store.writeBytes("photo." + person.photo, photo) }
        modify { existing ->
            require(
                existing.none { e ->
                    e.id != person.id &&
                        e.numbers.any { a -> person.numbers.any { matchNumber(a, it) } }
                }
            )
            existing.filterNot { it.id == person.id } + person
        }
        return person
    }

    override suspend fun addAll(
        people: List<Person>,
        photos: Map<String, ByteArray>,
        target: app.chirl.model.ContactTarget,
    ): List<Person> {
        if (target !is app.chirl.model.ContactTarget.Chirl) {
            return withContext(Dispatchers.IO) {
                val device = app.chirl.data.DeviceContacts(context)
                people.map { person -> device.create(person, person.photo?.let(photos::get), target) }
            }
        }
        withContext(Dispatchers.IO) {
            photos.forEach { (key, bytes) -> store.writeBytes("photo." + key, bytes) }
        }
        val ids = people.map { it.id }.toSet()
        modify { existing -> existing.filterNot { it.id in ids } + people }
        return people
    }

    override suspend fun delete(person: Person) {
        if (person.lookupUri != null)
            withContext(Dispatchers.IO) {
                app.chirl.data.DeviceContacts(context).delete(person)
            }
        else modify { list -> list.filterNot { it.id == person.id } }
    }

    override suspend fun replace(whole: Person, gone: Person) = modify { list ->
        list.filterNot { it.id == gone.id || it.id == whole.id } + whole
    }

    private fun owners(number: String): List<Person> {
        val saved = local().filter { p -> p.numbers.any { matchNumber(it, number) } }
        val device =
            if (context.grants()[Access.Contacts] == Grant.Ready) findDevicePeople(context, number)
            else emptyList()
        return saved + device
    }

    override suspend fun find(number: String): Person? =
        withContext(Dispatchers.IO) { soleOwner(owners(number)) }

    override suspend fun known(number: String): Boolean =
        withContext(Dispatchers.IO) { owners(number).isNotEmpty() }

    override suspend fun load(): Content<List<Person>> =
        withContext(Dispatchers.IO) {
            val people = local().toMutableList()
            if (context.grants()[Access.Contacts] == Grant.Ready) {
                people.addAll(loadDevicePeople(context))
            }
            people.byLetter().flatMap { it.second }.content()
        }
}

/** One for the app, because a note can also be saved from the call screen. */
private val notesLock = Mutex()

private val noteChanges = kotlinx.coroutines.flow.MutableStateFlow(0)

/** Counts changes to the notes, so an open screen also shows one written during a call. */
internal val notesRevision = noteChanges.asStateFlow()

private class LocalNotes(context: Context) : NotesRepository {
    private val store = PrivateStore(context)

    private fun read() =
        store.read("notes.v1")?.let(::readNotes).orEmpty()

    private suspend fun modify(change: (List<Note>) -> List<Note>) =
        withContext(Dispatchers.IO) {
            notesLock.withLock { store.write("notes.v1", Json.encodeToString(change(read()))) }
            noteChanges.update { it + 1 }
        }

    override suspend fun load() = withContext(Dispatchers.IO) { read().content() }

    override suspend fun put(note: Note) = modify { notes ->
        notes.filterNot { it.id == note.id } + note
    }

    override suspend fun write(note: Note) = modify { it.written(note) }

    override suspend fun move(from: String, to: String) = modify { it.moved(from, to) }

    override suspend fun deleteOf(person: String) = modify { it.without(person) }

    override suspend fun delete(id: String) = modify { notes -> notes.filterNot { it.id == id } }
}

fun deviceRepositories(context: Context): Repositories {
    val local = LocalData(context.applicationContext)
    return Repositories(
        calls =
            object : NewestFeed<Interaction> {
                override suspend fun load() = history(context, Access.Phone)

                override suspend fun newest(count: Int) = history(context, Access.Phone, newest = count)
            },
        contacts = local,
        messages =
            object : RowFeed<Interaction>, NewestFeed<Interaction> {
                override suspend fun load() = history(context, Access.Sms)

                override suspend fun newest(count: Int) = history(context, Access.Sms, newest = count)

                override suspend fun rows(ids: Set<Long>) =
                    (history(context, Access.Sms, ids) as? Content.Ready)?.value

                override suspend fun count() = textCount(context)
            },
        notes = LocalNotes(context),
        reminders = LocalReminders(context),
        settings = local,
    )
}
