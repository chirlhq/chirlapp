package app.chirl.phone

import app.chirl.look.*
import android.Manifest
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.provider.CallLog.Calls
import android.provider.Telephony.Sms
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.chirl.*
import app.chirl.smart.Arrived
import app.chirl.smart.Written
import app.chirl.smart.findCode
import app.chirl.smart.findWritten
import app.chirl.smart.isService
import app.chirl.smart.numberIn
import app.chirl.smart.scamSigns
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What happened with someone before this call. */
internal sealed interface Moment {
    val at: Long

    data class Text(val body: String, val mine: Boolean, override val at: Long) : Moment

    data class Talk(val words: String, val end: End, override val at: Long) : Moment

    data class Memo(val body: String, override val at: Long) : Moment
}

/** How a call went. [Tried] is one you made that nobody answered. */
internal enum class End { Missed, Tried, Other }

/**
 * The newest of each kind. [missed] counts the missed calls in a row up to now, and [known] is false
 * while the call history could not be read.
 */
internal data class Story(
    val talk: Moment.Talk? = null,
    val missed: Int = 0,
    val text: Moment.Text? = null,
    val note: Moment.Memo? = null,
    val known: Boolean = false,
    /** When this number sent a text that looks like a scam. */
    val scam: Long? = null,
    /** A text from someone else with this number in it. */
    val found: Written? = null,
)

internal fun story(events: List<Moment>, note: Moment.Memo?, known: Boolean = true): Story {
    val talks = events.filterIsInstance<Moment.Talk>().sortedByDescending { it.at }
    return Story(
        talks.firstOrNull(),
        talks.takeWhile { it.end == End.Missed }.size,
        events.filterIsInstance<Moment.Text>().maxByOrNull { it.at },
        note,
        known,
    )
}

/** Stands for a text with a code in it. Someone may be looking at the screen during a call. */
internal const val HIDDEN = "\u0000code"

internal fun talkWords(type: Int, seconds: Long): String =
    when {
        seconds >= 90 -> "You talked for ${(seconds + 30) / 60} minutes"
        seconds >= 60 -> "You talked for a minute"
        seconds > 0 -> "You talked for $seconds ${if (seconds == 1L) "second" else "seconds"}"
        type == Calls.OUTGOING_TYPE -> "You called, no answer"
        type == Calls.REJECTED_TYPE -> "You declined a call"
        type == Calls.BLOCKED_TYPE -> "Blocked call"
        else -> "Missed call"
    }

private val TITLES = setOf("dr", "mr", "mrs", "ms", "prof", "sir", "shri", "smt", "the")

/** "Riya" for Riya Shah. A title or an initial alone would not say who it is. */
internal fun shortName(name: String): String {
    val first = name.trim().substringBefore(' ')
    return if (first.length < 3 || '.' in first || first.lowercase() in TITLES || first.none(Char::isLetter))
        name.trim()
    else first
}

