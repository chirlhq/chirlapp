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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMissed
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
internal fun story(events: List<Moment>, note: Moment.Memo?, spoke: Long, most: Int = 3) =
    Story(latest(folded(events.sortedByDescending { it.at }), most).reversed() + listOfNotNull(note), spoke)

/** The newest few. Many short calls must not push out the last thing that was written. */
private fun latest(newest: List<Moment>, most: Int): List<Moment> {
    val shown = newest.take(most)
    if (shown.any { it is Moment.Text }) return shown
    val text = newest.firstOrNull { it is Moment.Text } ?: return shown
    return shown.dropLast(1) + text
}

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
    val words = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 24.sp)
    @Composable
    fun When(at: Long, modifier: Modifier = Modifier) =
        Text(
            day(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()) + ", " + localTime(at),
            modifier,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    // The newest line stays next to the call, and older ones scroll away above it.
    val list = rememberLazyListState()
    LazyColumn(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // Lines that continue above fade out, so none looks cut in half.
                if (list.canScrollForward)
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color.Black,
                            endY = minOf(56.dp.toPx(), size.height / 3),
                        ),
                        blendMode = BlendMode.DstIn,
                    )
            },
        state = list,
        reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.Bottom),
        contentPadding = PaddingValues(top = 16.dp, bottom = 18.dp),
    ) {
        items(story.moments.reversed()) { moment ->
            when (moment) {
                is Moment.Text ->
                    Column(
                        Modifier.fillMaxWidth(),
                        Arrangement.spacedBy(6.dp),
                        if (moment.mine) Alignment.End else Alignment.Start,
                    ) {
                        Text(
                            moment.body,
                            Modifier.widthIn(max = 300.dp)
                                .background(
                                    if (moment.mine) colors.secondaryContainer else colors.raised,
                                    if (moment.mine) RoundedCornerShape(24.dp, 24.dp, 6.dp, 24.dp)
                                    else RoundedCornerShape(24.dp, 24.dp, 24.dp, 6.dp),
                                )
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            color = if (moment.mine) colors.onSecondaryContainer else colors.onSurface,
                            style = words,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        When(moment.at, Modifier.padding(horizontal = 6.dp))
                    }
                is Moment.Talk ->
                    Row(
                        Modifier.fillMaxWidth(),
                        Arrangement.spacedBy(14.dp),
                        Alignment.CenterVertically,
                    ) {
                        val tint = if (moment.missed) colors.error else colors.primary
                        Box(
                            Modifier.size(48.dp)
                                .background(tint.copy(alpha = .12f), RoundedCornerShape(18.dp)),
                            Alignment.Center,
                        ) {
                            Icon(
                                if (moment.missed) Icons.AutoMirrored.Outlined.CallMissed
                                else Icons.Outlined.Phone,
                                null,
                                Modifier.size(24.dp),
                                tint,
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                moment.words,
                                color = if (moment.missed) colors.error else colors.onSurface,
                                style = words,
                                fontWeight = FontWeight.Medium,
                            )
                            When(moment.at)
                        }
                    }
                is Moment.Memo -> {
                    val light = colors.background.luminance() > .5f
                    val ink = if (light) Color(0xFF3B2E05) else Color(0xFFFFE9A8)
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(if (light) Color(0xFFFFF0C2) else Color(0xFF3F3614))
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(Icons.Outlined.Edit, "Your note", Modifier.size(24.dp), ink)
                        Text(
                            moment.body,
                            color = ink,
                            style = words,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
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
            Modifier.heightIn(min = 60.dp).padding(horizontal = 20.dp),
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
