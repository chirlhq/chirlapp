package app.chirl.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.look.*
import app.chirl.smart.CallSaid
import app.chirl.smart.WEEK
import app.chirl.smart.callSaid
import app.chirl.smart.closest
import app.chirl.smart.lastBetween
import app.chirl.smart.notCalledBack
import java.time.LocalDate
import java.time.ZoneId

/** People under "Not called back" with their buttons in sight. After them, a row and its call button do. */
private const val WITH_BUTTONS = 3

/** [dial] opens the keypad with a number from elsewhere, and [dialled] says it was taken. */
@Composable
fun CallsScreen(
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    dial: String? = null,
    dialled: () -> Unit = {},
    /** Tells the app to make room for the keypad. */
    covering: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    // Kept by the model, so the filter survives Android closing Chirl, and a link can choose it.
    val chosen by model.places.callFilter.collectAsStateWithLifecycle()
    val lines = remember(state.grants) { accounts(context).map { it.key to lineLabel(context, it) }.takeIf { it.size > 1 }.orEmpty() }
    // Comes with the access already given, so Android answers without asking anyone.
    val writing =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) {
            model.seenCalls()
        }
    val active = LocalPageActive.current
    LaunchedEffect(state.calls, active) {
        // This page also stands ready beside the others. Only looking at it makes a call seen.
        if (!active) return@LaunchedEffect
        if ((state.calls as? Content.Ready)?.value?.any { it.unread } != true) return@LaunchedEffect
        val allowed =
            context.checkSelfPermission(android.Manifest.permission.WRITE_CALL_LOG) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        if (allowed) model.seenCalls()
        else writing.launch(android.Manifest.permission.WRITE_CALL_LOG)
    }
    var open by rememberSaveable { mutableStateOf(false) }
    // Above the keypad stand the latest calls, whatever was chosen before.
    val filter = if (open) "" else chosen
    val typed = rememberDialled()
    LaunchedEffect(dial) {
        if (dial != null) {
            // The button alone brings back what was typed. Only a link has a number of its own.
            if (dial.isNotEmpty()) typed.fill(android.telephony.PhoneNumberUtils.convertKeypadLettersToDigits(dial))
            open = true
            dialled()
        }
    }
    // Closing keeps the digits, so opening the keypad again carries on. Placing a call clears them.
    fun close() {
        open = false
    }
    BackHandler(open && active, ::close)
    LaunchedEffect(open, active) { covering(open && active) }
    DisposableEffect(Unit) { onDispose { covering(false) } }
    val still = LocalReducedMotion.current
    val denied = state.calls is Content.Denied
    // Without the history there is nothing to filter, and search still finds people.
    PageHead(end = if (denied) null else ({ CallsMenu(lines, filter, model.places::callFilter, go) }))
    val silenced = rememberSilenced(state)
    var asking by remember { mutableStateOf<List<Interaction>?>(null) }
    asking?.let { CallMenu(it, state, model, go) { asking = null } }
    val hold = { calls: List<Interaction> -> asking = calls }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Roomy keys, but the list they filter keeps about a third.
        val key = ((maxHeight * .66f - 194.dp) / 4).coerceIn(48.dp, 68.dp)
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                // Held above the keypad's matches, so clearing the digits finds the list where it was. The
                // keypad has a place of its own: its list has no chips and no faces to come back to.
                val list = rememberKeptList(model.places, if (open) "calls.keypad" else "calls.$filter", state.calls is Content.Ready)
                val book = remember(state.calls, state.events, silenced, filter) { callBook(state, silenced, filter) }
                if (open) KeypadHead(::close)
                if (open && typed.number.isNotEmpty())
                    Matches(state, typed, { go(Screen(Page.Timeline, it.id)) }) { go(Screen(Page.NewNumber, it)) }
                else if (denied && !open) NoAccess(go)
                else
                    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 28.dp)) {
                        // Pinned under the header, like the lanes in Messages.
                        if (!open && state.calls is Content.Ready)
                            stickyHeader(key = "filters", contentType = "filters") {
                                fun choose(to: String) {
                                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                    model.places.callFilter(to)
                                }
                                val line = lines.find { it.first == filter }
                                ChipBar(
                                    Modifier.background(MaterialTheme.colorScheme.background).padding(bottom = 8.dp),
                                    chosen = if (filter.isEmpty()) 0 else if (filter == "missed") 1 else 2,
                                ) {
                                    PickChip("All", filter.isEmpty()) { choose("") }
                                    PickChip("Missed", filter == "missed", book.waitingCount, "not called back") { choose("missed") }
                                    // A SIM chosen in the menu stays in sight, and a tap on it lets go.
                                    if (line != null) PickChip(line.second, true) { choose("") }
                                }
                            }
                        if (!open && filter.isEmpty() && state.calls is Content.Ready) item(key = "closest", contentType = "closest") { Closest(state, go) }
                        if (state.calls is Content.Ready && filter == "missed") waiting(book, state, model, go, hold)
                        history(state, model, go, filter, book, hold)
                    }
            }
            AnimatedVisibility(
                open,
                enter =
                    if (still) EnterTransition.None
                    else expandVertically(spring(.85f, 380f), Alignment.Top) + fadeIn(tween(120)),
                exit =
                    if (still) ExitTransition.None
                    else shrinkVertically(tween(180), Alignment.Top) + fadeOut(tween(140)),
            ) {
                DialPanel(state, typed, key, go, model::change, ::close)
            }
        }
    }
}

