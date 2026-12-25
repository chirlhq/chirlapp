package app.chirl.data

import app.chirl.Note
import kotlinx.serialization.json.Json

/* How the list of notes is read and changed. The store around it only encrypts and saves. */

private val json = Json { ignoreUnknownKeys = true }

/** Reads notes of this version and of every one before. */
internal fun readNotes(text: String): List<Note> = json.decodeFromString(text)

/** Puts new words in a note that is there, which keeps its person and its date, or adds it. */
internal fun List<Note>.written(note: Note): List<Note> =
    if (none { it.id == note.id }) this + note
    else map { if (it.id == note.id) it.copy(text = note.text, said = note.said) else it }

/** A note about nobody has no owner to move from, and must never be given to one. */
internal fun List<Note>.moved(from: String, to: String): List<Note> =
    if (from.isEmpty() || to.isEmpty()) this else map { if (it.personId == from) it.copy(personId = to) else it }

/** Without the notes about [person]. Notes about nobody stay. */
internal fun List<Note>.without(person: String): List<Note> =
    if (person.isEmpty()) this else filterNot { it.personId == person }
