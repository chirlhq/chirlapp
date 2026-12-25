@file:Suppress("DEPRECATION")

package app.chirl.phone

import app.chirl.look.*
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.sp
import android.telecom.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState

/**
 * The SIM for calls, kept until it is changed. Hidden with one SIM. With [numbers] it is the choice
 * for that person only.
 */
@Composable
internal fun LinePicker(
    state: AppState,
    change: ((Preferences) -> Preferences) -> Unit,
    numbers: List<String> = emptyList(),
    compact: Boolean = false,
    ink: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
) {
    val context = LocalContext.current
    val lines = remember(state.grants) { accounts(context).map { it.key to lineLabel(context, it) } }
    if (lines.size < 2) return
    var expanded by remember { mutableStateOf(false) }
    val keys = numbers.map(::addressKey)
    val current =
        if (keys.isEmpty()) state.prefs?.callLine.orEmpty()
        else keys.firstNotNullOfOrNull { state.prefs?.callLines?.get(it) }.orEmpty()
    val automatic = if (keys.isEmpty()) "Android’s choice" else "Same as other calls"
    val options = listOf("" to "Auto SIM") + lines + (ASK to "Ask")
    Box {
        if (compact) {
            val label = options.find { it.first == current }?.second ?: "Choose SIM"
            FilledTonalIconButton({ expanded = true }) {
                Icon(Glyph.Sim, "Choose SIM, $label")
            }
        } else TextButton({ expanded = true }, contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.textButtonColors(contentColor = ink)) {
            Text(
                options.find { it.first == current }?.second ?: "Choose SIM",
                Modifier.widthIn(max = 88.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Glyph.Down, "Choose SIM")
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (key, label) ->
                DropdownMenuItem(
                    { Text(if (key == ASK) "Ask each time" else if (key == "") automatic else label) },
                    {
                        change {
                            when {
                                keys.isEmpty() -> it.copy(callLine = key)
                                key.isEmpty() -> it.copy(callLines = it.callLines - keys.toSet())
                                else -> it.copy(callLines = it.callLines + keys.map { k -> k to key })
                            }
                        }
                        expanded = false
                    },
                    trailingIcon = { if (key == current) Icon(Glyph.Check, "Selected") },
                )
            }
        }
    }
}

