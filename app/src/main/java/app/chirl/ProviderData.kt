package app.chirl

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog.Calls
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Telephony.Sms
import android.telephony.PhoneNumberUtils
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Use complete international numbers where the network provides a country.
// Service addresses and short codes remain distinct from telephone numbers.
private class Region(val country: String) {
    // Formatting is slow and a history repeats the same few numbers thousands of times.
    val keys = java.util.concurrent.ConcurrentHashMap<String, String>()
}

// Replaced as a whole, so work on another thread never saves a key under the wrong country.
@Volatile private var region = Region(Locale.getDefault().country)

fun initRegion(context: Context) {
    val phone = context.getSystemService(TelephonyManager::class.java)
    val saved = context.getSharedPreferences("chirl.region", Context.MODE_PRIVATE)
    // The SIM's own country comes first. People save numbers the way they write them at home, so
    // travelling must not change who a number belongs to. Without any signal the last one stays.
    val seen =
        phone?.simCountryIso.orEmpty().ifBlank { phone?.networkCountryIso.orEmpty() }.uppercase(Locale.ROOT)
    val next = seen.ifBlank { saved.getString("country", null).orEmpty() }
    if (next.isBlank() || next == region.country && seen.isBlank()) return
    if (saved.getString("country", null) != next) saved.edit().putString("country", next).apply()
    if (next != region.country) region = Region(next)
}

fun addressKey(raw: String): String {
    val now = region
    return now.keys.getOrPut(raw) { normalize(raw, now.country) }
}

private fun normalize(raw: String, country: String): String {
    val value = raw.trim()
    if (value.any { it.isLetter() } || value.contains('#') || value.contains('*')) return value
    val normalized = PhoneNumberUtils.normalizeNumber(value)
    if (normalized.length < 7 || country.isBlank()) return normalized
    return PhoneNumberUtils.formatNumberToE164(normalized, country) ?: normalized
}

fun matchNumber(a: String, b: String): Boolean {
    val key = addressKey(a)
    return key.isNotEmpty() && key == addressKey(b)
}

internal fun deviceId(lookup: String) =
    "device-" + java.util.UUID.nameUUIDFromBytes(lookup.toByteArray())

/** Finds the contacts with one number, without reading all of them. */
fun findDevicePeople(context: Context, number: String): List<Person> {
    val plain = number.none { it.isLetter() || it == '#' || it == '*' }
    val lookup = ContactsContract.PhoneLookup.CONTENT_FILTER_URI
    val (id, uri) =
        if (plain)
            ContactsContract.PhoneLookup.CONTACT_ID to
                lookup.buildUpon().appendPath(number).build()
        else Phone.CONTACT_ID to Phone.CONTENT_URI
    // The other columns have the same names in both sources.
    val digits = if (plain) ContactsContract.PhoneLookup.NUMBER else Phone.NUMBER
    val columns =
        arrayOf(id, Phone.LOOKUP_KEY, Phone.DISPLAY_NAME, digits, Phone.STARRED, Phone.PHOTO_URI)
    val cursor =
        context.contentResolver.query(
            uri,
            columns,
            if (plain) null else "${Phone.NUMBER}=?",
            if (plain) null else arrayOf(number),
            null,
        ) ?: error("Contacts unavailable")
    return cursor
        .use {
            buildList {
                while (it.moveToNext()) {
                    val key = it.getString(1) ?: continue
                    val saved = it.getString(3)?.trim().orEmpty()
                    // Android also returns numbers that are only similar.
                    if (!matchNumber(saved, number)) continue
                    val personId = deviceId(key)
                    add(
                        Person(
                            personId,
                            it.getString(2) ?: saved,
                            saved,
                            hue = personId.hashCode().mod(5),
                            lookupUri =
                                ContactsContract.Contacts.getLookupUri(it.getLong(0), key)
                                    .toString(),
                            starred = it.getInt(4) == 1,
                            photo = it.getString(5),
                        )
                    )
                }
            }
        }
        .distinctBy { it.id }
}

