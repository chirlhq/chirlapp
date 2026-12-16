@file:Suppress("DEPRECATION")

package dev.connect.app.phone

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
import dev.connect.app.*
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState

@Composable
fun LinePicker() {
    val context = LocalContext.current
    val manager = context.getSystemService(TelecomManager::class.java)
    val lines = accounts(context)
    if (lines.size < 2) return
    var expanded by remember { mutableStateOf(false) }
    fun label(line: PhoneAccountHandle?) =
        line?.let { manager.getPhoneAccount(it)?.label?.toString() } ?: "System SIM"
    Box {
        TextButton({ expanded = true }) {
            Text(label(CallRegistry.line))
            Icon(Icons.Outlined.KeyboardArrowDown, null)
        }
        DropdownMenu(expanded, { expanded = false }) {
            (listOf<PhoneAccountHandle?>(null) + lines).forEach { line ->
                DropdownMenuItem(
                    { Text(label(line)) },
                    {
                        CallRegistry.line = line
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
fun OngoingCall() {
    val context = LocalContext.current
    val call = CallRegistry.current ?: return
    SpringTonalButton({ openCall(context) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Icon(Icons.Outlined.Phone, null)
        Spacer(Modifier.width(8.dp))
        Text("Return to call · " + call.title(), maxLines = 1)
    }
}

/** [dial] opens the keypad with a number from elsewhere, and [dialled] says it was taken. */
@Composable
fun CallsScreen(
    state: AppState,
    go: (Screen) -> Unit,
    dial: String? = null,
    dialled: () -> Unit = {},
    /** Tells the app to make room for the keypad. */
    covering: (Boolean) -> Unit = {},
) {
    var missedOnly by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf(false) }
    val typed = rememberDialled()
    LaunchedEffect(dial) {
        if (dial != null) {
            typed.fill(dial)
            open = true
            dialled()
        }
    }
    fun close() {
        open = false
        typed.clear()
    }
    BackHandler(open, ::close)
    LaunchedEffect(open) { covering(open) }
    DisposableEffect(Unit) { onDispose { covering(false) } }
    val still = LocalReducedMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Roomy keys, but the list they filter keeps about a third.
        val key = ((maxHeight * .67f - 187.dp) / 4).coerceIn(44.dp, 60.dp)
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                ListWithAction("Keypad", Icons.Outlined.Dialpad, { open = true }, show = !open) {
                    room ->
                    if (open && typed.number.isNotEmpty()) Matches(state, typed) { go(Screen(Page.NewNumber, it)) }
                    else
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
                            item {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilterChip(
                                        !missedOnly,
                                        { missedOnly = false },
                                        { Text("All") },
                                    )
                                    FilterChip(
                                        missedOnly,
                                        { missedOnly = true },
                                        { Text("Missed") },
                                    )
                                    Spacer(Modifier.weight(1f))
                                    if (!open) LinePicker()
                                }
                            }
                            history(state, go, missedOnly)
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
                DialPanel(state, typed, key, ::close)
            }
        }
    }
}

private fun LazyListScope.history(state: AppState, go: (Screen) -> Unit, missedOnly: Boolean) {
    when (val calls = state.calls) {
        is Content.Ready -> {
            val groups = callGroups(calls.value.filter { !missedOnly || it.missed })
            if (groups.isEmpty()) item { EmptyState(Art.Cradle, "No missed calls") }
            groups.groupBy { callDay(it.first().timestamp) }.forEach { (day, list) ->
                item {
                    Text(
                        day,
                        Modifier.padding(top = 8.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(list, key = { it.first().id }) { CallRow(it, state, go) }
            }
        }
        Content.Loading -> item { CircularProgressIndicator() }
        Content.Empty -> item { EmptyState(Art.Cradle, "No recent calls") }
        Content.Retry ->
            item {
                EmptyState(
                    Art.Unplugged,
                    "Couldn’t read call history",
                    "Check phone access in Setup.",
                )
            }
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

private fun callDay(time: Long): String {
    val date =
        java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    return when (date) {
        java.time.LocalDate.now() -> "Today"
        java.time.LocalDate.now().minusDays(1) -> "Yesterday"
        else -> date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}

@Composable
private fun CallRow(calls: List<Interaction>, state: AppState, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val call = calls.first()
    val person = state.contacts.firstOrNull { it.id == call.personId }
    val kind = call.label.substringBefore(" /")
    val tint = if (call.missed) colors.error else colors.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = call.number.isNotBlank() || person != null) { go(call.destination()) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        dev.connect.app.chat.Avatar(person)
        Column(Modifier.weight(1f)) {
            Text(
                (person?.name ?: call.number.ifBlank { "Private caller" }) +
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
                        if (it.isBlank()) "" else " ·" + it.replace(" 0m ", " ")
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