/** The call that was minimized, folded into its clock at the top of every page. */
@Composable
fun OngoingCall() {
    val context = LocalContext.current
    CallRegistry.revision
    val call = CallRegistry.current
    // The last words stay while the pill folds away.
    var title by remember { mutableStateOf("") }
    var seconds by remember { mutableLongStateOf(0L) }
    val state = call?.state
    if (call != null) title = call.title()
    LaunchedEffect(call, state) {
        while (call != null && state == Call.STATE_ACTIVE) {
            seconds = ((System.currentTimeMillis() - call.details.connectTimeMillis) / 1000).coerceAtLeast(0)
            kotlinx.coroutines.delay(1000)
        }
    }
    val still = LocalReducedMotion.current
    AnimatedVisibility(
        call != null,
        enter = if (still) EnterTransition.None else expandVertically(Springs.drop()) + scaleIn(Springs.shrink(), .6f) + fadeIn(tween(120)),
        exit = if (still) ExitTransition.None else shrinkVertically(Springs.shrink()) + fadeOut(tween(140)),
    ) {
        val colors = MaterialTheme.colorScheme
        val touches = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), Alignment.Center) {
            Surface(
                { openCall(context) },
                Modifier.squish(touches, .94f).semantics { contentDescription = "Return to call with $title" },
                shape = CircleShape,
                color = colors.primary,
                contentColor = colors.onPrimary,
                interactionSource = touches,
            ) {
                Row(
                    Modifier.heightIn(min = 48.dp).padding(horizontal = 20.dp),
                    Arrangement.spacedBy(10.dp),
                    Alignment.CenterVertically,
                ) {
                    Icon(Glyph.Phone, null, Modifier.size(20.dp))
                    Text(title, Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    Text(
                        when (state) {
                            Call.STATE_HOLDING -> "On hold"
                            Call.STATE_RINGING -> "Ringing"
                            Call.STATE_ACTIVE, null -> callTime(seconds)
                            else -> "Calling"
                        },
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp, fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
    }
}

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
    val filter by model.places.callFilter.collectAsStateWithLifecycle()
    val lines =
        remember(state.grants) { accounts(context).map { it.key to lineLabel(context, it) } }
    // Comes with the access already given, so Android answers without asking anyone.
    val writing =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) {
            model.seenCalls()
        }
    val inSight = LocalPageActive.current
    LaunchedEffect(state.calls, inSight) {
        // This page also stands ready beside the others. Only looking at it makes a call seen.
        if (!inSight) return@LaunchedEffect
        if ((state.calls as? Content.Ready)?.value?.any { it.unread } != true) return@LaunchedEffect
        val allowed =
            context.checkSelfPermission(android.Manifest.permission.WRITE_CALL_LOG) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        if (allowed) model.seenCalls()
        else writing.launch(android.Manifest.permission.WRITE_CALL_LOG)
    }
    var open by rememberSaveable { mutableStateOf(false) }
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
    val active = LocalPageActive.current
    BackHandler(open && active, ::close)
    LaunchedEffect(open, active) { covering(open && active) }
    DisposableEffect(Unit) { onDispose { covering(false) } }
    val still = LocalReducedMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Roomy keys, but the list they filter keeps about a third.
        val key = ((maxHeight * .78f - 246.dp) / 4).coerceIn(48.dp, 74.dp)
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                // Held above the keypad's matches, so clearing the digits finds the list where it was.
                val list = rememberKeptList(model.places, "calls.$filter", state.calls is Content.Ready)
                val groups =
                    remember(state.calls, filter) {
                        val calls = (state.calls as? Content.Ready)?.value.orEmpty()
                        callGroups(calls.filter { filter.isEmpty() || (if (filter == "missed") it.missed else it.via == filter) })
                            .groupBy { callDay(it.first().timestamp) }
                            .toList()
                    }
                val missed =
                    remember(state.calls) {
                        val week = System.currentTimeMillis() - 7 * 24 * 3_600_000L
                        (state.calls as? Content.Ready)?.value.orEmpty().count { it.missed && it.timestamp > week }
                    }
                if (open)
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FilledIconButton(
                            ::close,
                            Modifier.size(48.dp),
                            colors =
                                IconButtonDefaults.filledIconButtonColors(
                                    MaterialTheme.colorScheme.surfaceContainer,
                                    MaterialTheme.colorScheme.onSurface,
                                ),
                        ) {
                            Icon(Glyph.Down, "Hide keypad")
                        }
                        Text(
                            "Keypad",
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 32.sp),
                        )
                    }
                ListWithAction("Keypad", Glyph.Dial, { open = true }, show = false) {
                    room ->
                    if (open && typed.number.isNotEmpty()) Matches(state, typed, { go(Screen(Page.Timeline, it.id)) }) { go(Screen(Page.NewNumber, it)) }
                    else
                        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = room) {
                            // Pinned under the header, like the lanes in Messages.
                            if (!open) stickyHeader(key = "filters", contentType = "filters") {
                                PickRow(
                                    Modifier.background(MaterialTheme.colorScheme.background)
                                        .padding(vertical = 8.dp)
                                ) {
                                    val filters =
                                        listOf("" to "All", "missed" to "Missed") +
                                            if (lines.size > 1) lines else emptyList()
                                    filters.forEach { (key, label) ->
                                        PickChip(label, filter == key, if (key == "missed") missed else 0, "this week") {
                                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                            model.places.callFilter(key)
                                        }
                                    }
                                }
                            }
                            history(state, model, go, filter, groups)
                        }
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

