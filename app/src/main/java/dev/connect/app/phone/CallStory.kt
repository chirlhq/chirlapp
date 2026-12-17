package dev.connect.app.phone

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMissed
import androidx.compose.material.icons.outlined.*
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.connect.app.*
import dev.connect.app.smart.findCode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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

    data class Talk(val words: String, val missed: Boolean, override val at: Long) : Moment

    data class Memo(val body: String, override val at: Long) : Moment
}

/** [spoke] is when you last talked, or 0. */
internal data class Story(val moments: List<Moment> = emptyList(), val spoke: Long = 0)

/** Oldest first, with the newest note last, because it is what you wanted to remember. */
internal fun story(events: List<Moment>, note: Moment.Memo?, spoke: Long, most: Int = 6) =
    Story(folded(events.sortedByDescending { it.at }).take(most).reversed() + listOfNotNull(note), spoke)

/** Several missed calls in a row become one line, with the time of the newest. */
private fun folded(newest: List<Moment>): List<Moment> {
    val result = mutableListOf<Moment>()
    var run = 0
    for (moment in newest) {
        val last = result.lastOrNull()
        val again = moment is Moment.Talk && moment.missed && last is Moment.Talk && last.missed
        run = if (again) run + 1 else 1
        if (again) result[result.lastIndex] = last.copy(words = "$run missed calls")
        else result += moment
    }
    return result
}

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
                        var seen = 0
                        while (it.moveToNext() && (seen < 20 || spoke == 0L)) {
                            if (!matchNumber(it.getString(0).orEmpty(), number)) continue
                            val seconds = it.getLong(3)
                            if (seconds > 0 && spoke == 0L) spoke = it.getLong(1)
                            if (seen++ < 20)
                                events +=
                                    Moment.Talk(
                                        talkWords(it.getInt(2), seconds),
                                        seconds == 0L && it.getInt(2) == Calls.MISSED_TYPE,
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
                                    // Someone may be looking at the screen during a call.
                                    if (!mine && findCode(body) != null) "Code" else body,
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
        story(events, note, spoke)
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

@Composable
internal fun StoryList(story: Story, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val lines =
        remember(story) {
            val zone = ZoneId.systemDefault()
            fun date(m: Moment) = Instant.ofEpochMilli(m.at).atZone(zone).toLocalDate()
            buildList<Pair<LocalDate?, Moment>> {
                story.moments.forEachIndexed { i, m ->
                    val before = story.moments.getOrNull(i - 1)
                    val fresh = m !is Moment.Memo && (before == null || date(before) != date(m))
                    add((if (fresh) date(m) else null) to m)
                }
            }
        }
    // The newest line stays next to the call, and older ones scroll away above it.
    LazyColumn(
        modifier,
        reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        items(lines.reversed()) { (date, moment) ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (date != null)
                    Text(
                        day(date),
                        Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                when (moment) {
                    is Moment.Text ->
                        Text(
                            moment.body,
                            Modifier.align(if (moment.mine) Alignment.End else Alignment.Start)
                                .widthIn(max = 280.dp)
                                .background(
                                    if (moment.mine) colors.secondaryContainer else colors.raised,
                                    if (moment.mine) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
                                    else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp),
                                )
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            color = if (moment.mine) colors.onSecondaryContainer else colors.onSurface,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    is Moment.Talk ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val tint = if (moment.missed) colors.error else colors.onSurfaceVariant
                            Icon(
                                if (moment.missed) Icons.AutoMirrored.Outlined.CallMissed
                                else Icons.Outlined.Phone,
                                null,
                                Modifier.size(20.dp),
                                tint,
                            )
                            Text(moment.words, color = if (moment.missed) colors.error else colors.onSurface)
                        }
                    is Moment.Memo -> {
                        val light = colors.background.luminance() > .5f
                        val ink = if (light) Color(0xFF3B2E05) else Color(0xFFFFE9A8)
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (light) Color(0xFFFFF0C2) else Color(0xFF3F3614))
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Outlined.Edit, "Your note", Modifier.size(20.dp), ink)
                            Text(moment.body, color = ink, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** Opens a sheet, so the keyboard never covers or moves End call while it is closed. */
@Composable
internal fun CallNote(person: Person, saved: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var writing by remember { mutableStateOf(false) }
    Surface(
        { writing = true },
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = colors.raised,
        contentColor = colors.onSurfaceVariant,
    ) {
        Row(
            Modifier.heightIn(min = 54.dp).padding(horizontal = 20.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Edit, null, Modifier.size(22.dp))
            Text("Write a note while you talk", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (writing) NoteSheet(person, { writing = false }) { writing = false; saved() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteSheet(person: Person, close: () -> Unit, saved: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true)) {
        Column(
            Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                text,
                { text = it },
                Modifier.fillMaxWidth().focusRequester(focus),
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
                            deviceRepositories(context)
                                .notes
                                .put(
                                    Note(
                                        UUID.randomUUID().toString(),
                                        person.id,
                                        text.trim(),
                                        System.currentTimeMillis(),
                                    )
                                )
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
                enabled = text.isNotBlank() && !busy,
            ) {
                Text("Save note")
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