fun loadDevicePeople(context: Context): List<Person> {
    val result = linkedMapOf<String, Person>()
    val columns =
        arrayOf(
            Phone.CONTACT_ID,
            Phone.LOOKUP_KEY,
            Phone.DISPLAY_NAME,
            Phone.NUMBER,
            Phone.STARRED,
            Phone.IS_SUPER_PRIMARY,
            Phone.PHOTO_URI,
        )
    val cursor =
        context.contentResolver.query(Phone.CONTENT_URI, columns, null, null, null)
            ?: error("Contacts unavailable")
    cursor.use {
        while (it.moveToNext()) {
            val number = it.getString(3)?.trim()?.takeIf(String::isNotBlank) ?: continue
            val lookup = it.getString(1) ?: continue
            val id = deviceId(lookup)
            val prev = result[id]
            if (prev == null) {
                val uri = ContactsContract.Contacts.getLookupUri(it.getLong(0), lookup)
                result[id] =
                    Person(
                        id,
                        it.getString(2) ?: number,
                        number,
                        hue = id.hashCode().mod(5),
                        lookupUri = uri.toString(),
                        starred = it.getInt(4) == 1,
                        photo = it.getString(6),
                    )
            } else if (prev.numbers.none { n -> matchNumber(n, number) }) {
                result[id] =
                    if (it.getInt(5) == 1) prev.copy(phone = number, otherNumbers = prev.numbers)
                    else prev.copy(otherNumbers = prev.otherNumbers + number)
            }
        }
    }
    addExtras(context, result)
    return result.values.toList()
}

/** Email, company and birthday, which Android keeps in rows of their own. */
private fun addExtras(context: Context, people: MutableMap<String, Person>) {
    val data = ContactsContract.Data.CONTENT_URI
    val type = ContactsContract.Data.MIMETYPE
    val email = ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE
    val company = ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE
    val event = ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE
    context.contentResolver
        .query(
            data,
            arrayOf(ContactsContract.Data.LOOKUP_KEY, type, "data1", "data2"),
            "$type IN (?,?,?)",
            arrayOf(email, company, event),
            null,
        )
        ?.use {
            while (it.moveToNext()) {
                val id = deviceId(it.getString(0) ?: continue)
                val person = people[id] ?: continue
                val value = it.getString(2)?.trim().orEmpty()
                people[id] =
                    when (it.getString(1)) {
                        email -> person.copy(email = person.email.ifEmpty { value })
                        company -> person.copy(company = person.company.ifEmpty { value })
                        else ->
                            if (it.getInt(3) == ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY)
                                person.copy(birthday = value)
                            else person
                    }
            }
        }
}

val Person.numbers
    get() = listOf(phone) + otherNumbers
val AppState.contacts
    get() = (people as? Content.Ready)?.value.orEmpty()

/**
 * Sorts and groups the whole history. Call this off the main thread, because screens are rebuilt
 * from [AppState.events] and [AppState.feed] each time the user goes back. What is read from the texts is the
 * slow part, so it is taken from [old] when that has the same texts.
 */
fun AppState.withActivity(old: AppState? = null): AppState {
    val events =
        newestFirst((calls as? Content.Ready)?.value.orEmpty(), (messages as? Content.Ready)?.value.orEmpty())
    val zone = ZoneId.systemDefault()
    val feed =
        events
            // Activity is about people. Banks, shops and their codes live in Messages.
            .filterNot { it.personId.isEmpty() && app.chirl.smart.isService(it.number) }
            .distinctBy { it.personId.ifEmpty { it.number.ifEmpty { it.id } } }
            .groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
            .toList()
    if (old != null && old.messages === messages) return withLists(old).copy(events = events, feed = feed)
    // Each list is already newest first. Photo messages are sorted in when they are read.
    val texts = (messages as? Content.Ready)?.value.orEmpty()
    val conversations = app.chirl.sms.conversations(texts)
    val names = app.chirl.smart.senderNames(texts)
    val payments = app.chirl.smart.ledger(texts, zone, names)
    val now = System.currentTimeMillis()
    return copy(
        events = events,
        feed = feed,
        conversations = conversations,
        payments = payments,
        lanes =
            conversations.associate { c ->
                c.address to
                    // A group is always people.
                    if (c.latest.members.isNotEmpty()) app.chirl.smart.Lane.Personal
                    else app.chirl.smart.threadLane(c.latest.number, c.messages, saved = c.latest.personId.isNotEmpty())
            },
        parcels = app.chirl.smart.parcels(texts, now, zone),
        journeys = app.chirl.smart.trips(texts, now, zone),
        offers = app.chirl.smart.offers(texts, now, zone),
        dues = app.chirl.smart.cardDues(payments, Instant.ofEpochMilli(now).atZone(zone).toLocalDate()),
        codes = texts.filter { it.code != null },
        names = names,
    )
}