private fun LazyListScope.history(
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    filter: String,
    days: List<Pair<String, List<List<Interaction>>>>,
) {
    when (state.calls) {
        is Content.Ready -> {
            if (days.isEmpty()) item { EmptyState(
                        Art.Cradle,
                        if (filter == "missed") "No missed calls" else "No calls with this SIM",
                    ) }
            days.forEach { (day, list) ->
                item(key = "day-$day", contentType = "day") {
                    Text(
                        day,
                        Modifier.padding(start = 6.dp, top = 12.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                itemsIndexed(list, { _, it -> it.first().id }, { _, _ -> "call" }) { i, calls ->
                    ListRow(i, list.size, if (LocalReducedMotion.current) Modifier else Modifier.animateItem()) {
                        CallRow(calls, state, model, go)
                    }
                }
            }
        }
        Content.Loading -> item { Loading() }
        Content.Empty -> item { EmptyState(Art.Cradle, "No recent calls") }
        Content.Retry -> item { Failed("Couldn’t read call history", model::retry, "Check phone access in Setup.") }
        is Content.Denied ->
            item {
                EmptyState(
                    Art.Cradle,
                    "Call history is off",
                    "Choose Chirl as your phone app to see call history here. You can still use the keypad.",
                ) {
                    TextButton({ go(Screen(Page.Setup)) }) { Text("Review phone access") }
                }
            }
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

@Composable
private fun CallRow(
    calls: List<Interaction>,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val call = calls.first()
    val person = state.directory.person(call.personId)
    val kind = call.label.substringBefore(" /")
    val tint = if (call.missed) colors.error else colors.onSurfaceVariant
    val name = person?.name ?: call.number.ifBlank { "Private caller" }
    val blocked = state.directory.blocked(call.number)
    var menu by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf(false) }
    if (blocking)
        BlockDialog(name, { blocking = false }) {
            blocking = false
            model.block(call.number, true)
        }
    Box {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(
                    onLongClickLabel = "More actions",
                    onLongClick = { menu = true },
                ) {
                    if (call.number.isNotBlank() || person != null) go(call.destination()) else menu = true
                }
                .heightIn(min = 72.dp)
                .padding(start = 14.dp, end = if (call.number.isNotBlank()) 4.dp else 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Face(person, number = call.number)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                CallMenu(menu, call, blocked, { menu = false }, { blocking = true }, model, go, calls)
                Text(
                    name + if (calls.size > 1) " (${calls.size})" else "",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(callIcon(call), null, Modifier.size(17.dp), tint = tint)
                    val talked = talkSeconds(kind)
                    val what =
                        when {
                            talked == null -> if (kind.startsWith("Outgoing")) callWords(kind) else kind.removeSuffix(" call")
                            talked >= 60 -> "${(talked + 30) / 60} min"
                            else -> "$talked sec"
                        } + if (talked != null && "video" in kind) ", video" else ""
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(tint, fontWeight = if (call.missed) FontWeight.SemiBold else null)) {
                                append(what)
                            }
                            append(", " + call.time)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (call.number.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                RowCall("Call $name") { placeVoiceCall(context, call.number) }
            }
        }
    }
}

@Composable
private fun CallMenu(
    open: Boolean,
    call: Interaction,
    blocked: Boolean,
    close: () -> Unit,
    block: () -> Unit,
    model: ConnectModel,
    go: (Screen) -> Unit,
    calls: List<Interaction>,
) {
    val context = LocalContext.current
    @Composable
    fun Item(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, tap: () -> Unit) =
        DropdownMenuItem(
            { Text(text) },
            {
                close()
                tap()
            },
            leadingIcon = { Icon(icon, null) },
        )
    DropdownMenu(open, close) {
        if (call.number.isNotBlank()) {
            Item(Glyph.Message, "Message") { go(Screen(Page.Chat, call.number)) }
            Item(Glyph.Copy, "Copy number") {
                context
                    .getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(
                        android.content.ClipData.newPlainText("Phone number", call.number)
                    )
            }
            if (call.personId.isEmpty())
                Item(Glyph.AddPerson, "Add contact") {
                    go(Screen(Page.NewNumber, call.number))
                }
            if (blocked) Item(Glyph.Block, "Unblock") { model.block(call.number, false) }
            else Item(Glyph.Block, "Block", block)
        }
        Item(
            Glyph.Bin,
            if (calls.size == 1) "Delete call" else "Delete ${calls.size} calls",
        ) {
            model.deleteCalls(calls.map { it.id }) {
                if (!it)
                    android.widget.Toast.makeText(
                            context,
                            "Couldn’t delete. Check phone access in Setup.",
                            android.widget.Toast.LENGTH_LONG,
                        )
                        .show()
            }
        }
    }
}
