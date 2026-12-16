package dev.connect.app

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import dev.connect.app.data.PrivateStore
import dev.connect.app.reminders.LocalReminders
import dev.connect.app.reminders.RemindersRepository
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
)

@Serializable
data class Preferences(
    val onboarded: Boolean = false,
    val theme: String = "System",
    val reducedMotion: Boolean = false,
    val pip: Boolean = true,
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
    val archived: Set<String> = emptySet(),
    val muted: Set<String> = emptySet(),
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
    val code: dev.connect.app.smart.Code? = null,
    val codeExpiry: Long? = null,
    /** SIM of a call, as its [dev.connect.app.phone.key]. */
    val via: String = "",
) {
    /** For lists outside Messages, where a code must not show. */
    val summary
        get() = if (code == null) label else "Code"
}

@Serializable
data class Note(val id: String, val personId: String, val text: String, val timestamp: Long = 0)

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

interface ContactsRepository : Feed<Person> {
    /** The one person with this number. Null when nobody or more than one person has it. */
    suspend fun find(number: String): Person?

    /** Whether anyone has this number, also when several people share it. */
    suspend fun known(number: String): Boolean

    suspend fun add(person: Person)
}

interface NotesRepository : Feed<Note> {
    suspend fun put(note: Note)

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
                .also(dev.connect.app.phone.CallSettings::set)
        }

    override suspend fun update(value: Preferences) =
        withContext(Dispatchers.IO) {
            store.write("preferences.v1", json.encodeToString(value))
            dev.connect.app.phone.CallSettings.set(value)
        }

    private fun local() =
        store.read("people.v1")?.let { json.decodeFromString<List<Person>>(it) }.orEmpty()

    override suspend fun add(person: Person) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val existing = local()
                require(existing.none { it.id != person.id && matchNumber(it.phone, person.phone) })
                store.write(
                    "people.v1",
                    json.encodeToString(existing.filterNot { it.id == person.id } + person),
                )
            }
        }

    private fun owners(number: String): List<Person> {
        val saved = local().filter { p -> p.numbers.any { matchNumber(it, number) } }
        val device =
            if (context.grants()[Access.Contacts] == Grant.Ready) findDevicePeople(context, number)
            else emptyList()
        return saved + device
    }

    override suspend fun find(number: String): Person? =
        withContext(Dispatchers.IO) { owners(number).singleOrNull() }

    override suspend fun known(number: String): Boolean =
        withContext(Dispatchers.IO) { owners(number).isNotEmpty() }

    override suspend fun load(): Content<List<Person>> =
        withContext(Dispatchers.IO) {
            val people = local().toMutableList()
            if (context.grants()[Access.Contacts] == Grant.Ready) {
                people.addAll(loadDevicePeople(context))
            }
            people.sortedBy { it.name.lowercase() }.content()
        }
}

private class LocalNotes(context: Context) : NotesRepository {
    private val store = PrivateStore(context)
    private val lock = Mutex()

    private fun read() =
        store.read("notes.v1")?.let { Json.decodeFromString<List<Note>>(it) }.orEmpty()

    private suspend fun modify(change: (List<Note>) -> List<Note>) =
        withContext(Dispatchers.IO) {
            lock.withLock { store.write("notes.v1", Json.encodeToString(change(read()))) }
        }

    override suspend fun load() = withContext(Dispatchers.IO) { read().content() }

    override suspend fun put(note: Note) = modify { notes ->
        notes.filterNot { it.id == note.id } + note
    }

    override suspend fun delete(id: String) = modify { notes -> notes.filterNot { it.id == id } }
}

fun deviceRepositories(context: Context): Repositories {
    val local = LocalData(context.applicationContext)
    return Repositories(
        calls = Feed { history(context, Access.Phone) },
        contacts = local,
        messages = Feed { history(context, Access.Sms) },
        notes = LocalNotes(context),
        reminders = LocalReminders(context),
        settings = local,
    )
}
