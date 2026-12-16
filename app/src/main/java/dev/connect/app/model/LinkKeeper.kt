package dev.connect.app.model

import android.content.Context
import dev.connect.app.Access
import dev.connect.app.AppState
import dev.connect.app.Content
import dev.connect.app.Grant
import dev.connect.app.contacts
import dev.connect.app.data.DeviceContacts
import dev.connect.app.data.PrivateStore
import dev.connect.app.deviceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Remembers who notes, reminders and choices belong to, so they follow a merged contact. */
internal class LinkKeeper(context: Context, private val device: DeviceContacts) {
    private val store = PrivateStore(context)
    private var known: Map<String, String>? = null

    /** Where each contact with a note, reminder or star was in Android's list. */
    fun all(): Map<String, String> =
        known ?: store.read(KEY)?.let { Json.decodeFromString<Map<String, String>>(it) }.orEmpty()

    fun add(more: Map<String, String>) {
        val both = more + all()
        store.write(KEY, Json.encodeToString(both))
        known = both
    }

    /** The current id of a contact that a backup knew by this address. */
    fun find(address: String): String? =
        runCatching { device.follow(address)?.let(::deviceId) }.getOrNull()

    /** The people to move, from the old id to the new one. */
    suspend fun settle(state: AppState): Map<String, String> =
        withContext(Dispatchers.IO) {
            val people = state.contacts
            val prefs = state.prefs
            // Without access every device contact looks deleted.
            if (
                state.grants[Access.Contacts] != Grant.Ready ||
                    people.isEmpty() ||
                    prefs == null ||
                    state.notes == Content.Loading ||
                    state.reminders == Content.Loading
            )
                return@withContext emptyMap()
            val used =
                (state.notes as? Content.Ready)?.value.orEmpty().map { it.personId } +
                    (state.reminders as? Content.Ready)?.value.orEmpty().map { it.personId } +
                    prefs.favourites.keys +
                    prefs.preferred.keys
            val before =
                known
                    ?: store.read(KEY)?.let { Json.decodeFromString<Map<String, String>>(it) }
                        .orEmpty()
            val ids = people.map { it.id }.toSet()
            val result =
                moved(before, used.filter(String::isNotEmpty).toSet(), ids) {
                    device.follow(it)?.let(::deviceId)
                }
            val inUse = used.toSet() + result.values
            val after =
                before.filterKeys { it in inUse && it !in result } +
                    people.filter { it.id in inUse && it.lookupUri != null }
                        .associate { it.id to it.lookupUri!! }
            if (after != before) store.write(KEY, Json.encodeToString(after))
            known = after
            result
        }

    private companion object {
        const val KEY = "links.v1"
    }
}
