package dev.connect.app.phone

import android.content.Context
import android.net.Uri
import android.provider.CallLog.Calls
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.connect.app.*
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Removes calls from Android's shared history, or all of them when [ids] is null. */
suspend fun deleteCalls(context: Context, ids: List<Long>?): Boolean =
    withContext(Dispatchers.IO) {
        try {
            if (ids == null) context.contentResolver.delete(Calls.CONTENT_URI, null, null)
            else
                // Android limits how long one request can be.
                ids.chunked(200).forEach {
                    context.contentResolver.delete(
                        Calls.CONTENT_URI,
                        Calls._ID + " IN (" + it.joinToString(",") + ")",
                        null,
                    )
                }
            true
        } catch (_: SecurityException) {
            false
        }
    }

fun callVoicemail(context: Context) =
    try {
        context
            .getSystemService(android.telecom.TelecomManager::class.java)
            .placeCall(Uri.fromParts("voicemail", "", null), android.os.Bundle())
    } catch (_: SecurityException) {
        launchExternal(
            context,
            android.content.Intent(
                android.content.Intent.ACTION_DIAL,
                Uri.fromParts("voicemail", "", null),
            ),
        )
    }

/** Choosing a SIM, as a list where the current choice is marked. */
@Composable
internal fun LineChoices(
    current: String,
    first: Pair<String, String>,
    choose: (String) -> Unit,
) {
    val context = LocalContext.current
    val lines = remember { accounts(context).map { it.key to lineLabel(context, it) } }
    Group {
        (listOf(first) + lines + (ASK to "Ask each time")).forEach { (key, label) ->
            ChoiceRow(label, current == key) { choose(key) }
        }
    }
}

@Composable
fun CallSettingsScreen(
    state: AppState,
    go: (Screen) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
) {
    val context = LocalContext.current
    val prefs = state.prefs ?: return
    val lines = remember(state.grants) { accounts(context) }
    PageColumn {
        if (lines.size > 1) {
            SmallTitle("SIM for calls")
            LineChoices(prefs.callLine, "" to "Android’s choice") { key ->
                change { it.copy(callLine = key) }
            }
            Text(
                "You can pick another SIM for one person in their contact details.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Group {
            MenuRow(
                Icons.Outlined.Dialpad,
                "Speed dial",
                if (prefs.speedDial.isEmpty()) "Hold a key to call someone"
                else "Keys " + prefs.speedDial.keys.sorted().joinToString(", "),
            ) {
                go(Screen(Page.SpeedDial))
            }
            MenuRow(Icons.Outlined.Voicemail, "Voicemail", "Or hold 1 on the keypad") {
                callVoicemail(context)
            }
            MenuRow(
                Icons.Outlined.Mic,
                "Recordings",
                if (dev.connect.app.recording.CallRecorder.supported(context)) "Calls you recorded"
                else "Keep audio files with a person",
            ) {
                go(Screen(Page.Recordings))
            }
            MenuRow(Icons.Outlined.Shield, "Spam & blocking", "") { go(Screen(Page.Protection)) }
            MenuRow(
                Icons.Outlined.Videocam,
                "Video calls",
                if (remember(state.grants) { videoLines(context) }.isEmpty())
                    "Your SIM doesn’t offer them"
                else "Available with your SIM",
            )
            MenuRow(Icons.Outlined.Tune, "Forwarding and call waiting", "Set by your carrier") {
                launchExternal(
                    context,
                    android.content.Intent(
                        android.telecom.TelecomManager.ACTION_SHOW_CALL_SETTINGS
                    ),
                )
            }
        }
    }
}

@Composable
fun SpeedDialScreen(state: AppState, change: ((Preferences) -> Preferences) -> Unit) {
    val prefs = state.prefs ?: return
    var key by remember { mutableStateOf<String?>(null) }
    PageColumn {
        Text(
            "Hold a key on the keypad to call the person behind it.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Group {
            ('2'..'9').map(Char::toString).forEach { digit ->
                val number = prefs.speedDial[digit]
                val person =
                    number?.let { n -> state.contacts.find { p -> p.numbers.any { matchNumber(it, n) } } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        MenuRowWithText(digit, person?.name ?: number ?: "Not set", if (person != null) number.orEmpty() else "") {
                            key = digit
                        }
                    }
                    if (number != null)
                        SpringIconButton({ change { it.copy(speedDial = it.speedDial - digit) } }) {
                            Icon(Icons.Outlined.Close, "Clear key $digit")
                        }
                }
            }
        }
    }
    key?.let { digit ->
        PersonPicker(state, "Key $digit", { key = null }) { _, number ->
            change { it.copy(speedDial = it.speedDial + (digit to number)) }
            key = null
        }
    }
}

