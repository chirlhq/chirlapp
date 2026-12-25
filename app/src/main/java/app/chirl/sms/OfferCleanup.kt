package app.chirl.sms

import app.chirl.chat.starKey
import android.content.Context
import android.provider.Telephony.Sms
import app.chirl.Interaction
import app.chirl.addressKey
import app.chirl.matchNumber
import app.chirl.phone.BlockList
import app.chirl.data.PrivateStore
import app.chirl.smart.Lane
import app.chirl.smart.laneOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Moves old offers, and old texts from blocked numbers, to Trash, once a day at most, when the
 * person chose a number of days. Offers come only from senders with letters, so no text from a
 * person is ever read as one. A starred text always stays. Trash can restore the others.
 */
class OfferCleanup(context: Context) {
    private val context = context.applicationContext
    private val store = PrivateStore(this.context)

    /** Returns how many texts moved to Trash. */
    suspend fun run(now: Long = System.currentTimeMillis()): Int =
        withContext(Dispatchers.IO) {
            if (!isSmsApp(context)) return@withContext 0
            val prefs = app.chirl.phone.CallSettings.of(context)
            if (prefs.offersFor <= 0 && prefs.blockedFor <= 0) return@withContext 0
            val last = store.read(KEY)?.toLongOrNull() ?: 0
            if (now - last < DAY) return@withContext 0
            val going = ArrayList<Interaction>()
            if (prefs.offersFor > 0)
                going +=
                    old(now - prefs.offersFor * DAY, "address GLOB '*[A-Za-z]*'").filter {
                        (prefs.lanes[it.address] ?: laneOf(it.number, it.label, saved = false).name) == Lane.Offers.name
                    }
            if (prefs.blockedFor > 0) {
                val blocked = BlockList(context).load().orEmpty()
                if (blocked.isNotEmpty())
                    going += old(now - prefs.blockedFor * DAY, "1").filter { text -> blocked.any { matchNumber(it, text.number) } }
            }
            going.removeAll { starKey(it.address, it.timestamp) in prefs.stars }
            // A shop saved as a contact counts as a person. Unread contacts mean nothing is moved.
            if (going.isNotEmpty() && prefs.offersFor > 0) {
                val contacts = app.chirl.deviceRepositories(context).contacts
                val known = going.map { it.number }.distinct().filterTo(HashSet()) { contacts.find(it) != null }
                going.removeAll { it.number in known && it.number.any(Char::isLetter) }
            }
            val moved = if (going.isEmpty()) 0 else Trash(context).move(going.distinctBy { it.id }).moved
            store.write(KEY, now.toString())
            moved
        }

    /** Received texts from before [cutoff] whose address passes [rule]. */
    private fun old(cutoff: Long, rule: String): List<Interaction> =
        context.contentResolver
            .query(
                Sms.Inbox.CONTENT_URI,
                arrayOf(Sms._ID, Sms.ADDRESS, Sms.BODY, Sms.DATE),
                "date < ? AND $rule",
                arrayOf(cutoff.toString()),
                null,
            )
            ?.use {
                buildList {
                    while (it.moveToNext()) {
                        val number = it.getString(1).orEmpty()
                        add(
                            Interaction(
                                "sms-" + it.getLong(0),
                                "",
                                it.getString(2).orEmpty(),
                                "",
                                number,
                                it.getLong(3),
                                incoming = true,
                                address = addressKey(number),
                            )
                        )
                    }
                }
            }
            .orEmpty()

    private companion object {
        const val KEY = "offers.cleaned.v1"
        const val DAY = 24 * 3_600_000L
    }
}