/** What the calls page lists. Worked out once for each change, because the history can be long. */
private class CallBook(
    val waiting: List<List<Interaction>>,
    val waitingCount: Int,
    /** The newest calls of the last week that did not ring, one for each number. */
    val silenced: List<SilencedCall>,
    val days: List<Pair<String, List<List<Interaction>>>>,
)

private fun callBook(state: AppState, quiet: List<SilencedCall>, filter: String): CallBook {
    val all = (state.calls as? Content.Ready)?.value.orEmpty()
    val now = System.currentTimeMillis()
    val recent = quiet.filter { now - it.time < WEEK }
    val times = recent.groupBy({ addressKey(it.number) }, { it.time })
    // The two records of one call are made a moment apart.
    fun silent(call: Interaction) = call.missed && times[call.address].orEmpty().any { kotlin.math.abs(it - call.timestamp) < 120_000 }
    val heard = if (times.isEmpty()) all else all.filterNot(::silent)
    val waiting = notCalledBack(heard, now)
    val shown =
        when (filter) {
            "" -> all
            "missed" -> {
                val above = waiting.flatMapTo(HashSet()) { calls -> calls.map { it.id } }
                heard.filter { it.missed && it.id !in above }
            }
            else -> all.filter { it.via == filter }
        }
    return CallBook(
        waiting,
        waiting.size,
        recent.distinctBy { it.number },
        callGroups(shown).groupBy { callDay(it.first().timestamp) }.toList(),
    )
}

