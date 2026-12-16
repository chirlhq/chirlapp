package dev.connect.app.model

import dev.connect.app.AppState
import dev.connect.app.ContactsRepository
import dev.connect.app.Note
import dev.connect.app.NotesRepository
import dev.connect.app.Person
import dev.connect.app.Preferences
import dev.connect.app.SettingsRepository
import dev.connect.app.contacts
import dev.connect.app.matchNumber
import dev.connect.app.numbers
import dev.connect.app.safeLoad
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the person saves in Connect itself: choices, notes and contacts. */
internal class Profile(
    private val state: MutableStateFlow<AppState>,
    private val settings: SettingsRepository,
    private val notes: NotesRepository,
    private val contacts: ContactsRepository,
    private val reloadPeople: suspend () -> Unit,
    private val same: (String, String) -> Boolean = ::matchNumber,
) {
    private val lock = Mutex()

    /** Returns false while the encrypted settings cannot be opened. */
    suspend fun open(): Boolean =
        lock.withLock {
            if (state.value.prefs != null) return true
            try {
                val prefs = settings.preferences()
                state.update { it.copy(prefs = prefs, error = null) }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.update {
                    it.copy(error = "Couldn’t open encrypted settings. Unlock your device and retry.")
                }
                false
            }
        }

    suspend fun change(transform: (Preferences) -> Preferences) =
        lock.withLock {
            val prefs = transform(state.value.prefs ?: return@withLock)
            try {
                settings.update(prefs)
                state.update { it.copy(prefs = prefs, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.update { it.copy(error = "Couldn’t save settings. Try again.") }
            }
        }

    /** Runs [work], which may change the saved settings, and then shows them. */
    suspend fun replace(work: suspend () -> Unit) =
        lock.withLock {
            work()
            val prefs = settings.preferences()
            state.update { it.copy(prefs = prefs) }
        }

    suspend fun loadNotes() {
        val loaded = safeLoad(notes)
        state.update { it.copy(notes = loaded) }
    }

    /** Runs one save at a time. Returns true when it worked. */
    private suspend fun saving(failure: String, work: suspend () -> Unit): Boolean {
        if (state.value.saving) return false
        state.update { it.copy(saving = true, error = null) }
        return try {
            work()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Refused) {
            state.update { it.copy(error = e.reason) }
            false
        } catch (_: Exception) {
            state.update { it.copy(error = failure) }
            false
        } finally {
            state.update { it.copy(saving = false) }
        }
    }

    private class Refused(val reason: String) : Exception()

    suspend fun saveNote(note: Note, delete: Boolean): Boolean =
        saving("Couldn’t update this note.") {
            if (delete) notes.delete(note.id) else notes.put(note)
            loadNotes()
        }

    suspend fun add(person: Person, photo: ByteArray? = null): Boolean =
        saving("Couldn’t save this contact. Try again.") {
            val owner =
                state.value.contacts.firstOrNull {
                    it.id != person.id &&
                        it.numbers.any { n -> person.numbers.any { same(n, it) } }
                }
            if (owner != null) throw Refused("${owner.name} already has this number.")
            contacts.add(person, photo)
            // The next screen looks this person up, so they must be in the list first.
            reloadPeople()
        }

    suspend fun addAll(people: List<Person>, photos: Map<String, ByteArray>): Boolean =
        saving("Couldn’t save these contacts. Try again.") {
            contacts.addAll(people, photos)
            reloadPeople()
        }

    /** Deletes the contact with its private notes. Calls, texts and reminders stay. */
    suspend fun remove(person: Person): Boolean =
        saving("Couldn’t delete this contact.") {
            contacts.delete(person)
            notes.deleteOf(person.id)
            loadNotes()
            reloadPeople()
        }

    /**
     * Makes one contact of two. [joinDevice] does the part in the device's contacts, when [keep]
     * is one of those.
     */
    suspend fun merge(
        keep: Person,
        gone: Person,
        moveReminders: suspend (String, String) -> Unit,
        joinDevice: suspend () -> Unit,
    ): Boolean =
        saving("Couldn’t merge these contacts. Nothing was lost.") {
            when {
                keep.lookupUri == null -> {
                    require(gone.lookupUri == null)
                    contacts.replace(joined(keep, gone, same), gone)
                }
                else -> joinDevice()
            }
            // Two device contacts get a new identity, which the app follows on its own.
            if (gone.lookupUri == null) {
                move(gone.id, keep.id, moveReminders)
                if (keep.lookupUri != null) contacts.delete(gone)
            }
            reloadPeople()
        }

    suspend fun move(from: String, to: String, moveReminders: suspend (String, String) -> Unit) {
        notes.move(from, to)
        moveReminders(from, to)
        change { it.moved(from, to) }
        loadNotes()
    }
}