/** Joins two lists that are each newest first, without sorting them again. */
internal fun newestFirst(a: List<Interaction>, b: List<Interaction>): List<Interaction> {
    val out = ArrayList<Interaction>(a.size + b.size)
    var i = 0
    var j = 0
    while (i < a.size && j < b.size) out += if (a[i].timestamp >= b[j].timestamp) a[i++] else b[j++]
    while (i < a.size) out += a[i++]
    while (j < b.size) out += b[j++]
    return out
}

/** Takes the lists [withActivity] built in [from]. */
fun AppState.withLists(from: AppState) =
    copy(
        events = from.events,
        feed = from.feed,
        conversations = from.conversations,
        payments = from.payments,
        lanes = from.lanes,
        parcels = from.parcels,
        journeys = from.journeys,
        offers = from.offers,
        dues = from.dues,
        codes = from.codes,
        names = from.names,
    )

fun Person.preferred(prefs: Preferences?) =
    prefs?.preferred?.get(id)?.takeIf { it in numbers } ?: phone

fun Person.favorite(prefs: Preferences?) = prefs?.favourites?.get(id) ?: starred

fun Person.matches(q: String) =
    name.contains(q, true) ||
        company.contains(q, true) ||
        email.contains(q, true) ||
        numbers.any {
            it.contains(q, true) ||
                (q.any(Char::isDigit) &&
                    q.none(Char::isLetter) &&
                    it.filter(Char::isDigit).contains(q.filter(Char::isDigit)))
        }

fun bindPeople(
    events: Content<List<Interaction>>,
    people: List<Person>,
): Content<List<Interaction>> {
    if (events !is Content.Ready) return events
    val byAddress = ownersOf(people)
    return events.value
        .map { e ->
            val address = addressKey(e.number)
            e.copy(
                personId = byAddress[address]?.id.orEmpty(),
                address = address,
            )
        }
        .content()
}

/** Making one is slow, and a long history asks for the same one thousands of times. */
private val formats = java.util.concurrent.ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()

fun localTime(epoch: Long, pattern: String = "HH:mm"): String {
    val locale = Locale.getDefault(Locale.Category.FORMAT)
    return Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).format(formats.getOrPut(pattern to locale) { DateTimeFormatter.ofPattern(pattern, locale) })
}

/** A text never changes, so the code in it is found once. Kept for the newest few thousand texts. */
private val codes = android.util.LruCache<String, Any>(4000)
private val noCode = Any()

private fun codeOf(id: Long, date: Long, body: String): app.chirl.smart.Code? {
    val key = "$id:$date"
    codes.get(key)?.let { return it as? app.chirl.smart.Code }
    val found = app.chirl.smart.findCode(body)
    codes.put(key, found ?: noCode)
    return found
}

/** How many texts [history] reads, photo messages aside. */
suspend fun textCount(context: Context): Int? =
    withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver
                .query(Sms.CONTENT_URI, arrayOf(Sms._ID), "type<>" + Sms.MESSAGE_TYPE_DRAFT, null, null)
                ?.use { it.count }
        }.getOrNull()
    }

