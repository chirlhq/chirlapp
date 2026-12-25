package app.chirl.chat

import app.chirl.look.*
import app.chirl.phone.VideoSheet
import androidx.compose.foundation.text.selection.SelectionContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.chirl.*
import android.provider.CalendarContract
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import app.chirl.reminders.pendingReminders
import app.chirl.smart.CallPlan
import app.chirl.smart.chatPlan
import app.chirl.smart.goesOn
import java.time.ZoneId
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.phone.placeVoiceCall
import app.chirl.sms.*
import androidx.compose.ui.semantics.heading
import kotlinx.coroutines.launch

@Composable
internal fun ColumnScope.Thread(
    number: String,
    state: AppState,
    go: (Screen) -> Unit,
    model: ConnectModel,
    back: () -> Unit,
    trash: (List<Interaction>, () -> Unit) -> Unit,
    /** A text to show first, such as the one tapped in Starred. */
    find: String? = null,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val address = remember(number) { addressKey(number) }
    val person = state.owner(number)
    val messages =
        remember(state.conversations, address) {
            state.conversations.find { it.address == address }?.messages.orEmpty()
        }
    val members = messages.firstOrNull()?.members?.ifEmpty { null } ?: groupMembers(number).orEmpty()
    val group = members.isNotEmpty()
    val replies = if (group) members.all(::canReply) else canReply(number)
    var showGroup by remember { mutableStateOf(false) }
    if (showGroup)
        GroupSheet(
            members,
            state,
            address in state.prefs?.muted.orEmpty(),
            { on ->
                model.change { it.copy(muted = if (on) it.muted + address else it.muted - address) }
            },
            go,
        ) {
            showGroup = false
        }
    // Android answers slowly about SIMs, so they are read off the main thread each time the chat shows.
    var lines by remember { mutableStateOf(emptyList<SmsLine>()) }
    var resumed by remember { mutableStateOf(false) }
    LaunchedEffect(resumed) {
        if (resumed) lines = withContext(Dispatchers.IO) { smsLines(context) }
    }
    LifecycleResumeEffect(address) {
        OpenChat.address = address
        // The chat itself shows what did not go out.
        messages.firstOrNull()?.let { app.chirl.sms.hideUnsent(context, it.thread) }
        resumed = true
        onPauseOrDispose {
            if (OpenChat.address == address) OpenChat.address = null
            resumed = false
        }
    }
    // Calls stand between the texts, so the page tells one story. A group has no calls.
    val calls =
        remember(state.events, address, person, group) {
            if (group) emptyList()
            else state.events.filter { it.id.startsWith("call-") && (if (person != null) it.personId == person.id else it.address == address) }
        }
    val notes = remember(state.notes, person, group) { if (group) emptyList() else state.notesOf(person) }
    val story = remember(messages, calls, notes) { newestFirst(newestFirst(messages, calls), notes) }
    val callLines = callLineNames(state)
    val list = rememberLazyListState()
    val atEnd by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    // A text counts as read once the newest messages are in view, not while scrolled up.
    LaunchedEffect(messages, resumed, atEnd) {
        val unread = messages.filter { it.unread }
        if (resumed && atEnd && unread.isNotEmpty()) model.markRead(unread)
    }
    val chosen = state.prefs?.lines?.get(address)
    val choice = remember(lines, chosen) { smsLine(context, chosen) }
    val several = lines.size > 1 || (lines.isNotEmpty() && choice !is LineChoice.Ready)
    val from = lines.find { it.id == (choice as? LineChoice.Ready)?.id }?.label.takeIf { lines.size > 1 }
    var picking by remember { mutableStateOf(false) }
    var video by remember { mutableStateOf(false) }
    // Problems are told the way every other failure is, at the bottom of the app.
    var problem by remember(number) { mutableStateOf<String?>(null) }
    LaunchedEffect(problem) {
        problem?.let {
            model.notices.fail(it)
            problem = null
        }
    }
    /** A text that may have gone out already, waiting for a yes before it is sent again. */
    var resend by remember(number) { mutableStateOf<Interaction?>(null) }
    var retrying by remember(number) { mutableStateOf(emptySet<String>()) }
    /** The message opened in Select text, if any. */
    var reading by remember(number) { mutableStateOf<String?>(null) }
    var sending by remember(number) { mutableStateOf(false) }

    /** Runs [use] with a valid SIM, or explains what to choose. It never swaps the SIM itself. */
    fun withLine(use: (Int) -> Unit) {
        problem = null
        when (val current = smsLine(context, chosen)) {
            is LineChoice.Ready -> use(current.id)
            LineChoice.Ask -> picking = true
            LineChoice.Missing -> {
                lines = smsLines(context)
                if (lines.isEmpty()) problem = "No SIM is available. Your text is still here."
                else {
                    problem = "The SIM for this conversation is missing. Choose another."
                    picking = true
                }
            }
        }
    }

    /** Sends a failed text again. A second tap waits for the first one. */
    fun again(message: Interaction) {
        if (message.id in retrying) return
        withLine { line ->
            retrying = retrying + message.id
            model.retryMessage(message, line) {
                retrying = retrying - message.id
                if (!it) problem = "Couldn’t retry this message."
            }
        }
    }

    // A real scam is often followed by a harmless text, so the last few count.
    val signs = remember(state.conversations, state.people, state.prefs?.trusted, address) { state.signsOf(number, messages) }
    val suspect = signs != null
    val picked = rememberSaveable(address, saver = Selection.Saver) { Selection() }
    val selected = messages.filter { it.id in picked.ids }
    val selecting = picked.active
    BackHandler(selecting) { picked.close() }
    if (selecting)
        ThreadGround {
            Box(Modifier.padding(start = 8.dp)) {
                SelectionTop(
                    selected.size,
                    messages.size,
                    picked::close,
                    // Long press already chooses messages, so picking words happens in a window of its own.
                    listOf(
                        Part("Select text", Glyph.Letters, enabled = selected.size == 1 && selected.single().written.isNotBlank()) {
                            reading = selected.single().written
                            picked.close()
                        },
                    ),
                ) { all ->
                    picked.choose(if (all) messages.map { it.id } else emptyList())
                }
            }
        }
    else {
        val muted = address in state.prefs?.muted.orEmpty()
        val mute =
            Part(if (muted) "Unmute" else "Mute", if (muted) Glyph.Bell else Glyph.BellOff) {
                model.change { it.copy(muted = if (muted) it.muted - address else it.muted + address) }
                model.notices.tell(if (muted) "Notifications on" else "Muted")
            }
        // Calling back is what a scam wants, so its page has no button for it.
        val reachable = replies && !group && !suspect
        val details = { go(person?.let { Screen(Page.Timeline, it.id) } ?: Screen(Page.Unknown, number)) }
        val title = if (group) state.groupName(members) else person?.name ?: senderTitle(number, messages)
        val last = remember(story) { lastLine(story) }
        ThreadTop(
            number,
            person,
            members,
            title,
            when {
                group -> "Everyone sees every reply"
                person == null -> strangerLine(number, title)
                else -> last ?: "No texts yet"
            },
            state,
            go,
            back,
            open = { if (group) showGroup = true else details() },
            call = if (reachable) ({ placeVoiceCall(context, number) }) else null,
            menu =
                listOfNotNull(
                    Part("Video call", Glyph.Video) { video = true }.takeIf { reachable },
                    if (group) Part("Who is in it", Glyph.People) { showGroup = true } else Part("Details", Glyph.Person, tap = details),
                    Part(from?.let { "Send from $it" } ?: "Choose a SIM", Glyph.Sim) { picking = true }.takeIf { several && replies },
                    mute.takeUnless { group },
                    Part("Select texts", Glyph.Done, tap = picked::start).takeIf { messages.isNotEmpty() },
                ),
            mute = mute.takeIf { group },
        )
        if (video) VideoSheet(person ?: Person("", number, number, hue = 3), number) { video = false }
    }

    // A fake bill is easiest to see beside the sender of the real ones.
    val honest = remember(state.payments) { state.money.firstOrNull { it.asks() && it.money.channel != app.chirl.smart.Channel.Card }?.message?.number }
    val newest = messages.firstOrNull()
    // Saved, so a photo opened from the chat or a turn of the phone keeps the New message button.
    var seen by rememberSaveable(address) { mutableStateOf(newest?.id) }
    var waiting by rememberSaveable(address) { mutableStateOf(false) }
    LaunchedEffect(newest?.id) {
        if (newest != null && newest.id != seen) {
            // The list is reversed, so the old newest message is now at index 1.
            // Your own text is there at once, because it flies up from the box by itself.
            if (!newest.incoming && list.firstVisibleItemIndex <= 1) list.scrollToItem(0)
            else if (!newest.incoming || list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0)
            else waiting = true
            seen = newest.id
        }
    }
    LaunchedEffect(atEnd) { if (atEnd) waiting = false }
    // Once only, so coming back or a new text does not scroll away from where the person was.
    var found by rememberSaveable(address, find) { mutableStateOf(find == null) }
    LaunchedEffect(messages.isEmpty(), find) {
        val at = if (found) -1 else story.indexOfFirst { it.id == find }
        if (at >= 0) {
            list.scrollToItem(at)
            found = true
        }
    }
    // Only what you send while the chat is open flies, and only once.
    val opened = remember(address) { System.currentTimeMillis() }
    val flown = remember(address) { mutableSetOf<String>() }
    val plan = remember(messages) { chatPlan(messages, System.currentTimeMillis(), ZoneId.systemDefault()) }
    val entry: @Composable (Int, Interaction) -> Unit = { index, event ->
        val older = story.getOrNull(index + 1)
        val newer = story.getOrNull(index - 1)
        val day = dayOf(event.timestamp)
        if (older == null || dayOf(older.timestamp) != day)
            Text(
                lastDay(day),
                Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp).semantics { heading() },
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        when {
            event.id.startsWith("call-") -> TalkEntry(event, hueOf(person), callLines) { go(event.destination()) }
            event.id.startsWith("note-") ->
                Box(Modifier.padding(vertical = 5.dp)) {
                    OnlyYou(event.label) { go(Screen(Page.Note, event.personId, event.id.removePrefix("note-"))) }
                }
            else -> {
                val sender = event.sender
                if (sender != null && (older == null || older.sender != sender || dayOf(older.timestamp) != day))
                    Text(
                        state.owner(sender)?.first ?: app.chirl.phone.displayNumber(sender),
                        Modifier.padding(start = 6.dp, top = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                Selectable(
                    event.id in picked.ids,
                    selecting,
                    { picked.toggle(event.id) },
                ) {
                    Bubble(
                        event,
                        {
                            problem = null
                            model.downloadPhoto(event) {
                                problem = "Couldn’t start the download. Try again."
                            }
                        },
                        { problem = it },
                        go,
                        busy = event.id in retrying,
                        starred = state.prefs?.starred(event) == true,
                        suspicious =
                            suspect && remember(event.written) { event.incoming && app.chirl.smart.scamSigns(number, event.written).isNotEmpty() },
                        goesOn = goesOn(event, newer) && newer?.let { dayOf(it.timestamp) } == day,
                        readers = members.size,
                    ) {
                        if (event.unconfirmed) resend = event
                        else again(event)
                    }
                }
                if (index == 0 && plan != null && !selecting) PlanButtons(plan, person, state, go)
            }
        }
    }
    if (signs != null)
        // The warning comes first, and the texts below it, so nobody reads the lie before the truth.
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            item(key = "scam") {
                ScamCard(
                    signs,
                    honest?.takeIf { messages.any { text -> text.incoming && BILLS.containsMatchIn(text.written) } },
                    block = {
                        if (!state.directory.blocked(number)) model.block(number, true)
                        trash(messages) {}
                        back()
                    },
                ) {
                    model.change { it.copy(trusted = it.trusted + address) }
                }
            }
            val old = story.asReversed()
            itemsIndexed(old, key = { _, it -> it.id }) { i, event -> Column { entry(old.lastIndex - i, event) } }
        }
    else Box(Modifier.weight(1f).fillMaxWidth()) {
        if (messages.isEmpty() && state.messages == Content.Loading) Loading(Modifier.align(Alignment.Center))
        else if (story.isEmpty()) EmptyState(Art.Post, "No texts yet", "Your texts and calls will show here, together.", Modifier.align(Alignment.Center))
        LazyColumn(Modifier.fillMaxSize(), list, reverseLayout = true, contentPadding = PaddingValues(horizontal = 16.dp)) {
            itemsIndexed(
                story,
                key = { _, it -> it.id },
                contentType = { _, it -> it.id.substringBefore('-') },
            ) { index, event ->
                val mine = remember(event.id) { index == 0 && !event.incoming && !event.id.startsWith("call-") && !event.id.startsWith("note-") && event.timestamp >= opened && flown.add(event.id) }
                // Bubbles that make room do not bounce, so they never cover each other.
                Column(
                    when {
                        LocalReducedMotion.current -> Modifier
                        mine -> Modifier.animateItem(null, spring(stiffness = Spring.StiffnessMediumLow), tween(90)).fromTheBox()
                        else -> Modifier.animateItem(tween(120), spring(stiffness = Spring.StiffnessMediumLow), tween(90))
                    }
                ) {
                    entry(index, event)
                }
            }
        }
        if (waiting)
            SpringButton(
                { scope.launch { list.animateScrollToItem(0) } },
                Modifier.align(Alignment.BottomCenter).padding(8.dp),
            ) {
                Icon(Glyph.Down, null)
                Text("New message")
            }
    }
    resend?.let { message ->
        ChirlDialog(
            "Send this text again?",
            "Send again",
            cancel = { resend = null },
            text = { Text("It may have gone out already. Sending again could give them two.") },
        ) {
            resend = null
            again(message)
        }
    }
    reading?.let { words ->
        ChirlSheet("Select text", { reading = null }, "Press and drag over the words, then tap Copy.") {
            SelectionContainer { Text(linked(words), style = MaterialTheme.typography.bodyLarge) }
        }
    }
    if (selecting) {
        Box(Modifier.padding(horizontal = 16.dp)) {
        SelectionActions {
            SelectionAction(
                Glyph.Copy,
                "Copy",
                selected.any { it.written.isNotBlank() },
            ) {
                copyText(
                    context,
                    selected.reversed().map { it.written }.filter(String::isNotBlank)
                        .joinToString("\n"),
                )
                picked.close()
            }
            SelectionAction(
                Glyph.Forward,
                "Forward",
                selected.any { it.written.isNotBlank() || it.media.any(Media::forwards) },
            ) {
                val chosenNow = selected.reversed()
                scope.launch {
                    val media = chosenNow.flatMap { it.media }.filter(Media::forwards)
                    val files =
                        media.take(MAX_PHOTOS).mapNotNull {
                            if (it.image) keepPhoto(context, partUri(it.id))
                            else keepCard(context, partUri(it.id))
                        }
                    val words = chosenNow.map { it.written }.filter(String::isNotBlank)
                    if (words.isEmpty() && files.isEmpty()) problem = "Couldn’t read this attachment."
                    else {
                        if (files.size < media.size)
                            model.notices.fail("Forwarding ${files.size} of ${media.size} attachments")
                        model.share(words.joinToString("\n"), files)
                        picked.close()
                        go(Screen(Page.NewMessage))
                    }
                }
            }
            val unstar = selected.isNotEmpty() && selected.all { state.prefs?.starred(it) == true }
            SelectionAction(
                if (unstar) Glyph.StarOn else Glyph.Star,
                if (unstar) "Unstar" else "Star",
                selected.isNotEmpty(),
            ) {
                val these = selected
                model.change { it.star(these, !unstar) }
                picked.close()
                model.notices.offer(if (unstar) "Star removed" else "Starred", "Undo") {
                    model.change { it.star(these, unstar) }
                }
            }
            SelectionAction(Glyph.Bin, "Delete", selected.isNotEmpty(), danger = true) {
                // An empty chat has nothing to show, so deleting all of it goes back too.
                val everything = selected.size == messages.size
                trash(selected, picked::close)
                if (everything) back()
            }
        }
        }
        return
    }
    if (!replies || suspect) {
        Text(
            when {
                suspect -> "Replying is off until you choose “Not a scam”."
                group -> "Someone in this group can’t receive replies."
                else -> "This sender can’t receive replies."
            },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        return
    }
    // Remembered from when the chat opened, because reading it clears the count.
    val missed = rememberSaveable(address) { messages.count { it.unread && it.code == null } }
    Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
        if (missed >= 3 && !group && state.prefs?.summaries == true)
            NextStrip(Glyph.Note, "Sum up $missed new messages", "", quiet = true) { go(Screen(Page.Summary, "chat:$number")) }
        PlannedHint(state.scheduled.filter { addressKey(it.number) == address }, go)
    }
    val haptics = LocalHapticFeedback.current
    Composer(
        number,
        state,
        model,
        go,
        group,
        withLine = ::withLine,
        report = {
            problem = it
            if (it != null) haptics.performHapticFeedback(HapticFeedbackType.Reject)
        },
        from = from,
        person = person,
        readers = members.size,
    )
    if (picking && lines.isNotEmpty())
        ChirlSheet("Send from", { picking = false }) {
            Column {
                lines.forEach { line ->
                    AnswerRow(line.label, chosen = line.id == (choice as? LineChoice.Ready)?.id) {
                        picking = false
                        problem = null
                        model.change { it.copy(lines = it.lines + (address to line.id)) }
                    }
                }
            }
        }
}

/** The words leave the message box and become the bubble. Only the drawing moves, so nothing is laid out again. */
@Composable
private fun Modifier.fromTheBox(): Modifier {
    val way = remember { Animatable(0f) }
    LaunchedEffect(Unit) { way.animateTo(1f, Springs.sent()) }
    return graphicsLayer {
        val left = 1f - way.value
        translationY = left * 72.dp.toPx()
        scaleX = 1f - left * .08f
        scaleY = scaleX
        alpha = (way.value * 4f).coerceIn(0f, 1f)
        transformOrigin = TransformOrigin(.7f, 1f)
    }
}

/** The notes about someone, as entries between the texts. Only this phone has them. */
internal fun AppState.notesOf(person: Person?): List<Interaction> =
    if (person == null) emptyList()
    else
        (notes as? Content.Ready)?.value.orEmpty()
            .filter { it.personId == person.id && it.text.isNotBlank() }
            .map { Interaction("note-" + it.id, person.id, it.text, localTime(it.timestamp), timestamp = it.timestamp) }
            .sortedByDescending { it.timestamp }

/** Why the last texts of a stranger look like a scam, or null when they do not. */
internal fun AppState.signsOf(number: String, messages: List<Interaction>): List<String>? {
    if (owner(number) != null || groupMembers(number) != null || addressKey(number) in prefs?.trusted.orEmpty()) return null
    return messages.asSequence().filter { it.incoming }.take(5)
        .map { app.chirl.smart.scamSigns(number, it.written) }.firstOrNull { it.isNotEmpty() }
}

/** A call, in the middle, because it belongs to both of you. */
@Composable
private fun TalkEntry(call: Interaction, hue: Hue, lines: Map<String, String>, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(vertical = 5.dp), Alignment.Center) {
        TalkPill(
            callIcon(call),
            callWords(call.label),
            callFoot(call, lines),
            if (call.missed) colors.errorContainer else hue.shape,
            if (call.missed) colors.onErrorContainer else hue.ink,
            alert = call.missed,
            tap = open,
        )
    }
}