@Composable
private fun rememberSilenced(state: AppState): List<SilencedCall> {
    val context = LocalContext.current
    return produceState(emptyList<SilencedCall>(), state.calls) {
            value =
                try {
                    SilencedCalls(context).load()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
        }
        .value
}

@Composable
private fun KeypadHead(close: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        FilledIconButton(
            close,
            Modifier.size(48.dp),
            shape = Corners.button(48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(colors.surfaceContainer, colors.onSurface),
        ) {
            Icon(Glyph.Down, "Hide keypad")
        }
        Text("Keypad", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        SpringIconButton({ callVoicemail(context) }) { Icon(Glyph.Voicemail, "Call voicemail") }
    }
}

/** Everything about calls that is not a call. */
@Composable
private fun CallsMenu(lines: List<Pair<String, String>>, filter: String, choose: (String) -> Unit, go: (Screen) -> Unit) {
    var open by remember { mutableStateOf(false) }
    @Composable
    fun Item(label: String, icon: ImageVector, on: Boolean = false, act: () -> Unit) =
        DropdownMenuItem(
            { Text(label) },
            {
                open = false
                act()
            },
            leadingIcon = { Icon(icon, null) },
            trailingIcon = if (on) ({ Icon(Glyph.Check, "Selected") }) else null,
        )
    Box {
        SpringIconButton({ open = true }) { Icon(Glyph.More, "More") }
        DropdownMenu(open, { open = false }) {
            lines.forEach { (key, label) -> Item("Only $label", Glyph.Sim, filter == key) { choose(if (filter == key) "" else key) } }
            Item("Spam and blocking", Glyph.Shield) { go(Screen(Page.Protection)) }
            Item("Call settings", Glyph.Sliders) { go(Screen(Page.Calling)) }
        }
    }
}

@Composable
private fun NoAccess(go: (Screen) -> Unit) {
    QuietPage(Glyph.Lock, "Chirl can’t see your calls", "Turn on call access and your history shows up here.") {
        BigButton("Turn on call access", Modifier.padding(top = 10.dp).width(IntrinsicSize.Max), height = 56.dp) { go(Screen(Page.Setup)) }
        Text("You can still dial from the keypad.", textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The people you call most, one tap away. */
@Composable
private fun Closest(state: AppState, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val people =
        remember(state.calls, state.people, state.prefs) {
            val starred = state.contacts.filter { it.favorite(state.prefs) }.map { it.id }.toSet()
            closest((state.calls as? Content.Ready)?.value.orEmpty(), System.currentTimeMillis(), starred)
                .mapNotNull(state.directory::person)
                .filter { it.preferred(state.prefs).isNotBlank() }
        }
    // One face alone is only a second copy of the row under it.
    if (people.size < 2) return
    FacePanel(
        people.map { person ->
            val name = shortName(person.name)
            Someone(name, "Call $name", { Face(person, it) }, { go(Screen(Page.Timeline, person.id)) }) {
                placeVoiceCall(context, person.preferred(state.prefs))
            }
        },
        "Open contact",
    )
}

/** "Missed twice, last at 12:32". What was missed is red, and its first words are strong. */
@Composable
internal fun saidWords(said: CallSaid): AnnotatedString {
    val red = MaterialTheme.colorScheme.error
    return buildAnnotatedString {
        if (said.strong.isEmpty()) append(said.rest)
        else
            withStyle(SpanStyle(red)) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(said.strong) }
                append(said.rest)
            }
    }
}

/** Calls you missed and did not return, and the ones that were kept quiet for you. */
private fun LazyListScope.waiting(book: CallBook, state: AppState, model: ConnectModel, go: (Screen) -> Unit, hold: (List<Interaction>) -> Unit) {
    if (book.waiting.isNotEmpty()) {
        item(key = "waiting", contentType = "day") { SectionHead("Not called back") }
        items(book.waiting, { "wait-" + it.first().id }, { "wait" }) { calls ->
            val call = calls.first()
            val context = LocalContext.current
            val person = state.directory.person(call.personId)
            val name = person?.name ?: displayNumber(call.number)
            val first = book.waiting.take(WITH_BUTTONS).any { it === calls }
            val now = System.currentTimeMillis()
            val between = remember(calls, state.events) { lastBetween(call, state.events, now, ZoneId.systemDefault()) }
            val said = saidWords(callSaid(calls, ZoneId.systemDefault(), LocalDate.now()))
            Column(moving()) {
                Wide {
                    ChirlRow(
                        AnnotatedString(name),
                        it,
                        buildAnnotatedString {
                            append(said)
                            if (between != null) append("\n" + between)
                        },
                        lead = { Face(person, number = call.number) },
                        trail = if (first) null else ({ RowCall("Call $name") { placeVoiceCall(context, call.number) } }),
                        hold = { hold(calls) },
                        holdLabel = "More actions",
                        lines = 3,
                    ) {
                        go(call.destination())
                    }
                }
                if (first)
                    Box(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) {
                        CallBackActions(call, person, model, go, "Call back")
                    }
            }
        }
    }
    if (book.silenced.isNotEmpty()) {
        item(key = "silenced-head", contentType = "day") { SectionHead("Silenced for you") }
        item(key = "silenced") {
            val last = book.silenced.maxOf { it.time }
            val count = book.silenced.size
            Wide {
                ChirlRow(
                    AnnotatedString(if (count == 1) "1 unknown number" else "$count unknown numbers"),
                    it,
                    AnnotatedString((if (count == 1) "It rang silently " else "They rang silently. Last ") + whenLabel(last).replaceFirstChar(Char::lowercase)),
                    lead = { QuietLead(Glyph.Shield) },
                    trail = { Onward() },
                ) {
                    go(Screen(Page.Protection))
                }
            }
        }
    }
}

private fun LazyListScope.history(
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    filter: String,
    book: CallBook,
    hold: (List<Interaction>) -> Unit,
) {
    when (state.calls) {
        is Content.Ready -> {
            if (book.days.isEmpty() && (filter != "missed" || book.waiting.isEmpty() && book.silenced.isEmpty()))
                item(key = "none") {
                    if (filter == "missed") EmptyState(Art.Cradle, "No missed calls", "You have called everyone back.")
                    else EmptyState(Art.Cradle, "No calls with this SIM")
                }
            book.days.forEach { (day, list) ->
                item(key = "day-$day", contentType = "day") { SectionHead(day) }
                items(list, { it.first().id }, { "call" }) { calls -> Box(moving()) { CallRow(calls, state, go) { hold(calls) } } }
            }
        }
        Content.Loading -> item { WaitingRows() }
        Content.Empty -> item { EmptyState(Art.Cradle, "No recent calls", "Your calls show up here.") }
        Content.Retry -> item { Failed("Couldn’t read call history", model::retry, "Check phone access in Setup.") }
        // The keypad stands over the page that explains this.
        is Content.Denied -> Unit
    }
}

/** Calls in a row with the same person and kind share one line. */
internal fun callGroups(calls: List<Interaction>): List<List<Interaction>> {
    val groups = ArrayList<MutableList<Interaction>>()
    for (call in calls) {
        val last = groups.lastOrNull()?.first()
        if (
            last != null &&
                call.address.isNotEmpty() &&
                last.address == call.address &&
                last.label.substringBefore(" /") == call.label.substringBefore(" /") &&
                callDay(last.timestamp) == callDay(call.timestamp)
        )
            groups.last() += call
        else groups += mutableListOf(call)
    }
    return groups
}

private fun callDay(time: Long): String = day(dayOf(time))

/** Calls with one person, wherever a list shows them. [today] is for a list without days. */
@Composable
internal fun CallRow(calls: List<Interaction>, state: AppState, go: (Screen) -> Unit, today: LocalDate? = null, hold: () -> Unit) {
    val context = LocalContext.current
    val call = calls.first()
    val person = state.directory.person(call.personId)
    val name = person?.name ?: if (call.number.isBlank()) "Private caller" else displayNumber(call.number)
    Wide {
        ChirlRow(
            AnnotatedString(name),
            it,
            saidWords(callSaid(calls, ZoneId.systemDefault(), today, always = today != null)),
            mark = callIcon(call),
            lead = { Face(person, number = call.number) },
            trail = if (call.number.isBlank()) null else ({ RowCall("Call $name") { placeVoiceCall(context, call.number) } }),
            hold = hold,
            holdLabel = "More actions",
            alert = call.missed,
        ) {
            if (call.number.isNotBlank() || person != null) go(call.destination()) else hold()
        }
    }
}

/** What a long press on a call shows. */
@Composable
internal fun CallMenu(calls: List<Interaction>, state: AppState, model: ConnectModel, go: (Screen) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val call = calls.first()
    val person = state.directory.person(call.personId)
    val name = person?.name ?: if (call.number.isBlank()) "Private caller" else displayNumber(call.number)
    var blocking by remember { mutableStateOf(false) }
    if (blocking) {
        BlockDialog(name, close) {
            close()
            model.block(call.number, true)
        }
        return
    }
    @Composable
    fun Item(icon: ImageVector, title: String, danger: Boolean = false, act: () -> Unit) =
        SheetRow(icon, title, danger) {
            close()
            act()
        }
    ChirlSheet(name, close, callSaid(calls, ZoneId.systemDefault(), LocalDate.now()).words) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (call.number.isNotBlank()) {
                Item(Glyph.Message, "Message") { go(Screen(Page.Chat, call.number)) }
                if (person == null) Item(Glyph.AddPerson, "Save as contact") { go(Screen(Page.NewNumber, call.number)) }
                Item(Glyph.Bell, "Remind me to call") { go(Screen(Page.Reminder, call.personId.ifEmpty { call.number }, "call:" + call.id)) }
                Item(Glyph.Copy, "Copy number") {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Phone number", call.number))
                }
            }
            Item(Glyph.Bin, if (calls.size == 1) "Delete call" else "Delete ${calls.size} calls") {
                model.deleteCalls(calls.map { it.id }) {
                    if (!it) Toast.makeText(context, "Couldn’t delete. Check phone access in Setup.", Toast.LENGTH_LONG).show()
                }
            }
            if (call.number.isNotBlank()) {
                if (state.directory.blocked(call.number)) Item(Glyph.Block, "Unblock") { model.block(call.number, false) }
                // Blocking asks first, so the sheet gives way to the question.
                else SheetRow(Glyph.Block, "Block", danger = true) { blocking = true }
            }
        }
    }
}
