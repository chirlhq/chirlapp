package app.chirl.phone

import app.chirl.look.*
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import app.chirl.model.AppGraph
import android.content.Intent
import android.app.PendingIntent
import android.app.NotificationManager
import android.app.NotificationChannel
import android.app.Notification
import android.content.Context
import android.os.Build
import android.telecom.Call
import android.telephony.TelephonyManager
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chirl.*
import app.chirl.sms.LineChoice
import app.chirl.sms.SmsGateway
import app.chirl.sms.canReply
import app.chirl.sms.isSmsApp
import app.chirl.sms.smsLine
import java.time.LocalDateTime
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A photo in the shape and colour that person has everywhere. Without one, their usual picture. */
@Composable
internal fun Portrait(person: Person?, size: Dp, held: Boolean) {
    val faded = Modifier.graphicsLayer { alpha = if (held) .5f else 1f }
    if (person?.photo == null) {
        Face(person, size, modifier = faded)
        return
    }
    Box(
        faded.size(size).clip(remember(person.name) { Pebble.of(person.name) }).background(hueOf(person).shape),
        contentAlignment = Alignment.Center,
    ) {
        Face(person, size * .65f, shape = CircleShape)
    }
}

/** Which SIM the call is on, and whether the network carries it in high quality. */
internal fun lineWords(line: String?, clear: Boolean): String? =
    listOfNotNull(line?.let { "On $it" }, "HD".takeIf { clear }).joinToString(", ").ifEmpty { null }

