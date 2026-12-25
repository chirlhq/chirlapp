package app.chirl.phone

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Telephony.Sms
import android.telecom.Call
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.chirl.addressKey
import app.chirl.matchNumber
import app.chirl.model.AppGraph
import app.chirl.smart.replyWords
import app.chirl.sms.OpenChat
import app.chirl.sms.SmsGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext

/** "Who's this?" sent to someone who is ringing, and what came back. */
internal data class Ask(val sent: Sent, val at: Long, val reply: String? = null)

/** Plain letters only, so the question stays one short text on every network. */
internal const val QUESTION = "Who's this?"

/** Belongs to one call each and ends with it. The texts themselves stay in Messages. */
internal object Asks {
    val of = mutableStateMapOf<Call, Ask>()

    /** Only ever from the person's own tap. */
    fun send(context: Context, call: Call, number: String, sim: Int) {
        if (of[call].let { it != null && it.sent != Sent.Failed }) return
        // A moment earlier, because the reply may carry the time of the network.
        of[call] = Ask(Sent.Going, System.currentTimeMillis() - 2_000)
        val app = context.applicationContext
        AppGraph.of(app).background {
            val end = sendNow(app, number, QUESTION, sim)
            withContext(Dispatchers.Main) { of[call]?.let { of[call] = it.copy(sent = end) } }
        }
    }
}

/** Sends one text now and waits to hear what became of it. */
internal suspend fun sendNow(app: Context, number: String, words: String, sim: Int): Sent =
    try {
        val gateway = SmsGateway(app)
        when (gateway.post(number, words, sim)?.let { gateway.settled(it) ?: return Sent.Unsure }) {
            true -> Sent.Yes
            else -> Sent.Failed
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Sent.Failed
    }

/** Texts from this number since the question, oldest first. */
private suspend fun answers(context: Context, number: String, since: Long): List<String> =
    withContext(Dispatchers.IO) {
        try {
            context.contentResolver
                .query(
                    Sms.Inbox.CONTENT_URI,
                    arrayOf(Sms.ADDRESS, Sms.BODY),
                    "PHONE_NUMBERS_EQUAL(address, ?) AND date>=?",
                    arrayOf(number, since.toString()),
                    "date ASC",
                )
                ?.use {
                    buildList { while (it.moveToNext()) if (matchNumber(it.getString(0).orEmpty(), number)) add(it.getString(1).orEmpty()) }
                }
                .orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Without access to texts there is only the question.
            emptyList()
        }
    }

/** Waits for their answer while the call rings, and keeps it with the call. */
@Composable
internal fun WatchReply(call: Call, number: String, unlocked: Boolean) {
    val asked = Asks.of[call]?.at ?: return
    val context = LocalContext.current.applicationContext
    LaunchedEffect(call, asked) {
        val changes = Channel<Unit>(Channel.CONFLATED)
        val watch =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(self: Boolean) {
                    changes.trySend(Unit)
                }
            }
        context.contentResolver.registerContentObserver(Sms.CONTENT_URI, true, watch)
        try {
            changes.trySend(Unit)
            for (change in changes) {
                val reply = replyWords(answers(context, number, asked)) ?: continue
                Asks.of[call]?.let { Asks.of[call] = it.copy(reply = reply) }
            }
        } finally {
            context.contentResolver.unregisterContentObserver(watch)
        }
    }
    // This page shows the answer, so an alert must not lay it over itself. A locked page hides the
    // words, and there the alert is the way to know that something came.
    LifecycleResumeEffect(call, unlocked) {
        val key = addressKey(number)
        if (unlocked) OpenChat.address = key
        onPauseOrDispose { if (unlocked && OpenChat.address == key) OpenChat.address = null }
    }
}
