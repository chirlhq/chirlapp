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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.chirl.*
import app.chirl.smart.findCode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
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
 * The newest of each kind. [missed] counts the missed calls in a row up to now, [spoke] is when you
 * last talked, or 0, and [known] is false while the call history could not be read.
 */
internal data class Story(
    val talk: Moment.Talk? = null,
    val missed: Int = 0,
    val text: Moment.Text? = null,
    val note: Moment.Memo? = null,
    val spoke: Long = 0,
    val known: Boolean = false,
)

internal fun story(events: List<Moment>, note: Moment.Memo?, spoke: Long, known: Boolean = true): Story {
    val talks = events.filterIsInstance<Moment.Talk>().sortedByDescending { it.at }
    return Story(
        talks.firstOrNull(),
        talks.takeWhile { it.end == End.Missed }.size,
        events.filterIsInstance<Moment.Text>().maxByOrNull { it.at },
        note,
        spoke,
        known,
    )
}

internal enum class Mark { Missed, Call, Text, Note, Hidden, Warn }

/** One line about why this call may be happening. */
internal data class Reason(val mark: Mark, val title: String, val detail: String)

private const val RECENT = 24 * 60 * 60 * 1000L

/** The likely reason first. Fixed rules only, so it never says more than the history does. */
internal fun reasons(story: Story, incoming: Boolean, saved: Boolean, now: Long, zone: ZoneId): List<Reason> {
    fun time(at: Long) = Instant.ofEpochMilli(at).atZone(zone)
    fun clock(at: Long) = time(at).format(DateTimeFormatter.ofPattern("HH:mm"))
    fun days(at: Long) = ChronoUnit.DAYS.between(time(at).toLocalDate(), time(now).toLocalDate())
    fun date(at: Long) =
        when (days(at)) {
            0L -> "today"
            1L -> "yesterday"
            in 2L..6L -> time(at).format(DateTimeFormatter.ofPattern("EEEE"))
            else -> time(at).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
        }
    fun full(at: Long) = date(at) + ", " + clock(at)
    fun spot(at: Long) = if (days(at) == 0L) "at " + clock(at) else full(at)
    return buildList {
        val talk = story.talk
        val recent = talk != null && now - talk.at in 0..RECENT
        when {
            talk == null ->
                if (incoming && !saved && story.known)
                    add(Reason(Mark.Call, "New number", "Not in your contacts, no earlier calls"))
            incoming && recent && talk.end == End.Missed ->
                add(
                    Reason(
                        Mark.Missed,
                        "Trying again",
                        if (story.missed > 1) "You missed ${story.missed} calls, the last ${spot(talk.at)}"
                        else "You missed them ${spot(talk.at)}",
                    )
                )
            incoming && recent && talk.end == End.Tried ->
                add(Reason(Mark.Call, "Calling you back", "You tried them ${spot(talk.at)}"))
            else ->
                add(
                    Reason(
                        if (talk.end == End.Missed) Mark.Missed else Mark.Call,
                        if (story.missed > 1) "${story.missed} missed calls" else talk.words,
                        // For a talk the day is enough. For a call that failed, the time matters too.
                        (if (talk.end == End.Other) date(talk.at) else full(talk.at)).replaceFirstChar(Char::uppercase),
                    )
                )
        }
        // Your own note is what you wanted to remember, so it comes before the last text.
        story.note?.let { add(Reason(Mark.Note, it.body, "Your note, " + date(it.at))) }
        story.text?.let {
            add(
                Reason(
                    Mark.Text,
                    if (it.body == HIDDEN) "A code" else "“${it.body}”",
                    (if (it.mine) "You texted " else "Texted ") + full(it.at),
                )
            )
        }
    }
}

/** Stands for a text with a code in it. Someone may be looking at the screen during a call. */
private const val HIDDEN = "\u0000code"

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

internal fun spokeWords(at: Long, today: LocalDate, zone: ZoneId): String? {
    if (at <= 0) return null
    val date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(date, today)
    return when {
        days <= 0 -> "Last spoke today"
        days == 1L -> "Last spoke yesterday"
        days < 60 -> "Last spoke $days days ago"
        days < 730 -> "Last spoke ${days / 30} months ago"
        else -> "Last spoke ${days / 365} years ago"
    }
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
        var spoke = 0L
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
                        while (it.moveToNext() && (seen < 20 || spoke == 0L)) {
                            if (!matchNumber(it.getString(0).orEmpty(), number)) continue
                            val seconds = it.getLong(3)
                            if (seconds > 0 && spoke == 0L) spoke = it.getLong(1)
                            if (seen++ < 20)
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
                            events +=
                                Moment.Text(
                                    if (!mine && findCode(body) != null) HIDDEN else body,
                                    mine,
                                    it.getLong(1),
                                )
                        }
                    }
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
        story(events, note, spoke, known)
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

/** Why they may be calling, large enough to read at arm's length. */
@Composable
internal fun Reasons(list: List<Reason>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val light = colors.background.luminance() > .5f
    Column(modifier.clip(RoundedCornerShape(26.dp)), Arrangement.spacedBy(3.dp)) {
        list.forEach { reason ->
            val missed = reason.mark == Mark.Missed || reason.mark == Mark.Warn
            val ink =
                when {
                    !missed -> colors.onSurface
                    light -> CoralInk
                    else -> Color(0xFFFFD0C8)
                }
            Row(
                Modifier.fillMaxWidth()
                    .background(
                        when {
                            !missed -> colors.raised
                            light -> CoralPale
                            else -> Color(0xFF5C332E)
                        },
                        RoundedCornerShape(8.dp),
                    )
                    .semantics(mergeDescendants = true) {}
                    .padding(horizontal = 20.dp, vertical = 15.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                Icon(
                    when (reason.mark) {
                        Mark.Missed -> Glyph.Missed
                        Mark.Call -> Glyph.Phone
                        Mark.Text -> Glyph.Message
                        Mark.Note -> Glyph.Note
                        Mark.Hidden -> Glyph.Lock
                        Mark.Warn -> Glyph.Warn
                    },
                    null,
                    Modifier.size(26.dp),
                    ink,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        reason.title,
                        color = ink,
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        reason.detail,
                        color = if (missed) ink else colors.onSurfaceVariant,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                    )
                }
            }
        }
    }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteSheet(person: Person, draft: NoteDraft, close: () -> Unit, saved: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true)) {
        Column(
            Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                draft.text,
                { draft.text = it },
                Modifier.fillMaxWidth().focusRequester(focus),
                enabled = !busy,
                label = { Text("Private note about ${shortName(person.name)}") },
                isError = failed,
                supportingText = if (failed) ({ Text("Couldn’t save. Try again.") }) else null,
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(20.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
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
                Modifier.fillMaxWidth().heightIn(min = 54.dp),
                enabled = draft.text.isNotBlank() && !busy,
            ) {
                Text("Save note")
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
