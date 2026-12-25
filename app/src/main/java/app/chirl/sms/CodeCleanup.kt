package app.chirl.sms

import app.chirl.chat.starKey
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.chirl.Access
import app.chirl.Content
import app.chirl.Grant
import app.chirl.Interaction
import app.chirl.addressKey
import app.chirl.data.PrivateStore
import app.chirl.deviceRepositories
import app.chirl.grants
import app.chirl.initRegion
import app.chirl.matchNumber
import app.chirl.numbers
import app.chirl.smart.findCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val CODE_LIFE = 24 * 3_600_000L
internal const val CLEAN_CODES = "app.chirl.CLEAN_CODES"

/** A code that arrived while this feature existed. The code itself is never stored here. */
@Serializable
internal data class ArrivedCode(val row: Long, val date: Long, val number: String)

/**
 * Moves codes to Trash after a day. Only texts recorded on arrival are touched, so older ones stay,
 * and so does one that the person restores, because it gets a new row.
 */
class CodeCleanup(context: Context) {
    private val context = context.applicationContext
    private val store = PrivateStore(this.context)

    private fun read(): List<ArrivedCode> =
        store.read(KEY)?.let { json.decodeFromString<List<ArrivedCode>>(it) }.orEmpty()

    /** How long the person lets a code stay. Null keeps codes. */
    private fun life(): Long? = app.chirl.phone.CallSettings.of(context).codesFor.takeIf { it > 0 }?.let { it * CODE_LIFE }

    private fun save(list: List<ArrivedCode>) {
        store.write(KEY, json.encodeToString(list))
        arm(list)
    }

    suspend fun arrived(row: Long, date: Long, number: String) =
        withContext(Dispatchers.IO) {
            lock.withLock { save(read() + ArrivedCode(row, date, number)) }
        }

    /** Safe to repeat. Returns how many texts moved to Trash. */
    suspend fun run(now: Long = System.currentTimeMillis()): Int =
        withContext(Dispatchers.IO) {
            if (!isSmsApp(context)) return@withContext 0
            val life = life() ?: return@withContext 0
            initRegion(context)
            lock.withLock {
                val all = read()
                val due = all.filter { now - it.date >= life }
                if (due.isEmpty()) {
                    arm(all)
                    return@withLock 0
                }
                val people =
                    when (val loaded = deviceRepositories(context).contacts.load()) {
                        is Content.Ready -> loaded.value
                        Content.Empty -> emptyList()
                        else -> return@withLock 0
                    }
                val stars = app.chirl.phone.CallSettings.orNull(context)?.stars ?: return@withLock 0
                // Without contacts access, a text from a person cannot be told from a service.
                val known = context.grants()[Access.Contacts] == Grant.Ready
                val (ready, unsure) = due.partition { known || it.number.any(Char::isLetter) }
                val going =
                    ready.filterNot { code ->
                        starKey(addressKey(code.number), code.date) in stars ||
                            people.any { p -> p.numbers.any { matchNumber(it, code.number) } }
                    }
                val moved = Trash(context).move(going.mapNotNull(::event)).moved
                // An unsure one is tried again later. Contacts may be allowed by then.
                save(all - ready.toSet())
                if (unsure.isNotEmpty()) arm(all - due.toSet())
                moved
            }
        }

    private fun event(code: ArrivedCode): Interaction? =
        codeEvent(context, code.row, code.date, code.number)

    private fun arm(list: List<ArrivedCode>) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val check =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, SmsStatusReceiver::class.java).setAction(CLEAN_CODES),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val now = System.currentTimeMillis()
        val next = life().let { life -> if (life == null) emptyList() else list.map { it.date + life } }.filter { it > now }.minOrNull()
        // A few minutes late is fine, so Android may choose a good moment.
        if (next == null) alarms.cancel(check) else alarms.set(AlarmManager.RTC_WAKEUP, next, check)
    }

    private companion object {
        const val KEY = "codes.v1"
        val json = Json { ignoreUnknownKeys = true }
        val lock = Mutex()
    }
}

/** The stored text, if it is still the same one and still reads as a code. */
internal fun codeEvent(context: Context, row: Long, date: Long, number: String): Interaction? =
    context.contentResolver
        .query(
            android.provider.Telephony.Sms.CONTENT_URI,
            arrayOf("body"),
            "_id=? AND date=?",
            arrayOf(row.toString(), date.toString()),
            null,
        )
        ?.use { if (it.moveToFirst()) it.getString(0).orEmpty() else null }
        ?.takeIf { findCode(it) != null }
        ?.let {
            Interaction(
                "sms-$row",
                "",
                it,
                "",
                number,
                date,
                incoming = true,
                address = addressKey(number),
            )
        }