/** Reads only what belongs to one number, so a long history does not slow a ringing phone. */
internal suspend fun readStory(context: Context, number: String, person: Person?): Story =
    withContext(Dispatchers.IO) {
        fun may(permission: String) =
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        val events = mutableListOf<Moment>()
        var known = false
        var scam: Long? = null
        var found: Written? = null
        // Each part is optional. A call never waits for it or fails with it.
        fun part(read: () -> Unit) =
            try {
                read()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        if (may(Manifest.permission.READ_CALL_LOG))
            part {
                context.contentResolver
                    .query(
                        Calls.CONTENT_FILTER_URI.buildUpon().appendPath(number).build(),
                        arrayOf(Calls.NUMBER, Calls.DATE, Calls.TYPE, Calls.DURATION),
                        null,
                        null,
                        "date DESC",
                    )
                    ?.use {
                        known = true
                        var seen = 0
                        while (it.moveToNext() && seen < 20) {
                            if (!matchNumber(it.getString(0).orEmpty(), number)) continue
                            val seconds = it.getLong(3)
                            seen++
                            events +=
                                    Moment.Talk(
                                        talkWords(it.getInt(2), seconds),
                                        when {
                                            seconds > 0 -> End.Other
                                            it.getInt(2) == Calls.MISSED_TYPE -> End.Missed
                                            it.getInt(2) == Calls.OUTGOING_TYPE -> End.Tried
                                            else -> End.Other
                                        },
                                        it.getLong(1),
                                    )
                        }
                    }
            }
        if (may(Manifest.permission.READ_SMS))
            part {
                context.contentResolver
                    .query(
                        Sms.CONTENT_URI,
                        arrayOf(Sms.ADDRESS, Sms.DATE, Sms.TYPE, Sms.BODY),
                        "PHONE_NUMBERS_EQUAL(address, ?) AND type IN (1,2)",
                        arrayOf(number),
                        "date DESC",
                    )
                    ?.use {
                        var seen = 0
                        while (it.moveToNext() && seen < 6) {
                            if (!matchNumber(it.getString(0).orEmpty(), number)) continue
                            val body = it.getString(3)?.trim().orEmpty()
                            if (body.isEmpty()) continue
                            val mine = it.getInt(2) == Sms.MESSAGE_TYPE_SENT
                            seen++
                            if (!mine && person == null && scam == null && scamSigns(number, body).isNotEmpty()) scam = it.getLong(1)
                            events +=
                                Moment.Text(
                                    if (!mine && findCode(body) != null) HIDDEN else body,
                                    mine,
                                    it.getLong(1),
                                )
                        }
                    }
            }
        if (person == null && may(Manifest.permission.READ_SMS))
            try {
                found = findWritten(number, textsWith(context, number), System.currentTimeMillis())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The other facts are enough.
            }
        val note =
            if (person == null) null
            else
                try {
                    (deviceRepositories(context).notes.load() as? Content.Ready)
                        ?.value
                        ?.filter { it.personId == person.id }
                        ?.maxByOrNull { it.timestamp }
                        ?.let { Moment.Memo(it.text, it.timestamp) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
        story(events, note, known).copy(scam = scam, found = found)
    }

private const val LOOK_BACK = 90 * 86_400_000L

/** Texts of the last months that may hold this number. The rules then look closely at each. */
private suspend fun textsWith(context: Context, number: String): List<Arrived> {
    // People write numbers in groups, but hardly ever split the last four digits.
    val tail = number.filter(Char::isDigit).takeLast(4)
    if (tail.length < 4) return emptyList()
    val texts =
        context.contentResolver
            .query(
                Sms.Inbox.CONTENT_URI,
                arrayOf(Sms.ADDRESS, Sms.BODY, Sms.DATE),
                "date>? AND body LIKE ?",
                arrayOf((System.currentTimeMillis() - LOOK_BACK).toString(), "%$tail%"),
                "date DESC",
            )
            ?.use {
                buildList {
                    while (it.moveToNext() && size < 60) {
                        val sender = it.getString(0).orEmpty()
                        // Their own text says nothing about who they are.
                        if (!matchNumber(sender, number)) add(Arrived(sender, null, it.getString(1).orEmpty(), it.getLong(2)))
                    }
                }
            }
            .orEmpty()
    // Names are looked up only for the few texts that really have the number.
    return texts.filter { numberIn(it.body, number) != null }.take(5).map { text ->
        if (isService(text.sender)) text else text.copy(name = deviceRepositories(context).contacts.find(text.sender)?.name)
    }
}

/** Whether the phone is open. Private history stays away until then. */
@Composable
internal fun rememberUnlocked(): Boolean {
    val context = LocalContext.current
    val guard = remember { context.getSystemService(KeyguardManager::class.java) }
    var open by remember { mutableStateOf(!guard.isDeviceLocked && !guard.isKeyguardLocked) }
    DisposableEffect(Unit) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    open =
                        intent.action == Intent.ACTION_USER_PRESENT ||
                            (!guard.isDeviceLocked && !guard.isKeyguardLocked)
                }
            }
        val filter =
            IntentFilter(Intent.ACTION_USER_PRESENT).apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return open
}

/** Words not saved yet. One id until they are, so saving again changes the same note. */
internal class NoteDraft {
    var text by mutableStateOf("")
    private var id = UUID.randomUUID().toString()

    fun note(person: String): Note? =
        text.trim().takeIf { it.isNotEmpty() }?.let { Note(id, person, it, System.currentTimeMillis()) }

    fun saved() {
        text = ""
        id = UUID.randomUUID().toString()
    }
}

/** Writes the note while the call goes on. It never covers the call for good: Save or a swipe ends it. */
@Composable
internal fun NoteSheet(person: Person, draft: NoteDraft, close: () -> Unit, saved: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    ChirlSheet(
        "Note about ${shortName(person.name)}",
        close,
        if (failed) "Couldn’t save. Try again." else "Only you see this. The call keeps going.",
        end = {
            SpringButton(
                {
                    busy = true
                    scope.launch {
                        try {
                            draft.note(person.id)?.let { deviceRepositories(context).notes.put(it) }
                            draft.saved()
                            saved()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            busy = false
                        }
                    }
                },
                Modifier.heightIn(min = 48.dp),
                enabled = draft.text.isNotBlank() && !busy,
            ) {
                Text("Save")
            }
        },
    ) {
        BasicTextField(
            draft.text,
            { draft.text = it },
            Modifier.fillMaxWidth().heightIn(min = 96.dp).focusRequester(focus).semantics { contentDescription = "Note" },
            enabled = !busy,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            maxLines = 6,
        )
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