@Composable
internal fun LineChip(words: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 6.dp),
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Box(Modifier.heightIn(min = 36.dp).padding(horizontal = 14.dp), Alignment.Center) {
            Text(words, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Slide the round button across, or tap anywhere. Screen readers get one plain Answer button. */
@Composable
internal fun AnswerBar(knob: Modifier, video: Boolean, answer: () -> Unit) {
    val tone = LocalCallTone.current ?: return
    val still = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val place = remember { Animatable(0f) }
    val height = LocalCallSizes.current.answer
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val far = with(LocalDensity.current) { (maxWidth - height).toPx() }.coerceAtLeast(1f)
        Surface(
            answer,
            Modifier.fillMaxWidth()
                .draggable(
                    rememberDraggableState { by ->
                        scope.launch { place.snapTo((place.value + by).coerceIn(0f, far)) }
                    },
                    Orientation.Horizontal,
                    onDragStopped = {
                        if (place.value > far * .6f) answer()
                        else if (still) place.snapTo(0f)
                        else place.animateTo(0f, Springs.fold())
                    },
                ),
            shape = CircleShape,
            color = tone.strong,
            contentColor = tone.onStrong,
        ) {
            Box(
                Modifier.heightIn(min = height).clearAndSetSemantics { contentDescription = "Answer" },
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .padding(start = height + 4.dp, end = height * .26f)
                        // The words give way to the button as it passes.
                        .graphicsLayer { alpha = (1f - place.value / far * 1.6f).coerceIn(0f, 1f) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Capped {
                        Text(
                            "Slide or tap to answer",
                            Modifier.weight(1f),
                            fontSize = 19.sp,
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                    Icon(Glyph.Send, null, Modifier.size(24.dp))
                }
                Box(
                    Modifier.offset { androidx.compose.ui.unit.IntOffset(place.value.roundToInt(), 0) }
                        .padding(6.dp)
                        .then(knob)
                        .size(height - 12.dp)
                        .background(tone.onStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (video) Glyph.Video else Glyph.Phone, null, Modifier.size(height * .38f), tone.strong)
                }
            }
        }
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier.fillMaxWidth(), shape = Corners.SmallCard, color = MaterialTheme.colorScheme.raised) {
        Column(Modifier.padding(16.dp), Arrangement.SpaceBetween, content = content)
    }

/** What the person asked for in case nobody answers. It belongs to one call and ends with it. */
internal object IfMissed {
    var text by mutableStateOf<Call?>(null)
    var remind by mutableStateOf<Call?>(null)

    /** The reason texted during a call and what became of it, so it isn't sent twice. */
    val reasons = mutableStateMapOf<Call, Pair<String, Sent>>()

    /** Set when an unanswered call asked for a text. The call page opens the chat and clears it. */
    var write: String? = null

    fun over(context: Context, call: Call, person: Person?) {
        val missed = call.details.connectTimeMillis <= 0
        if (missed && remind === call)
            remind(context, "Call ${shortName(call.title())} again", person, call.number(), LocalDateTime.now().plusMinutes(15))
        // Android lets only a page that is open start another one. A closed one must not do it later.
        val ask = missed && text === call
        write = if (ask && CallRegistry.showing) call.number() else null
        if (ask && !CallRegistry.showing) offerText(context, call.title(), call.number())
        reasons.remove(call)
        if (remind === call) remind = null
        if (text === call) text = null
    }
}

/** Nobody looks at Chirl now, so the text that was asked for waits in an alert. */
private fun offerText(context: Context, name: String, number: String) {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (number.isBlank() || !manager.areNotificationsEnabled()) return
    manager.createNotificationChannel(
        NotificationChannel("after_call", "After a call", NotificationManager.IMPORTANCE_HIGH)
    )
    fun builder() =
        Notification.Builder(context, "after_call").setSmallIcon(app.chirl.R.drawable.ic_stat_call)
            .setColor(context.getColor(app.chirl.R.color.ic_launcher_background))
    manager.notify(
        "after-call",
        722,
        builder()
            .setContentTitle("$name didn’t answer")
            .setContentText("Tap to send a text")
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(builder().setContentTitle("No answer").build())
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    722,
                    Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("smsto", number, null))
                        .setClass(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            .build(),
    )
}

internal val WHY = listOf("Outside now", "Quick question", "On my way", "Call when free")

internal enum class Sent { No, Going, Yes, Unsure, Failed }

/** The SIM a call is on, so a text about it leaves from the same number. Else the usual one for texts. */
private fun simOf(context: Context, call: Call): Int? {
    val own =
        if (Build.VERSION.SDK_INT < 30) null
        else
            try {
                call.details.accountHandle?.let { context.getSystemService(TelephonyManager::class.java).getSubscriptionId(it) }
            } catch (_: SecurityException) {
                // Without the permission, Chirl can still use the SIM that texts usually leave from.
                null
            }
    val line = own?.let { smsLine(context, it) as? LineChoice.Ready } ?: smsLine(context, null) as? LineChoice.Ready
    return line?.id
}

/** While it rings: one text that says why, and what to do if nobody answers. */
@Composable
internal fun WhileRinging(call: Call, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val number = call.number()
    val sim = remember(call, number) { if (canReply(number) && isSmsApp(context)) simOf(context, call) else null }
    val texts = sim != null
    val (chosen, sent) = IfMissed.reasons[call] ?: (null to Sent.No)
    Panel(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (texts) {
                Text(
                    when (sent) {
                        Sent.No -> "Text a reason while it rings"
                        Sent.Going -> "Sending"
                        Sent.Yes -> "Text sent"
                        // The network took it and says nothing. A second one could arrive twice.
                        Sent.Unsure -> "Not confirmed yet. See Messages."
                        Sent.Failed -> "Couldn’t send. Try again."
                    },
                    Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleSmall,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    WHY.chunked(if (cramped()) 1 else 2).forEach { row ->
                        Joined(
                            row.map { why ->
                                Part(
                                    why,
                                    if (chosen == why && sent == Sent.Yes) Glyph.Check else null,
                                    says = "Text “$why”",
                                    enabled = sent == Sent.No || sent == Sent.Failed || chosen == why,
                                ) {
                                    if (sent != Sent.No && sent != Sent.Failed) return@Part
                                    IfMissed.reasons[call] = why to Sent.Going
                                    val app = context.applicationContext
                                    // The text goes on when this page is put away.
                                    AppGraph.of(app).background {
                                        val end =
                                            try {
                                                val gateway = SmsGateway(app)
                                                val id = gateway.post(number, why, sim)
                                                if (id == null) Sent.Failed
                                                else
                                                    when (gateway.settled(id)) {
                                                        true -> Sent.Yes
                                                        false -> Sent.Failed
                                                        null -> Sent.Unsure
                                                    }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                Sent.Failed
                                            }
                                        withContext(Dispatchers.Main) {
                                            if (call in IfMissed.reasons) IfMissed.reasons[call] = why to end
                                        }
                                    }
                                }
                            },
                            quiet = colors.surfaceContainerLowest,
                            main = -1,
                        )
                    }
                }
            }
            Text("If they don’t answer", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleSmall)
            val text = IfMissed.text === call
            val later = IfMissed.remind === call
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (texts)
                    Quick(if (text) Glyph.Check else Glyph.Message, "Send text", 0, false, chosen = text) {
                        IfMissed.text = if (text) null else call
                    }
                Quick(if (later) Glyph.Check else Glyph.Bell, "Remind in 15 min", if (texts) 1 else -1, true, 1.35f, later) {
                    IfMissed.remind = if (later) null else call
                }
            }
        }
    }
}

/** Notes written during this call, each with the moment of the call it was written at. */
internal fun notesOf(all: List<Note>, person: String, started: Long): List<Pair<String, String>> =
    if (started <= 0) emptyList()
    else
        all.filter { it.personId == person && it.timestamp >= started }
            .sortedBy { it.timestamp }
            .map { callTime((it.timestamp - started) / 1000) to it.text }

/**
 * The box opens a sheet to write in, so the keyboard never covers or moves End call. A moment is a
 * note without words, to find the time again later.
 */
@Composable
internal fun CallNotes(person: Person, started: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var changes by remember { mutableIntStateOf(0) }
    var writing by remember { mutableStateOf(false) }
    // Another call, or the end of this one, takes the page away. The words are kept as a note.
    val draft = remember(person.id) { NoteDraft() }
    DisposableEffect(draft) {
        onDispose { draft.note(person.id)?.let { left -> save(context, null) { deviceRepositories(it).notes.put(left) } } }
    }
    var failed by remember { mutableStateOf(false) }
    val notes by
        produceState(emptyList<Pair<String, String>>(), person.id, started, changes) {
            value =
                try {
                    notesOf(
                        (deviceRepositories(context.applicationContext).notes.load() as? Content.Ready)?.value.orEmpty(),
                        person.id,
                        started,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
        }
    // What was written stays at the top, and the buttons stay near the thumb.
    Panel(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text("Call note, today", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (failed) "Couldn’t save. Try again." else "Notes with ${shortName(person.name)}",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            if (notes.isNotEmpty())
                Column(Modifier.clip(RoundedCornerShape(20.dp)), Arrangement.spacedBy(4.dp)) {
                    notes.takeLast(4).forEach { (time, text) ->
                        Row(
                            Modifier.fillMaxWidth()
                                .background(colors.surfaceContainerLowest, RoundedCornerShape(8.dp))
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            Arrangement.spacedBy(14.dp),
                            Alignment.CenterVertically,
                        ) {
                            Text(time, color = colors.primary, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
                            Text(text, Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
        }
        Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
            val (label, at) = rememberRemindTimes().last()
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Quick(Glyph.Bell, if (label == "Tomorrow") "Tomorrow, 09:00" else "Remind ${label.replaceFirstChar(Char::lowercase)}", 0, true) {
                    remind(context, notes.lastOrNull()?.second ?: "Follow up with ${shortName(person.name)}", person, person.phone, at)
                }
                Quick(Glyph.Plus, "Save moment", 1, false) {
                    scope.launch {
                        failed =
                            try {
                                deviceRepositories(context.applicationContext)
                                    .notes
                                    .put(Note(UUID.randomUUID().toString(), person.id, "A moment to remember", System.currentTimeMillis()))
                                false
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                true
                            }
                        changes++
                    }
                }
            }
            Surface(
                { writing = true },
                Modifier.fillMaxWidth(),
                shape = Corners.Theirs,
                color = colors.surfaceContainerLowest,
                contentColor = colors.onSurfaceVariant,
            ) {
                Box(Modifier.heightIn(min = 52.dp).padding(horizontal = 18.dp), Alignment.CenterStart) {
                    Text(draft.text.trim().ifEmpty { "Add to the note" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
    if (writing) NoteSheet(person, draft, { writing = false }) { writing = false; failed = false; changes++ }
}

/** One of two small actions side by side: yellow for a reminder, green for the rest. */
@Composable
private fun RowScope.Quick(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    /** Its place of two, or -1 when it stands alone. */
    i: Int,
    later: Boolean,
    share: Float = 1f,
    /** Null for an action that happens at once. */
    chosen: Boolean? = null,
    tap: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        tap,
        Modifier.weight(share).semantics { if (chosen != null) selected = chosen },
        shape = if (i < 0) CircleShape else Corners.beside(i, 2, 24.dp),
        color = if (later) colors.tertiaryContainer else colors.secondaryContainer,
        contentColor = if (later) colors.onTertiaryContainer else colors.onSecondaryContainer,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(20.dp))
            Capped { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge) }
        }
    }
}
