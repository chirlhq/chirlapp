package app.chirl.sms

import android.content.Context
import android.provider.Telephony.Sms
import app.chirl.Interaction
import app.chirl.addressKey
import app.chirl.data.PrivateStore
import app.chirl.smart.Lane
import app.chirl.smart.laneOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Moves old offers to Trash, once a day at most, when the person chose a number of days. Only
 * senders with letters count, so no text from a person is ever touched. Trash can restore them.
 */
class OfferCleanup(context: Context) {
    private val context = context.applicationContext
    private val store = PrivateStore(this.context)

    /** Returns how many texts moved to Trash. */
    suspend fun run(now: Long = System.currentTimeMillis()): Int =
        withContext(Dispatchers.IO) {
            if (!isSmsApp(context)) return@withContext 0
            val prefs = app.chirl.phone.CallSettings.of(context)
            val days = prefs.offersFor
            if (days <= 0) return@withContext 0
            val last = store.read(KEY)?.toLongOrNull() ?: 0
            if (now - last < DAY) return@withContext 0
            val cutoff = now - days * DAY
            val going =
                context.contentResolver
                    .query(
                        Sms.Inbox.CONTENT_URI,
                        arrayOf(Sms._ID, Sms.ADDRESS, Sms.BODY, Sms.DATE),
                        "date < ? AND address GLOB '*[A-Za-z]*'",
                        arrayOf(cutoff.toString()),
                        null,
                    )
                    ?.use {
                        buildList {
                            while (it.moveToNext()) {
                                val number = it.getString(1).orEmpty()
                                val body = it.getString(2).orEmpty()
                                val chosen = prefs.lanes[addressKey(number)]
                                val lane = chosen ?: laneOf(number, body, saved = false).name
                                if (lane == Lane.Offers.name)
                                    add(
                                        Interaction(
                                            "sms-" + it.getLong(0),
                                            "",
                                            body,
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
            val moved = if (going.isEmpty()) 0 else Trash(context).move(going).moved
            store.write(KEY, now.toString())
            moved
        }

    private companion object {
        const val KEY = "offers.cleaned.v1"
        const val DAY = 24 * 3_600_000L
    }
}
