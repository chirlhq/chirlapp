package app.chirl.data

import app.chirl.sms.TrashedMessage
import app.chirl.sms.TrashedPart
import app.chirl.Note
import app.chirl.Person
import app.chirl.Preferences
import app.chirl.numbers
import app.chirl.reminders.Reminder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class Backup(
    val version: Int = 1,
    val made: Long,
    val people: List<Person>,
    val photos: Map<String, String>,
    val notes: List<Note>,
    val reminders: List<Reminder>,
    val preferences: Preferences,
    val links: Map<String, String>,
    val scheduled: List<SavedText>,
    /** Texts received and sent, when the person includes them. */
    val texts: List<KeptText> = emptyList(),
    /** Photo messages. Their pictures follow the backup, in the order of [TrashedPart.file]. */
    val pictures: List<TrashedMessage> = emptyList(),
) {
    val files: Int
        get() = pictures.sumOf { message -> message.parts.count { it.file != null } }
}

@Serializable
data class SavedText(val id: String, val number: String, val body: String, val at: Long)

/** One text from Android's own store. Stars and lanes find it again by its number and time. */
@Serializable
data class KeptText(val number: String, val body: String, val at: Long, val sent: Boolean, val read: Boolean = true)

data class Change(
    val people: Int,
    val notes: Int,
    val reminders: Int,
    val scheduled: Int,
    val conflicts: List<String>,
    val texts: Int = 0,
    val pictures: Int = 0,
    /** Texts that only the SMS app may put back, and Chirl is not it. */
    val held: Int = 0,
)

data class Merged(val backup: Backup, val change: Change)

private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encode(b: Backup): String = json.encodeToString(b)

private fun <T> List<T>.checkIds(id: (T) -> String) {
    val seen = HashSet<String>()
    for (row in this) {
        val key = id(row)
        require(key.isNotBlank() && seen.add(key))
    }
}

fun decode(text: String): Backup {
    val b = json.decodeFromString<Backup>(text)
    require(b.version == 1)
    require(b.people.size + b.notes.size + b.reminders.size + b.scheduled.size <= 100_000)
    b.people.checkIds(Person::id)
    b.notes.checkIds(Note::id)
    b.reminders.checkIds(Reminder::id)
    b.scheduled.checkIds(SavedText::id)
    require(b.people.all { it.phone.isNotBlank() })
    // The pictures are read one after another, so their numbers must count up without a gap.
    require(b.pictures.flatMap { it.parts }.mapNotNull { it.file }.withIndex().all { (i, file) -> i == file })
    return b
}

private val defaults = Preferences()

private fun Backup.photosFor(people: List<Person>): Map<String, String> {
    val keys = people.mapNotNull { it.photo }.toSet()
    return photos.filterKeys { it in keys }
}

fun portable(b: Backup): Backup {
    val people = b.people.filter { it.lookupUri == null }
    return b.copy(
        people = people,
        photos = b.photosFor(people),
        preferences = b.preferences.copy(
            lines = defaults.lines,
            callLine = defaults.callLine,
            callLines = defaults.callLines,
            saveAccount = defaults.saveAccount,
            dismissed = defaults.dismissed,
            onboarded = defaults.onboarded,
            movedIn = defaults.movedIn,
        ),
    )
}

internal fun Preferences.combine(other: Preferences) =
    copy(
        favourites = other.favourites + favourites,
        preferred = other.preferred + preferred,
        speedDial = other.speedDial + speedDial,
        muted = muted + other.muted,
        pinned = pinned + other.pinned,
        shelved = other.shelved + shelved,
        lanes = other.lanes + lanes,
        offersFor = if (offersFor == 0) other.offersFor else offersFor,
        codesFor = if (codesFor == defaults.codesFor) other.codesFor else codesFor,
        blockedFor = if (blockedFor == 0) other.blockedFor else blockedFor,
        firstLane = if (firstLane == defaults.firstLane) other.firstLane else firstLane,
        signature = signature.ifEmpty { other.signature },
        trusted = trusted + other.trusted,
        stars = stars + other.stars,
        theme = if (theme == defaults.theme) other.theme else theme,
        wallpaper = wallpaper || other.wallpaper,
        black = black || other.black,
        reducedMotion = reducedMotion || other.reducedMotion,
        haptics = haptics && other.haptics,
        swipes = swipes && other.swipes,
        rowSwipes = rowSwipes || other.rowSwipes,
        suggestions = suggestions && other.suggestions,
        filterSpam = filterSpam || other.filterSpam,
        silenceUnknown = silenceUnknown || other.silenceUnknown,
        silencePrivate = silencePrivate || other.silencePrivate,
    )