/** With [only], reads just those texts. With [newest], stops after that many rows. Both leave out photo messages. */
suspend fun history(context: Context, access: Access, only: Set<Long>? = null, newest: Int? = null): Content<List<Interaction>> =
    withContext(Dispatchers.IO) {
        if (context.grants()[access] != Grant.Ready) return@withContext Content.Denied(access)
        val calls = access == Access.Phone
        val columns =
            if (calls)
                arrayOf(
                    Calls._ID,
                    Calls.NUMBER,
                    Calls.DATE,
                    Calls.TYPE,
                    Calls.DURATION,
                    Calls.NUMBER_PRESENTATION,
                    Calls.FEATURES,
                    Calls.IS_READ,
                    Calls.PHONE_ACCOUNT_COMPONENT_NAME,
                    Calls.PHONE_ACCOUNT_ID,
                )
            else
                arrayOf(
                    Sms._ID,
                    Sms.ADDRESS,
                    Sms.DATE,
                    Sms.TYPE,
                    Sms.BODY,
                    Sms.READ,
                    Sms.STATUS,
                    Sms.ERROR_CODE,
                    Sms.SUBSCRIPTION_ID,
                    Sms.THREAD_ID,
                    Sms.DATE_SENT,
                )
        val uri = if (calls) Calls.CONTENT_URI else Sms.CONTENT_URI
        val list = mutableListOf<Interaction>()
        val cursor =
            context.contentResolver.query(
                uri,
                columns,
                // Connect keeps its own drafts.
                if (calls) null
                else "type<>" + Sms.MESSAGE_TYPE_DRAFT + (only?.let { " AND _id IN (" + it.joinToString(",") + ")" } ?: ""),
                null,
                "date DESC, _id DESC",
            )
                ?: return@withContext Content.Retry
        cursor.use {
            while ((newest == null || list.size < newest) && it.moveToNext()) {
                val type = it.getInt(3)
                val date = it.getLong(2)
                val number =
                    if (calls && it.getInt(5) != Calls.PRESENTATION_ALLOWED) ""
                    else it.getString(1).orEmpty()
                val label =
                    if (calls)
                        when (type) {
                            Calls.INCOMING_TYPE -> "Incoming call"
                            Calls.MISSED_TYPE -> "Missed call"
                            Calls.REJECTED_TYPE -> "Declined call"
                            Calls.BLOCKED_TYPE -> "Blocked call"
                            Calls.OUTGOING_TYPE -> "Outgoing call"
                            else -> "Call"
                        }.let { kind ->
                            if (it.getInt(6) and Calls.FEATURES_VIDEO == 0) kind
                            else kind.replace("call", "video call").replace("Call", "Video call")
                        }
                    else it.getString(4).orEmpty()
                val code =
                    if (calls || type != Sms.MESSAGE_TYPE_INBOX) null
                    else codeOf(it.getLong(0), date, label)
                val duration = if (calls) it.getLong(4) else 0
                list +=
                    Interaction(
                        (if (calls) "call-" else "sms-") + it.getLong(0),
                        "",
                        label + (if (duration > 0) ", ${duration/60}m ${duration%60}s" else ""),
                        localTime(date),
                        number,
                        date,
                        incoming = type == 1,
                        missed = calls && type == Calls.MISSED_TYPE,
                        unread =
                            if (calls) type == Calls.MISSED_TYPE && it.getInt(7) == 0
                            else type == Sms.MESSAGE_TYPE_INBOX && it.getInt(5) == 0,
                        via =
                            if (calls) it.getString(8).orEmpty() + "/" + it.getString(9).orEmpty()
                            else "",
                        delivered =
                            !calls &&
                                type == Sms.MESSAGE_TYPE_SENT &&
                                it.getInt(6) == Sms.STATUS_COMPLETE,
                        undelivered =
                            !calls && type == Sms.MESSAGE_TYPE_SENT && it.getInt(6) == Sms.STATUS_FAILED,
                        unconfirmed =
                            !calls && it.getInt(7) == app.chirl.sms.UNCONFIRMED,
                        line = if (calls) null else it.getInt(8).takeIf { id -> id >= 0 },
                        thread = if (calls) 0 else it.getLong(9),
                        code = code,
                        codeExpiry =
                            code?.let { c ->
                                app.chirl.sms.codeExpiry(c, it.getLong(10), date)
                            },
                        failed = !calls && type == Sms.MESSAGE_TYPE_FAILED,
                        pending =
                            !calls &&
                                type in listOf(Sms.MESSAGE_TYPE_OUTBOX, Sms.MESSAGE_TYPE_QUEUED),
                    )
            }
        }
        if (only != null) return@withContext Content.Ready(list)
        if (!calls && newest == null) {
            list += app.chirl.sms.photoMessages(context)
            list.sortByDescending { it.timestamp }
        }
        list.content()
    }