/** They named a time, so it can go where times are kept. Nothing is saved until you do it there. */
@Composable
private fun PlanButtons(plan: CallPlan, person: Person?, state: AppState, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val reminding = state.pendingReminders.any { it.personId == person?.id && kotlin.math.abs(it.dueAt - plan.at) <= 3_600_000L }
    Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
        val colors = MaterialTheme.colorScheme
        Suggestion("Add to calendar", Glyph.Calendar, colors.secondaryContainer, colors.onSecondaryContainer, Modifier.weight(1f, fill = false)) {
            launchExternal(
                context,
                Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, plan.text)
                    .putExtra(CalendarContract.Events.DESCRIPTION, person?.let { "With ${it.name}" }.orEmpty())
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, plan.at),
            )
        }
        if (!reminding)
            Suggestion("Remind me", Glyph.Bell, colors.surfaceContainer, colors.onSurface, Modifier.weight(1f, fill = false)) {
                go(Screen(Page.Reminder, person?.id, "plan:${plan.remind}:${plan.text}"))
            }
    }
}

@Composable
private fun Suggestion(label: String, icon: ImageVector, color: Color, ink: Color, modifier: Modifier, tap: () -> Unit) =
    Surface(tap, modifier, shape = Corners.button(48.dp), color = color, contentColor = ink) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