@Composable
fun ProtectionScreen(
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
) {
    val prefs = state.prefs ?: return
    val context = LocalContext.current
    val ready = state.grants[Access.Phone] == Grant.Ready
    val silenced by
        produceState(emptyList<SilencedCall>(), state.calls) {
            value =
                try {
                    SilencedCalls(context).load()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
        }
    val blocked = state.blocked.orEmpty()
    val suspects =
        remember(state.calls, state.messages, prefs.trusted, blocked) {
            val calls = (state.calls as? Content.Ready)?.value.orEmpty()
            val texted =
                (state.messages as? Content.Ready)
                    ?.value
                    .orEmpty()
                    .filter { !it.incoming }
                    .map { it.address }
                    .toSet()
            suspects(
                calls,
                System.currentTimeMillis(),
                prefs.trusted + blocked.map(::addressKey),
                texted,
            )
        }
    var adding by remember { mutableStateOf(false) }
    PageColumn {
        if (!ready)
            Group {
                MenuRow(
                    Icons.Outlined.Phone,
                    "Make Chirl your phone app",
                    "Android lets only the phone app silence and block calls",
                ) {
                    go(Screen(Page.Setup))
                }
            }
        Group {
            SwitchRow(
                Icons.Outlined.Shield,
                "Filter suspected spam",
                "Silences numbers that the network reports as forged",
                prefs.filterSpam,
                ready,
            ) { on ->
                model.change { it.copy(filterSpam = on) }
            }
            SwitchRow(
                Icons.Outlined.PersonOff,
                "Silence unknown callers",
                "Anyone who isn’t in your contacts",
                prefs.silenceUnknown,
                ready,
            ) { on ->
                model.change { it.copy(silenceUnknown = on) }
            }
            SwitchRow(
                Icons.Outlined.VisibilityOff,
                "Silence hidden numbers",
                "Callers who don’t show their number",
                prefs.silencePrivate,
                ready,
            ) { on ->
                model.change { it.copy(silencePrivate = on) }
            }
        }
        Text(
            "Silenced calls don’t ring. You still find them in Calls.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (suspects.isNotEmpty()) {
            SmallTitle("Review")
            Group {
                suspects.take(10).forEach { (address, count) ->
                    Column(Modifier.padding(bottom = 8.dp)) {
                        MenuRow(
                            Icons.AutoMirrored.Outlined.Message,
                            address,
                            "$count calls in two weeks, none answered",
                        ) {
                            go(Screen(Page.Unknown, address))
                        }
                        Row(
                            Modifier.padding(start = 46.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TextButton({ model.block(address, true) }) { Text("Block") }
                            TextButton({
                                model.change { it.copy(trusted = it.trusted + address) }
                            }) {
                                Text("Not spam")
                            }
                        }
                    }
                }
            }
        }
        if (silenced.isNotEmpty()) {
            SmallTitle("Recently silenced")
            Group {
                silenced.take(10).forEach { call ->
                    MenuRow(
                        Icons.Outlined.NotificationsOff,
                        call.number.ifBlank { "Private caller" },
                        call.why.reason + ", " + localTime(call.time, "d MMM HH:mm"),
                        if (call.number.isBlank()) null
                        else ({ go(Screen(Page.Unknown, call.number)) }),
                    )
                }
            }
        }
        SmallTitle("Blocked numbers")
        if (blocked.isEmpty())
            EmptyState(
                Art.Gate,
                "Nobody is blocked",
                "Blocked numbers can’t call or text you.",
            )
        else
            Group {
                blocked.forEach { number ->
                    val person =
                        state.contacts.find { p -> p.numbers.any { matchNumber(it, number) } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            MenuRow(
                                Icons.Outlined.Block,
                                person?.name ?: number,
                                if (person == null) "" else number,
                            )
                        }
                        TextButton({ model.block(number, false) }, Modifier.padding(end = 8.dp)) {
                            Text("Unblock")
                        }
                    }
                }
            }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        SpringTonalButton(
            { adding = true },
            Modifier.fillMaxWidth().heightIn(min = ACTION),
            enabled = state.blocked != null,
        ) {
            Text("Block a number")
        }
    }
    if (adding)
        PersonPicker(state, "Block a number", { adding = false }) { _, number ->
            adding = false
            model.block(number, true)
        }
}

/** Asks before blocking, because texts from the number are lost and not only hidden. */
@Composable
internal fun BlockDialog(name: String, dismiss: () -> Unit, block: () -> Unit) =
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Block $name?") },
        text = { Text("Calls and texts from this number won’t reach you. You can unblock it later.") },
        confirmButton = { TextButton(block) { Text("Block") } },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )

@Composable
private fun MenuRowWithText(key: String, title: String, detail: String, click: () -> Unit) =
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(Modifier.clickableRow(click))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            key,
            Modifier.width(24.dp),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            if (detail.isNotEmpty())
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
    }
