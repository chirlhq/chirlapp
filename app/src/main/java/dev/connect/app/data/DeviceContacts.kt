package dev.connect.app.data

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import androidx.core.net.toUri
import dev.connect.app.Person
import dev.connect.app.addressKey
import dev.connect.app.matchNumber
import dev.connect.app.numbers

/** What a contact's page shows beyond the list. Read only while that page is open. */
internal data class Extra(
    /** "Mobile", "Work" and so on, by normalized number. */
    val labels: Map<String, String> = emptyMap(),
    val address: String = "",
    val ringtone: String? = null,
    /** Where the contact is saved, such as an account name. Empty for this device. */
    val account: String = "",
)

/** Changes to the contacts that all apps share. Every call can fail without write access. */
internal class DeviceContacts(private val context: Context) {
    private val resolver = context.contentResolver

    private fun contactId(person: Person): Long? =
        person.lookupUri?.let { uri ->
            // Android follows a contact here after it was edited or merged.
            resolver.query(uri.toUri(), arrayOf(Contacts._ID), null, null, null)?.use {
                if (it.moveToFirst()) it.getLong(0) else null
            }
        }

    fun extra(person: Person): Extra {
        val id = contactId(person) ?: return Extra()
        val labels = mutableMapOf<String, String>()
        resolver
            .query(
                Phone.CONTENT_URI,
                arrayOf(Phone.NUMBER, Phone.TYPE, Phone.LABEL),
                Phone.CONTACT_ID + "=?",
                arrayOf("$id"),
                null,
            )
            ?.use {
                while (it.moveToNext()) {
                    // Android calls a type without a name "Custom", which says nothing.
                    if (it.getInt(1) == Phone.TYPE_CUSTOM && it.getString(2).isNullOrBlank()) continue
                    labels[addressKey(it.getString(0).orEmpty())] =
                        Phone.getTypeLabel(context.resources, it.getInt(1), it.getString(2))
                            .toString()
                }
            }
        val address =
            resolver
                .query(
                    StructuredPostal.CONTENT_URI,
                    arrayOf(StructuredPostal.FORMATTED_ADDRESS),
                    StructuredPostal.CONTACT_ID + "=?",
                    arrayOf("$id"),
                    null,
                )
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        val ringtone =
            resolver
                .query(
                    Contacts.CONTENT_URI,
                    arrayOf(Contacts.CUSTOM_RINGTONE),
                    Contacts._ID + "=?",
                    arrayOf("$id"),
                    null,
                )
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        val account =
            resolver
                .query(
                    RawContacts.CONTENT_URI,
                    arrayOf(RawContacts.ACCOUNT_NAME),
                    RawContacts.CONTACT_ID + "=? AND deleted=0",
                    arrayOf("$id"),
                    null,
                )
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return Extra(labels, address.orEmpty(), ringtone, account.orEmpty())
    }

    fun delete(person: Person) {
        check(resolver.delete(requireNotNull(person.lookupUri).toUri(), null, null) > 0)
    }

    /** Android rings with it for every call from this person. Null is the phone's own ringtone. */
    fun setRingtone(person: Person, sound: Uri?) {
        val values = ContentValues().apply { put(Contacts.CUSTOM_RINGTONE, sound?.toString()) }
        check(
            resolver.update(
                Contacts.CONTENT_URI,
                values,
                Contacts._ID + "=?",
                arrayOf("${requireNotNull(contactId(person))}"),
            ) > 0
        )
    }

    private data class Raw(val id: Long, val account: String?)

    private fun raws(contact: Long): List<Raw> =
        resolver
            .query(
                RawContacts.CONTENT_URI,
                arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE),
                RawContacts.CONTACT_ID + "=? AND deleted=0",
                arrayOf("$contact"),
                null,
            )
            ?.use { buildList { while (it.moveToNext()) add(Raw(it.getLong(0), it.getString(1))) } }
            .orEmpty()

    /** Shows two device contacts as one. Both stay in their accounts. */
    fun join(a: Person, b: Person) {
        val first = raws(requireNotNull(contactId(a)))
        val second = raws(requireNotNull(contactId(b)))
        require(first.isNotEmpty() && second.isNotEmpty())
        val steps = ArrayList<ContentProviderOperation>()
        for (x in first) for (y in second)
            steps +=
                ContentProviderOperation.newUpdate(AggregationExceptions.CONTENT_URI)
                    .withValue(AggregationExceptions.TYPE, AggregationExceptions.TYPE_KEEP_TOGETHER)
                    .withValue(AggregationExceptions.RAW_CONTACT_ID1, x.id)
                    .withValue(AggregationExceptions.RAW_CONTACT_ID2, y.id)
                    .build()
        resolver.applyBatch(ContactsContract.AUTHORITY, steps)
    }

    /** Adds the numbers that [person] does not have yet. */
    fun addNumbers(person: Person, numbers: List<String>) {
        val missing = numbers.filter { n -> person.numbers.none { matchNumber(it, n) } }
        if (missing.isEmpty()) return
        val all = raws(requireNotNull(contactId(person)))
        // Entries that chat apps add cannot be edited.
        val raw =
            all.find { it.account == null || it.account.startsWith("com.google") } ?: all.first()
        resolver.applyBatch(
            ContactsContract.AUTHORITY,
            ArrayList(
                missing.map {
                    ContentProviderOperation.newInsert(Data.CONTENT_URI)
                        .withValue(Data.RAW_CONTACT_ID, raw.id)
                        .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                        .withValue(Phone.NUMBER, it)
                        .withValue(Phone.TYPE, Phone.TYPE_OTHER)
                        .build()
                }
            ),
        )
    }

    /** The current lookup address of a contact that was edited or merged. Null when it is gone. */
    fun follow(lookup: String): String? =
        runCatching {
                resolver
                    .query(
                        lookup.toUri(),
                        arrayOf(Contacts._ID, Contacts.LOOKUP_KEY),
                        null,
                        null,
                        null,
                    )
                    ?.use { if (it.moveToFirst()) it.getString(1) else null }
            }
            .getOrNull()
}
