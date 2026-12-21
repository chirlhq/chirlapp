@file:Suppress("DEPRECATION")

package app.chirl.phone

import android.telecom.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallMissed
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.outlined.*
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
                Icon(Icons.Outlined.SimCard, "Choose SIM, $label")
            }
        } else TextButton({ expanded = true }) {
            Text(
                options.find { it.first == current }?.second ?: "Choose SIM",
                Modifier.widthIn(max = 88.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Outlined.KeyboardArrowDown, "Choose SIM")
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
                    trailingIcon = { if (key == current) Icon(Icons.Outlined.Check, "Selected") },
                )
            }
        }
    }
}

@Composable
fun OngoingCall() {
    val context = LocalContext.current
    val call = CallRegistry.current
    // The last title stays while the bar slides away.
    var title by remember { mutableStateOf("") }
    if (call != null) title = call.title()
    val still = LocalReducedMotion.current
    AnimatedVisibility(
        call != null,
        enter = if (still) EnterTransition.None else expandVertically(spring(.85f, 380f)) + fadeIn(tween(120)),
        exit = if (still) ExitTransition.None else shrinkVertically(tween(180)) + fadeOut(tween(140)),
    ) {
        SpringTonalButton({ openCall(context) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Icon(Icons.Outlined.Phone, null)
            Spacer(Modifier.width(8.dp))
            Text("Return to call with $title", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    LaunchedEffect(state.calls) {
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
            typed.fill(dial)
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
        val key = ((maxHeight * .82f - 208.dp) / 4).coerceIn(48.dp, 72.dp)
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
                ListWithAction("Keypad", Icons.Outlined.Dialpad, { open = true }, show = !open) {
                    room ->
                    if (open && typed.number.isNotEmpty()) Matches(state, typed, { go(Screen(Page.Timeline, it.id)) }) { go(Screen(Page.NewNumber, it)) }
                    else
                        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = room) {
                            // Pinned under the header, like the lanes in Messages.
                            stickyHeader(key = "filters", contentType = "filters") {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.background)
                                        .horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val filters =
                                        listOf("" to "All", "missed" to "Missed") +
                                            if (lines.size > 1) lines else emptyList()
                                    filters.forEach { (key, label) ->
                                        FilterChip(
                                            filter == key,
                                            {
                                                haptics.performHapticFeedback(
                                                    HapticFeedbackType.ContextClick
                                                )
                                                model.places.callFilter(key)
                                            },
                                            { Text(label) },
                                        )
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
                        Modifier.padding(top = 8.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(list, key = { it.first().id }, contentType = { "call" }) {
                    Box(if (LocalReducedMotion.current) Modifier else Modifier.animateItem()) { CallRow(it, state, model, go) }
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

private val dayFormat = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")

private fun callDay(time: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val date = java.time.Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    val today = java.time.LocalDate.now(zone)
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(dayFormat)
    }
}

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
                .clip(RoundedCornerShape(20.dp))
                .combinedClickable(
                    onLongClickLabel = "More actions",
                    onLongClick = { menu = true },
                ) {
                    if (call.number.isNotBlank() || person != null) go(call.destination()) else menu = true
                }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Face(person, number = call.number)
            Column(Modifier.weight(1f)) {
                CallMenu(menu, call, blocked, { menu = false }, { blocking = true }, model, go, calls)
                Text(
                    name +
                        if (calls.size > 1) " (${calls.size})" else "",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium,
                    color = if (call.missed) colors.error else colors.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        when {
                            call.missed -> Icons.AutoMirrored.Outlined.CallMissed
                            kind.startsWith("Outgoing") -> Icons.AutoMirrored.Outlined.CallMade
                            kind.startsWith("Incoming") -> Icons.AutoMirrored.Outlined.CallReceived
                            else -> Icons.Outlined.Block
                        },
                        null,
                        Modifier.size(16.dp),
                        tint = tint,
                    )
                    Text(
                        kind.removeSuffix(" call") + call.label.substringAfter(" /", "").let {
                            if (it.isBlank()) "" else " /" + it.replace(" 0m ", " ")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = tint,
                    )
                }
            }
            Text(call.time, style = MaterialTheme.typography.bodySmall)
            if (call.number.isNotBlank())
                RowCall("Call back") { placeVoiceCall(context, call.number) }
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
            Item(Icons.Outlined.ChatBubbleOutline, "Message") { go(Screen(Page.Chat, call.number)) }
            Item(Icons.Outlined.ContentCopy, "Copy number") {
                context
                    .getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(
                        android.content.ClipData.newPlainText("Phone number", call.number)
                    )
            }
            if (call.personId.isEmpty())
                Item(Icons.Outlined.PersonAdd, "Add contact") {
                    go(Screen(Page.NewNumber, call.number))
                }
            if (blocked) Item(Icons.Outlined.Block, "Unblock") { model.block(call.number, false) }
            else Item(Icons.Outlined.Block, "Block", block)
        }
        Item(
            Icons.Outlined.Delete,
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