private fun Person.sharesNumber(other: Person, same: (String, String) -> Boolean) =
    numbers.any { a -> other.numbers.any { b -> same(a, b) } }

fun merge(
    mine: Backup,
    theirs: Backup,
    now: Long,
    same: (String, String) -> Boolean,
    resolve: (String) -> String?,
): Merged {
    val conflicts = mutableListOf<String>()
    val local = mine.people.associateBy { it.id }
    val ids = mutableMapOf<String, String>()
    val people = theirs.people.filter { person ->
        val old = local[person.id]
        if (old != null) {
            if (old != person) conflicts += "${old.name}: kept the contact on this device"
            false
        } else {
            val owner = mine.people.firstOrNull { it.sharesNumber(person, same) }
            ids[person.id] = owner?.id ?: person.id
            owner == null
        }
    }

    fun target(id: String): String {
        if (id.isBlank() || id in local) return id
        return ids.getOrPut(id) { theirs.links[id]?.let(resolve) ?: id }
    }

    val names = (mine.people + people).associate { it.id to it.name }
    val oldNotes = mine.notes.associateBy { it.id }
    val notes = buildList {
        for (note in theirs.notes) {
            val old = oldNotes[note.id]
            if (old == note) continue
            val restored = note.copy(personId = target(note.personId))
            if (old == null) add(restored)
            else if (old != restored) {
                val label = names[old.personId]?.let { "Note about $it" } ?: "Note"
                conflicts += "$label: kept the note on this device"
            }
        }
    }

    val oldReminders = mine.reminders.associateBy { it.id }
    val reminders = buildList {
        for (reminder in theirs.reminders) {
            val old = oldReminders[reminder.id]
            if (old == reminder) continue
            val restored = reminder.copy(
                personId = target(reminder.personId),
                notified = reminder.notified || (reminder.pending && reminder.dueAt <= now),
            )
            if (old == null) add(restored)
            else if (old != restored) {
                conflicts += "${old.text}: kept the reminder on this device"
            }
        }
    }

    val saved = mine.scheduled.map { it.id }.toSet()
    val scheduled = theirs.scheduled.filterNot { it.id in saved }
    val here = mine.texts.mapTo(HashSet()) { Triple(it.number, it.at, it.body) }
    val texts = theirs.texts.filter { here.add(Triple(it.number, it.at, it.body)) }
    val known = mine.pictures.mapTo(HashSet()) { it.key }
    val pictures = theirs.pictures.filter { known.add(it.key) }
    val backup = mine.copy(
        people = mine.people + people,
        photos = theirs.photosFor(people) + mine.photos,
        notes = mine.notes + notes,
        reminders = mine.reminders + reminders,
        // A contact can have another id here. Their star and main number follow, as their notes do.
        preferences =
            mine.preferences.combine(
                theirs.preferences.copy(
                    favourites = theirs.preferences.favourites.mapKeys { target(it.key) },
                    preferred = theirs.preferences.preferred.mapKeys { target(it.key) },
                )
            ),
        links = theirs.links + mine.links,
        scheduled = mine.scheduled + scheduled,
        // Only the missing ones: the rest are already in Android's store.
        texts = texts,
        pictures = pictures,
    )
    val change = Change(people.size, notes.size, reminders.size, scheduled.size, conflicts, texts.size, pictures.size)
    return Merged(backup, change)
}
