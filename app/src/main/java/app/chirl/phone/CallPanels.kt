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
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import app.chirl.reminders.LocalReminders
import app.chirl.reminders.When
import app.chirl.reminders.WhenPicker
import app.chirl.reminders.rememberWhen
import app.chirl.smart.CallPlan
import app.chirl.smart.callPlan
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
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
    listOfNotNull(line, "HD".takeIf { clear }).joinToString(", ").ifEmpty { null }

/** The SIM that a call is on. Its tail points at the caller below. */
@Composable
internal fun LineChip(words: String, sim: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = Corners.Line, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Row(
            Modifier.heightIn(min = 36.dp).padding(start = if (sim) 10.dp else 14.dp, end = 14.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            if (sim) Icon(Glyph.Sim, null, Modifier.size(18.dp))
            Text(words, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Whether letting go here answers: past half the way, or a quick flick towards the end. Speed is in dp a second. */
internal fun slidOver(part: Float, speed: Float): Boolean = if (speed < -300f) false else part >= .5f || part >= .12f && speed >= 600f

/** Slide the button across, or tap anywhere. Screen readers get one plain Answer button. */
@Composable
internal fun AnswerBar(video: Boolean, answer: () -> Unit) {
    val tone = LocalCallTone.current ?: return
    val still = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val height = LocalCallSizes.current.answer
    val density = LocalDensity.current
    // Set at once by the finger, so the key is never behind it. Only a released key is animated.
    var place by remember { mutableFloatStateOf(0f) }
    var moving by remember { mutableStateOf<Job?>(null) }
    var held by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(false) }
    fun glide(to: Float) {
        moving?.cancel()
        moving = scope.launch {
            if (still) place = to else animate(place, to, animationSpec = Springs.fold()) { at, _ -> place = at }
        }
    }
    // It leans the way it slides, and rests after five times or once it was touched.
    if (!touched && !still)
        LaunchedEffect(Unit) {
            val lean = with(density) { 16.dp.toPx() }
            repeat(5) {
                delay(1400)
                animate(0f, 0f, animationSpec = keyframes {
                    durationMillis = 1200
                    lean at 400 using EaseInOut
                    0f at 700 using EaseInOut
                    lean * .4f at 950 using EaseInOut
                }) { at, _ -> place = at }
            }
        }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val far = with(density) { (maxWidth - height).toPx() }.coerceAtLeast(1f)
        fun finish() {
            // The call is answered at once. The key only shows it.
            answer()
            glide(far)
            scope.launch {
                // Still here means that it did not connect, so the key comes back for another try.
                delay(2_500)
                if (!held) glide(0f)
            }
        }
        Surface(
            {
                touched = true
                finish()
            },
            Modifier.fillMaxWidth()
                // The key starts near the edge, where a swipe would otherwise go back.
                .systemGestureExclusion()
                .draggable(
                    rememberDraggableState { by -> place = (place + by).coerceIn(0f, far) },
                    Orientation.Horizontal,
                    startDragImmediately = false,
                    onDragStarted = {
                        touched = true
                        held = true
                        moving?.cancel()
                    },
                    onDragStopped = { speed ->
                        held = false
                        if (slidOver(place / far, speed / density.density)) finish() else glide(0f)
                    },
                    reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
                ),
            shape = Corners.button(height),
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
                        .graphicsLayer { alpha = (1f - place / far * 1.6f).coerceIn(0f, 1f) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Capped {
                        Text(
                            "Slide or tap to answer",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                    Icon(Glyph.Right, null, Modifier.size(20.dp))
                }
                Box(
                    Modifier.offset { androidx.compose.ui.unit.IntOffset(place.coerceIn(0f, far).roundToInt(), 0) }
                        .padding(6.dp)
                        .size(height - 12.dp)
                        .background(tone.onStrong, Corners.button(48.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (video) Glyph.Video else Glyph.Phone, null, Modifier.size(height * .38f), tone.strong)
                }
            }
        }
    }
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
    Column(modifier, Arrangement.spacedBy(8.dp)) {
            if (texts) {
                Text(
                    when (sent) {
                        Sent.No -> "Text them why you’re calling"
                        Sent.Going -> "Sending"
                        Sent.Yes -> "Text sent"
                        // The network took it and says nothing. A second one could arrive twice.
                        Sent.Unsure -> "Not confirmed yet. See Messages."
                        Sent.Failed -> "Couldn’t send. Try again."
                    },
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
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
            val text = IfMissed.text === call
            val later = IfMissed.remind === call
            Text("If they don’t answer", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall)
            Joined(
                buildList {
                    if (texts)
                        add(Part("Text them", if (text) Glyph.Check else Glyph.Message, chosen = text) { IfMissed.text = if (text) null else call })
                    add(Part("Remind me", if (later) Glyph.Check else Glyph.Bell, chosen = later) { IfMissed.remind = if (later) null else call })
                },
                quiet = colors.surfaceContainerLowest,
                main = -1,
                height = 48.dp,
            )
    }
}

/** Notes written during this call, each with the moment of the call it was written at. */
internal fun notesOf(all: List<Note>, person: String, started: Long, ended: Long = Long.MAX_VALUE): List<Pair<String, String>> =
    if (started <= 0) emptyList()
    else
        all.filter { it.personId == person && it.timestamp >= started }
            .sortedBy { it.timestamp }
            .map { (if (it.timestamp > ended) "After" else callTime((it.timestamp - started) / 1000)) to it.text }

/** Goes up when a line of a call note was saved, so every page that shows the note reads it again. */
internal var noteChanges by mutableIntStateOf(0)

/** The notes written since [started] about one person. */
@Composable
internal fun callNotes(person: String, started: Long): List<Note> {
    val context = LocalContext.current.applicationContext
    return produceState(emptyList<Note>(), person, started, noteChanges) {
            if (person.isEmpty() || started <= 0) return@produceState
            value =
                try {
                    (deviceRepositories(context).notes.load() as? Content.Ready)?.value.orEmpty()
                        .filter { it.personId == person && it.timestamp >= started }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
        }
        .value
}

/** A plan read from a call note, and whether its reminder is set. */
internal class Offer(val plan: CallPlan, val set: Boolean)

@Composable
internal fun rememberOffer(notes: List<Note>, person: String): Offer? {
    val context = LocalContext.current.applicationContext
    val reminders = remember { LocalReminders(context) }
    val changes by reminders.revision.collectAsState()
    return produceState<Offer?>(null, notes, person, changes) {
            val plan = callPlan(notes.map { it.text to it.timestamp }, System.currentTimeMillis(), ZoneId.systemDefault())
            value =
                if (plan == null) null
                else
                    try {
                        val kept = (reminders.load() as? Content.Ready)?.value.orEmpty()
                        Offer(plan, kept.any { it.pending && it.personId == person && it.text == plan.text })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Offer(plan, false)
                    }
        }
        .value
}

/** "At 17:30", with the day in front when it is not today. */
internal fun CallPlan.label(today: LocalDate = LocalDate.now()): String {
    val day = Instant.ofEpochMilli(remind).atZone(ZoneId.systemDefault()).toLocalDate()
    return if (day == today) "At " + localTime(remind) else nextInline(day).replaceFirstChar(Char::uppercase) + ", " + localTime(remind)
}

internal fun CallPlan.time(): LocalDateTime = Instant.ofEpochMilli(remind).atZone(ZoneId.systemDefault()).toLocalDateTime()

/** Any day and time, for a reminder about [text]. */
@Composable
internal fun RemindSheet(title: String, start: LocalDateTime, close: () -> Unit, set: (LocalDateTime) -> Unit) {
    val chosen = rememberWhen { When(start) }
    ChirlSheet(title, close) {
        WhenPicker(chosen, "Remind me at")
        BigButton("Set reminder", icon = Glyph.Bell) { if (chosen.ready()) set(chosen.time) }
    }
}

/**
 * The box opens a sheet to write in, so the keyboard never covers or moves End call. A moment is a
 * note without words, to find the time again later.
 */
@Composable
internal fun CallNotes(person: Person, started: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var writing by remember { mutableStateOf(false) }
    // Another call, or the end of this one, takes the page away. The words are kept as a note.
    val draft = remember(person.id) { NoteDraft() }
    DisposableEffect(draft) {
        onDispose { draft.note(person.id)?.let { left -> save(context, null, { noteChanges++ }) { deviceRepositories(it).notes.put(left) } } }
    }
    var failed by remember { mutableStateOf(false) }
    val notes = callNotes(person.id, started)
    val offer = rememberOffer(notes, person.id)
    var picking by remember { mutableStateOf(false) }
    // What was written stays at the top, and the buttons stay near the thumb.
    Surface(modifier.fillMaxWidth(), shape = Corners.Ask, color = colors.surfaceContainerLow) {
        Column(Modifier.padding(18.dp), Arrangement.SpaceBetween) {
            Column {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (failed) "Couldn’t save. Try again." else "Call note",
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text("Only you see this", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                NoteLines(notesOf(notes, person.id, started).takeLast(4))
            }
            Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                Joined(
                    listOf(
                        // A time in the note is offered at once. Without one, the person picks it.
                        when {
                            offer == null -> Part("Remind me", Glyph.Bell) { picking = true }
                            offer.set -> Part("Reminder set", Glyph.Check, enabled = false) {}
                            else ->
                                Part(offer.plan.label(), Glyph.Bell, says = "Remind me ${offer.plan.label()}, ${offer.plan.text}", share = 1.4f) {
                                    remind(context, offer.plan.text, person, person.phone, offer.plan.time())
                                }
                        },
                        Part("Moment", Glyph.Plus, says = "Save moment") {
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
                                noteChanges++
                            }
                        },
                    ),
                    quiet = colors.surfaceContainerHigh,
                    main = -1,
                    height = 48.dp,
                )
                Surface({ writing = true }, Modifier.fillMaxWidth(), shape = Corners.Write, color = colors.surfaceContainerLowest, contentColor = colors.onSurfaceVariant) {
                    Box(Modifier.heightIn(min = 56.dp).padding(horizontal = 18.dp), Alignment.CenterStart) {
                        Text(draft.text.trim().ifEmpty { "Add to the note" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
    if (picking)
        RemindSheet("Remind me about ${shortName(person.name)}", LocalDateTime.now().plusHours(1), { picking = false }) {
            remind(context, notes.maxByOrNull { n -> n.timestamp }?.text ?: "Follow up with ${shortName(person.name)}", person, person.phone, it)
            picking = false
        }
    if (writing) NoteSheet(person, draft, { writing = false }) { writing = false; failed = false; noteChanges++ }
}

/** The lines of a call note, each with its moment. A thin line stands above every one. */
@Composable
internal fun NoteLines(lines: List<Pair<String, String>>) {
    val colors = MaterialTheme.colorScheme
    lines.forEach { (time, text) ->
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 12.dp), Arrangement.spacedBy(14.dp)) {
            Text(time, color = colors.primary, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
            Text(text, Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
