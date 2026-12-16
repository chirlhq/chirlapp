@file:Suppress("DEPRECATION")

package dev.connect.app.phone

import android.telecom.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import dev.connect.app.*
import kotlinx.coroutines.delay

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
        Text("Return to call / " + call.caption(), maxLines = 1)
    }
}

@Composable
private fun Keys(onKey: (Char) -> Unit) {
    listOf("123", "456", "789", "*0#").forEach { digits ->
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            digits.forEach { digit ->
                SpringTonalButton({ onKey(digit) }, Modifier.weight(1f).heightIn(min = 54.dp)) {
                    Text(digit.toString(), fontSize = 24.sp)
                }
            }
        }
    }
}

@Composable
fun CallsScreen(state: AppState, go: (Screen) -> Unit, initialNumber: String? = null) {
    val context = LocalContext.current
    if (initialNumber != null) {
        var number by rememberSaveable { mutableStateOf(initialNumber.orEmpty()) }
        PageColumn {
            LinePicker()
            OutlinedTextField(
                number,
                { number = it },
                Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                label = { Text("Phone number") },
                trailingIcon = {
                    SpringIconButton({ number = number.dropLast(1) }) {
                        Icon(Icons.Outlined.Backspace, "Delete digit")
                    }
                },
            )
            Keys { number += it }
            SpringButton(
                { placeVoiceCall(context, number) },
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                enabled = number.isNotBlank(),
            ) {
                Icon(Icons.Outlined.Phone, null)
                Spacer(Modifier.width(8.dp))
                Text("Call")
            }
            TextButton({ go(Screen(Page.NewNumber, number)) }, enabled = number.isNotBlank()) {
                Text("Save number")
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Recent calls", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            LinePicker()
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 16.dp)) {
            when (val calls = state.calls) {
                is Content.Ready ->
                    items(calls.value, key = { it.id }) { event ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { EventRow(event, state, go) }
                            if (event.number.isNotBlank())
                                SpringTonalIconButton({ placeVoiceCall(context, event.number) }) {
                                    Icon(Icons.Outlined.Phone, "Call back")
                                }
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

@Composable
fun VoiceScreen(call: Call, revision: Int, minimize: () -> Unit) {
    val context = LocalContext.current
    val service = CallRegistry.service
    val status = remember(revision, call) { call.state }
    val ringing = status == Call.STATE_RINGING
    val audio = CallRegistry.audio ?: service?.callAudioState
    val muted = audio?.isMuted == true
    val held = status == Call.STATE_HOLDING
    var keys by remember(call) { mutableStateOf(false) }
    var routes by remember(call) { mutableStateOf(false) }
    var replies by remember(call) { mutableStateOf(false) }
    var elapsed by remember(call) { mutableLongStateOf(0L) }
    LaunchedEffect(status, call) {
        while (status == Call.STATE_ACTIVE || status == Call.STATE_HOLDING) {
            elapsed =
                ((System.currentTimeMillis() - call.details.connectTimeMillis) / 1000)
                    .coerceAtLeast(0)
            delay(1000)
        }
    }
    val title =
        when (status) {
            Call.STATE_RINGING -> "Incoming call"
            Call.STATE_ACTIVE -> "%02d:%02d".format(elapsed / 60, elapsed % 60)
            Call.STATE_HOLDING -> "On hold"
            Call.STATE_DISCONNECTING -> "Ending call"
            Call.STATE_SELECT_PHONE_ACCOUNT -> "Choose a SIM"
            else -> "Calling…"
        }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().padding(20.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(minimize) { Icon(Icons.Outlined.KeyboardArrowDown, "Minimize") }
                Text(
                    title,
                    Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.width(48.dp))
            }
            Spacer(Modifier.height(24.dp))
            Text(call.caption(), fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
            if (call.caption() != call.number()) Text(call.number())
            Spacer(Modifier.height(20.dp))
            if (keys && !ringing) Keys(CallRegistry::sendDtmf)
            else
                Box(
                    Modifier.size(if (ringing) 188.dp else 138.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Person, null, Modifier.size(70.dp))
                    PipFace(Modifier.align(Alignment.BottomEnd).size(66.dp))
                }
            Spacer(Modifier.height(28.dp))
            if (ringing) {
                if (call.details.can(Call.Details.CAPABILITY_RESPOND_VIA_TEXT)) {
                    TextButton({ replies = !replies }) { Text("Reply with text") }
                    if (replies)
                        listOf("I'll call you back.", "Can you text me?").forEach { reply ->
                            OutlinedButton({ call.reject(true, reply) }) { Text(reply) }
                        }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(
                        { call.reject(false, null) },
                        Modifier.weight(1f).heightIn(min = 68.dp),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            ),
                    ) {
                        Text("Decline")
                    }
                    Button(
                        { call.answer(VideoProfile.STATE_AUDIO_ONLY) },
                        Modifier.weight(1f).heightIn(min = 68.dp),
                    ) {
                        Text("Answer")
                    }
                }
            } else {
                if (status == Call.STATE_SELECT_PHONE_ACCOUNT)
                    accounts(context).forEach { line ->
                        Button({ call.phoneAccountSelected(line, false) }) {
                            Text(
                                context
                                    .getSystemService(TelecomManager::class.java)
                                    .getPhoneAccount(line)
                                    ?.label
                                    ?.toString() ?: "SIM"
                            )
                        }
                    }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Control(
                        if (muted) "Unmute" else "Mute",
                        if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                    ) {
                        service?.setMuted(!muted)
                    }
                    Control(if (keys) "Hide keys" else "Keypad", Icons.Outlined.Dialpad) {
                        keys = !keys
                    }
                    Control("Audio", Icons.Outlined.VolumeUp) { routes = !routes }
                }
                if (routes)
                    listOf(
                            CallAudioState.ROUTE_SPEAKER to "Speaker",
                            CallAudioState.ROUTE_EARPIECE to "Phone",
                            CallAudioState.ROUTE_BLUETOOTH to "Bluetooth",
                            CallAudioState.ROUTE_WIRED_HEADSET to "Headset",
                        )
                        .forEach { (route, label) ->
                            if (((audio?.supportedRouteMask ?: 0) and route) != 0)
                                TextButton({
                                    service?.setAudioRoute(route)
                                    routes = false
                                }) {
                                    Text(label + if (audio?.route == route) " ✓" else "")
                                }
                        }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (call.details.can(Call.Details.CAPABILITY_HOLD))
                        Control(if (held) "Resume" else "Hold", Icons.Outlined.Pause) {
                            if (held) call.unhold() else call.hold()
                        }
                    CallRegistry.other?.let { other ->
                        if (other.state == Call.STATE_HOLDING)
                            Control("Swap", Icons.Outlined.SwapHoriz) { other.unhold() }
                    }
                    Control("Minimize", Icons.Outlined.KeyboardArrowDown, minimize)
                }
                Spacer(Modifier.height(22.dp))
                Button(
                    { call.disconnect() },
                    Modifier.fillMaxWidth().heightIn(min = 60.dp),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        ),
                ) {
                    Icon(Icons.Outlined.CallEnd, null)
                    Spacer(Modifier.width(8.dp))
                    Text("End call")
                }
            }
        }
    }
}

@Composable
private fun Control(title: String, icon: ImageVector, tap: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(vertical = 6.dp),
    ) {
        FilledTonalIconButton(tap, Modifier.size(56.dp)) { Icon(icon, title) }
        Text(title, style = MaterialTheme.typography.labelMedium)
    }
}
