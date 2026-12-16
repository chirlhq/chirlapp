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
import dev.connect.app.*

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

@Composable
fun CallsScreen(state: AppState, go: (Screen) -> Unit, initialNumber: String? = null) {
    val context = LocalContext.current
    if (initialNumber != null) {
        Keypad(state, go, initialNumber)
        return
    }
    var missedOnly by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(!missedOnly, { missedOnly = false }, { Text("All") })
            FilterChip(missedOnly, { missedOnly = true }, { Text("Missed") })
            Spacer(Modifier.weight(1f))
            LinePicker()
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 16.dp)) {
            when (val calls = state.calls) {
                is Content.Ready -> {
                    val groups = callGroups(calls.value.filter { !missedOnly || it.missed })
                    if (groups.isEmpty()) item { Panel("No missed calls") }
                    groups.groupBy { callDay(it.first().timestamp) }.forEach { (day, list) ->
                        item {
                            Text(
                                day,
                                Modifier.padding(top = 12.dp, bottom = 4.dp),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        items(list, key = { it.first().id }) { CallRow(it, state, go) }
                    }
                }
                Content.Loading -> item { CircularProgressIndicator() }
                Content.Empty -> item { Panel("No recent calls") }
                Content.Retry ->
                    item { Text("Couldn’t read call history. Check phone access in Setup.") }
                is Content.Denied ->
                    item {
                        Panel(
                            "Choose Connect as your phone app to see call history here. You can still use the keypad."
                        )
                        TextButton({ go(Screen(Page.Setup)) }) { Text("Review phone access") }
                    }
            }
        }
        ActionTray {
            SpringButton({ go(Screen(Page.Dial)) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.Dialpad, null)
                Spacer(Modifier.width(8.dp))
                Text("Keypad")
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
            .padding(vertical = 10.dp),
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
            SpringTonalIconButton({ placeVoiceCall(context, call.number) }) {
                Icon(Icons.Outlined.Phone, "Call back")
            }
    }
}
