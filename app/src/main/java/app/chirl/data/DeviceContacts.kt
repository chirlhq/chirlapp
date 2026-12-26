package app.chirl.data

import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import androidx.core.net.toUri
import app.chirl.Person
import app.chirl.addressKey
import app.chirl.cardBirthday
import app.chirl.deviceId
import app.chirl.matchNumber
import app.chirl.model.AccountOptions
import app.chirl.model.ContactTarget
import app.chirl.model.friendlyAccountType
import app.chirl.model.parseWhatsAppJid
import app.chirl.model.rankSyncedAccounts
import app.chirl.numbers

/** What a contact's page shows beyond the list. Read only while that page is open. */
internal data class Extra(
    /** "Mobile", "Work" and so on, by normalized number. */
    val labels: Map<String, String> = emptyMap(),
    val address: String = "",
    val ringtone: String? = null,
    /** Where the contact is saved, such as an account name. Empty for this device. */
    val account: String = "",
    /** Normalized numbers of this contact confirmed on WhatsApp via Android's Contacts Provider. */
    val whatsapp: Set<String> = emptySet(),
)

private const val WHATSAPP_PROFILE = "vnd.android.cursor.item/vnd.com.whatsapp.profile"
private const val WHATSAPP_BUSINESS_PROFILE = "vnd.android.cursor.item/vnd.com.whatsapp.w4b.profile"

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
        val whatsapp = buildSet {
            resolver
                .query(
                    Data.CONTENT_URI,
                    arrayOf(Data.DATA1),
                    "${Data.CONTACT_ID}=? AND ${Data.MIMETYPE} IN (?, ?)",
                    arrayOf("$id", WHATSAPP_PROFILE, WHATSAPP_BUSINESS_PROFILE),
                    null,
                )
                ?.use {
                    while (it.moveToNext()) {
                        parseWhatsAppJid(it.getString(0))?.let { number ->
                            val key = addressKey(number)
                            if (key.isNotEmpty()) add(key)
                        }
                    }
                }
        }
        return Extra(labels, address.orEmpty(), ringtone, account.orEmpty(), whatsapp)
    }

    /**
     * Discovers writable synced accounts on this phone (such as Google, Samsung, Outlook, DAVx5)
     * plus Android 16+'s system default account for new contacts. Excludes read-only chat accounts.
     */
    fun accounts(): AccountOptions {
        val writableTypes =
            runCatching {
                    ContentResolver.getSyncAdapterTypes()
                        .filter { it.authority == ContactsContract.AUTHORITY && it.supportsUploading() }
                        .mapTo(HashSet()) { it.accountType }
                }
                .getOrDefault(emptySet())
        val labels = buildMap {
            try {
                val pm = context.packageManager
                AccountManager.get(context).authenticatorTypes.forEach { auth ->
                    if (auth.type in writableTypes && auth.labelId != 0) {
                        val text =
                            runCatching { pm.getText(auth.packageName, auth.labelId, null)?.toString() }
                                .getOrNull()
                                ?.takeIf(String::isNotBlank)
                        if (text != null) put(auth.type, text)
                    }
                }
            } catch (_: Exception) {
                // Fall back to built-in provider labels when authenticator metadata is unavailable.
            }
        }
        val counts = LinkedHashMap<Pair<String, String>, Int>()
        try {
            resolver
                .query(
                    RawContacts.CONTENT_URI,
                    arrayOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
                    "${RawContacts.DELETED}=0 AND ${RawContacts.ACCOUNT_TYPE} IS NOT NULL AND ${RawContacts.ACCOUNT_NAME} IS NOT NULL",
                    null,
                    null,
                )
                ?.use {
                    while (it.moveToNext()) {
                        val type = it.getString(0).orEmpty()
                        val name = it.getString(1).orEmpty()
                        if (type in writableTypes && name.isNotBlank()) {
                            val key = type to name
                            counts[key] = (counts[key] ?: 0) + 1
                        }
                    }
                }
        } catch (_: Exception) {
            // Read permission may be denied; fall back to empty list.
        }
        // Catch synced accounts that have not stored any contacts on this phone yet.
        try {
            resolver
                .query(
                    ContactsContract.Settings.CONTENT_URI,
                    arrayOf(ContactsContract.Settings.ACCOUNT_TYPE, ContactsContract.Settings.ACCOUNT_NAME),
                    "${ContactsContract.Settings.ACCOUNT_TYPE} IS NOT NULL AND ${ContactsContract.Settings.ACCOUNT_NAME} IS NOT NULL",
                    null,
                    null,
                )
                ?.use {
                    while (it.moveToNext()) {
                        val type = it.getString(0).orEmpty()
                        val name = it.getString(1).orEmpty()
                        if (type in writableTypes && name.isNotBlank()) {
                            counts.putIfAbsent(type to name, 0)
                        }
                    }
                }
        } catch (_: Exception) {
            // Ignore when Settings table is unreadable.
        }
        var systemDefault: ContactTarget? = null
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                val chosen = RawContacts.DefaultAccount.getDefaultAccountForNewContacts(resolver)
                when (chosen.state) {
                    RawContacts.DefaultAccount.DefaultAccountAndState.DEFAULT_ACCOUNT_STATE_CLOUD -> {
                        val account = chosen.account
                        if (account != null && account.name.isNotBlank() && account.type.isNotBlank()) {
                            val label = labels[account.type].orEmpty().ifBlank { friendlyAccountType(account.type) }
                            systemDefault = ContactTarget.Synced(account.name, account.type, label)
                            counts.putIfAbsent(account.type to account.name, 0)
                        }
                    }
                    RawContacts.DefaultAccount.DefaultAccountAndState.DEFAULT_ACCOUNT_STATE_LOCAL ->
                        systemDefault = ContactTarget.Device
                    RawContacts.DefaultAccount.DefaultAccountAndState.DEFAULT_ACCOUNT_STATE_SIM,
                    RawContacts.DefaultAccount.DefaultAccountAndState.DEFAULT_ACCOUNT_STATE_NOT_SET -> Unit
                }
            } catch (_: Exception) {
                // Ignore if Contacts Provider cannot report a default account.
            }
        }
        return AccountOptions(systemDefault = systemDefault, synced = rankSyncedAccounts(counts, labels))
    }

    /**
     * Inserts [person] into Android's Contacts Provider in a single atomic batch under [target]
     * (either a synced account or local device storage) and returns the saved [Person] with its
     * canonical device id and lookup URI.
     */
    fun create(person: Person, photo: ByteArray?, target: ContactTarget): Person {
        require(target !is ContactTarget.Chirl)
        val accountName = (target as? ContactTarget.Synced)?.name
        val accountType = (target as? ContactTarget.Synced)?.type
        val ops = ArrayList<ContentProviderOperation>()
        ops +=
            ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_TYPE, accountType)
                .withValue(RawContacts.ACCOUNT_NAME, accountName)
                .build()
        if (person.name.isNotBlank()) {
            ops +=
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.DISPLAY_NAME, person.name)
                    .build()
        }
        if (person.phone.isNotBlank()) {
            ops +=
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                    .withValue(Phone.NUMBER, person.phone)
                    .withValue(Phone.TYPE, Phone.TYPE_MOBILE)
                    .withValue(Data.IS_PRIMARY, 1)
                    .withValue(Data.IS_SUPER_PRIMARY, 1)
                    .build()
        }
        person.otherNumbers.filter(String::isNotBlank).forEach { number ->
            ops +=
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                    .withValue(Phone.NUMBER, number)
                    .withValue(Phone.TYPE, Phone.TYPE_OTHER)
                    .build()
        }
        if (person.email.isNotBlank()) {
            ops +=
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                    .withValue(Email.ADDRESS, person.email)
                    .withValue(Email.TYPE, Email.TYPE_OTHER)
                    .build()
        }
        if (person.company.isNotBlank()) {
            ops +=
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Organization.CONTENT_ITEM_TYPE)
                    .withValue(Organization.COMPANY, person.company)
                    .withValue(Organization.TYPE, Organization.TYPE_WORK)
                    .build()
        }
        if (person.birthday.isNotBlank()) {
            ops +=
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE)
                    .withValue(Event.START_DATE, cardBirthday(person.birthday))
                    .withValue(Event.TYPE, Event.TYPE_BIRTHDAY)
                    .build()
        }
        if (photo != null) {
            ops +=
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
                    .withValue(Photo.PHOTO, photo)
                    .withValue(Data.IS_PRIMARY, 1)
                    .withValue(Data.IS_SUPER_PRIMARY, 1)
                    .build()
        }
        val results = resolver.applyBatch(ContactsContract.AUTHORITY, ops)
        val rawUri = requireNotNull(results.firstOrNull()?.uri) { "Raw contact was not inserted" }
        val lookupUri =
            requireNotNull(RawContacts.getContactLookupUri(resolver, rawUri)) {
                "Contact lookup URI unavailable"
            }
        val resolved =
            resolver
                .query(
                    lookupUri,
                    arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.PHOTO_URI),
                    null,
                    null,
                    null,
                )
                ?.use {
                    if (it.moveToFirst()) {
                        val contactId = it.getLong(0)
                        val key = it.getString(1) ?: return@use null
                        val photoUri = it.getString(2)
                        val canonical = Contacts.getLookupUri(contactId, key).toString()
                        Triple(deviceId(key), canonical, photoUri)
                    } else null
                } ?: error("Saved contact could not be read back")
        return person.copy(
            id = resolved.first,
            hue = resolved.first.hashCode().mod(5),
            lookupUri = resolved.second,
            photo = resolved.third,
        )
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
