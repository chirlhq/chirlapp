package app.chirl.model

import app.chirl.AppState
import app.chirl.ContactsRepository
import app.chirl.Note
import app.chirl.NotesRepository
import app.chirl.Person
import app.chirl.Preferences
import app.chirl.SettingsRepository
import app.chirl.contacts
import app.chirl.matchNumber
import app.chirl.numbers
import app.chirl.safeLoad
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
    /** Reports a failure that has no form to show it in. */
    private val fail: (String) -> Unit = {},
) {
    private val lock = settingsLock

    /** Saves wait for each other instead of being dropped. */
    private val saves = Mutex()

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

    /** A change made before the settings have loaded waits for them instead of being lost. */
    suspend fun change(transform: (Preferences) -> Preferences) =
        lock.withLock {
            try {
                // What is stored, not what this window shows: another one may have changed it.
                val prefs = transform(settings.preferences())
                settings.update(prefs)
                state.update { it.copy(prefs = prefs) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                fail("Couldn’t save this change. Try again.")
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
    private suspend fun saving(failure: String, work: suspend () -> Unit): Boolean = saves.withLock {
        state.update { it.copy(saving = true, error = null) }
        try {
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

    suspend fun add(
        person: Person,
        photo: ByteArray? = null,
        target: ContactTarget = ContactTarget.Chirl,
    ): Person? {
        var created: Person? = null
        val ok =
            saving("Couldn’t save this contact. Try again.") {
                val owner =
                    state.value.contacts.firstOrNull {
                        it.id != person.id &&
                            it.numbers.any { n -> person.numbers.any { same(n, it) } }
                    }
                if (owner != null) throw Refused("${owner.name} already has this number.")
                created = contacts.add(person, photo, target)
                // The next screen looks this person up, so they must be in the list first.
                reloadPeople()
            }
        return if (ok) created else null
    }

    suspend fun addAll(
        people: List<Person>,
        photos: Map<String, ByteArray>,
        target: ContactTarget = ContactTarget.Chirl,
    ): List<Person>? {
        var created: List<Person>? = null
        val ok =
            saving("Couldn’t save these contacts. Try again.") {
                created = contacts.addAll(people, photos, target)
                reloadPeople()
            }
        return if (ok) created else null
    }

    /**
     * Moves a Chirl-only contact to a synced or device account, carrying over notes, reminders,
     * favourites and preferred number, then removes the local duplicate.
     */
    suspend fun moveToTarget(
        person: Person,
        photo: ByteArray?,
        target: ContactTarget,
        moveReminders: suspend (String, String) -> Unit,
    ): Person? {
        require(person.lookupUri == null && target !is ContactTarget.Chirl)
        var moved: Person? = null
        val ok =
            saving("Couldn’t move this contact. Nothing was lost.") {
                val created = contacts.add(person, photo, target)
                move(person.id, created.id, moveReminders)
                contacts.delete(person)
                moved = created
                reloadPeople()
            }
        return if (ok) moved else null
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

/** Settings are read, changed and written as a whole, so everyone who does that waits here. */
internal val settingsLock = Mutex()
