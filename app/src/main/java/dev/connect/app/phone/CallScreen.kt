@file:Suppress("DEPRECATION")
@file:OptIn(ExperimentalMaterial3Api::class)

package dev.connect.app.phone

import android.telecom.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.connect.app.recording.CallRecorder
import dev.connect.app.recording.Consent
import dev.connect.app.*
import kotlinx.coroutines.delay

private val REPLIES = listOf("I’ll call you back.", "Can you text me?", "I’m in a meeting.", "On my way.")

internal fun callTime(seconds: Long): String =
    if (seconds < 3600) "%02d:%02d".format(seconds / 60, seconds % 60)
    else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)

@Composable
fun VoiceScreen(call: Call, revision: Int, showPip: Boolean, minimize: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val service = CallRegistry.service
    val link = CallRegistry.videos[call]
    val status = remember(revision, call) { call.state }
    val ringing = status == Call.STATE_RINGING
    val person = CallRegistry.people[call]
    val name = call.title()
    var keys by remember(call) { mutableStateOf(false) }
    var consent by remember(call) { mutableStateOf(false) }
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
            Call.STATE_RINGING -> if (call.video) "Incoming video call" else "Incoming call"
            Call.STATE_ACTIVE -> callTime(elapsed)
            Call.STATE_HOLDING -> "On hold"
            Call.STATE_DISCONNECTING -> "Ending call"
            Call.STATE_SELECT_PHONE_ACCOUNT -> "Choose a SIM"
            else -> "Calling…"
        }
    val line =
        remember(call, call.details.accountHandle) {
            call.details.accountHandle
                ?.takeIf { accounts(context).size > 1 }
                ?.let {
                    context.getSystemService(TelecomManager::class.java).getPhoneAccount(it)?.label
                }
        }
    // Read through the revision, because the call object stays the same when its video changes.
    if (link != null && !ringing && remember(revision, call) { call.video }) {
        VideoScreen(call, link, status, listOfNotNull(title, line).joinToString(" / "), minimize)
        return
    }
    if (replies && ringing)
        ModalBottomSheet({ replies = false }) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Text(
                    "Decline and send",
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                REPLIES.forEach { reply ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable {
                                replies = false
                                if (call.state == Call.STATE_RINGING) call.reject(true, reply)
                            }
                            .padding(horizontal = 12.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null, tint = colors.primary)
                        Text(reply)
                    }
                }
            }
        }
    // On a short screen the open keypad needs the space of the less urgent parts.
    val tight =
        keys && !ringing && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 720
    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        Column(
            Modifier.fillMaxSize()
                .background(
                    Brush.verticalGradient(listOf(colors.primaryContainer, colors.background))
                )
                .safeDrawingPadding()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SpringIconButton(minimize) { Icon(Icons.Outlined.KeyboardArrowDown, "Minimize") }
                Text(
                    listOfNotNull(title, line).joinToString(" / "),
                    Modifier.weight(1f).semantics {
                        // The timer would otherwise be read out every second.
                        if (status != Call.STATE_ACTIVE) liveRegion = LiveRegionMode.Polite
                    },
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primary,
                )
                if (ringing) Silence() else Spacer(Modifier.width(48.dp))
            }
            CallRegistry.other?.let { OtherCall(it) }
            if (link != null && !ringing) VideoRequest(link)
            Spacer(Modifier.height(if (tight) 0.dp else 20.dp))
            Text(
                name,
                style = MaterialTheme.typography.displaySmall,
                fontSize = if (name.length > 16) 28.sp else 36.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = if (tight) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!tight && name != call.number() && call.number().isNotBlank())
                Text(
                    call.number(),
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                val size = minOf(maxHeight * .62f, 190.dp)
                val key = ((maxHeight - 76.dp) / 4).coerceIn(40.dp, 58.dp)
                val still = LocalReducedMotion.current
                AnimatedContent(
                    keys && !ringing,
                    transitionSpec = {
                        if (still) EnterTransition.None togetherWith ExitTransition.None
                        else
                            (fadeIn(tween(220)) + scaleIn(spring(.8f, 300f), .94f)) togetherWith
                                fadeOut(tween(140))
                    },
                    contentAlignment = Alignment.Center,
                    label = "call centre",
                ) { open ->
                    if (open) InCallKeys(call, key)
                    else
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            CallerCircle(
                                person,
                                size,
                                waiting = status != Call.STATE_ACTIVE && status != Call.STATE_HOLDING,
                                showPip,
                            )
                        }
                }
            }
            if (ringing) Incoming(call) { replies = true }
            else {
                link?.let { Notice(it) }
                RecordingBar(call)
                if (consent && status == Call.STATE_ACTIVE) {
                    Consent({ consent = false }) { CallRecorder.start(context, call) }
                    RoundAction(Icons.Outlined.CallEnd, "End call", colors.error, colors.onError) {
                        call.disconnect()
                    }
                } else Live(call, status, keys, tight, { keys = !keys }, service) { consent = true }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

// Android also allows this for the default phone app, which lint does not know.
@android.annotation.SuppressLint("MissingPermission")
@Composable
private fun Silence() {
    val context = LocalContext.current
    var silent by remember { mutableStateOf(false) }
    SpringIconButton(
        {
            try {
                context.getSystemService(TelecomManager::class.java).silenceRinger()
                silent = true
            } catch (_: SecurityException) {
                // Connect is no longer the phone app, so Android does not allow this.
            }
        },
        enabled = !silent,
    ) {
        Icon(
            if (silent) Icons.Outlined.NotificationsOff else Icons.Outlined.Notifications,
            if (silent) "Ringing silenced" else "Silence ringing",
        )
    }
}

/** Raised a little from the background in both themes. */
internal val ColorScheme.raised
    get() = if (background.luminance() > .5f) surfaceContainerLowest else surfaceContainerHighest

/** The second call, so nobody waiting is forgotten. */
@Composable
private fun OtherCall(other: Call) {
    // The call object stays the same when its state changes, so this is what redraws it.
    CallRegistry.revision
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        shape = RoundedCornerShape(20.dp),
        color = colors.raised,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp).heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                other.title() +
                    when (other.state) {
                        Call.STATE_HOLDING -> " · On hold"
                        Call.STATE_ACTIVE -> " · Active"
                        else -> ""
                    },
                Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (
                other.state == Call.STATE_HOLDING &&
                    CallRegistry.current?.state != Call.STATE_RINGING
            )
                TextButton({ other.unhold() }) { Text("Switch") }
        }
    }
}

/** Slow rings while waiting for an answer. They stop once people are talking. */
@Composable
private fun CallerCircle(
    person: Person?,
    size: androidx.compose.ui.unit.Dp,
    waiting: Boolean,
    showPip: Boolean,
) {
    val ring = MaterialTheme.colorScheme.primary
    Box(contentAlignment = Alignment.Center) {
        if (waiting && !LocalReducedMotion.current) {
            val pulse by
                rememberInfiniteTransition(label = "waiting")
                    .animateFloat(
                        0f,
                        1f,
                        infiniteRepeatable(tween(3_200, easing = LinearEasing)),
                        label = "rings",
                    )
            Canvas(Modifier.size(size * 1.55f)) {
                for (offset in listOf(0f, .5f)) {
                    val at = (pulse + offset) % 1f
                    drawCircle(
                        ring,
                        size.toPx() / 2 * (1f + .5f * at),
                        alpha = .28f * (1f - at) * minOf(1f, at * 6),
                        style = Stroke(2.dp.toPx()),
                    )
                }
            }
        }
        Box(Modifier.size(size)) {
            Face(person, size)
            if (showPip) PipFace(Modifier.align(Alignment.BottomEnd).size(size * .34f))
        }
    }
}

@Composable
private fun InCallKeys(call: Call, height: androidx.compose.ui.unit.Dp) {
    var typed by remember(call) { mutableStateOf("") }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            typed.takeLast(18),
            Modifier.height(44.dp),
            style = MaterialTheme.typography.headlineSmall,
        )
        DialKeys(height, MaterialTheme.colorScheme.raised) {
            // A menu on the other end has no use for +.
            if (it != '+') {
                typed += it
                CallRegistry.sendDtmf(it)
            }
        }
    }
}

@Composable
private fun Incoming(call: Call, reply: () -> Unit) {
    CallRegistry.revision
    val camera = rememberCamera()
    val colors = MaterialTheme.colorScheme
    if (call.details.can(Call.Details.CAPABILITY_RESPOND_VIA_TEXT))
        Surface(
            reply,
            Modifier.padding(bottom = 20.dp),
            shape = CircleShape,
            color = colors.raised,
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp).heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(20.dp))
                Text("Reply with text", style = MaterialTheme.typography.labelLarge)
            }
        }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        RoundAction(Icons.Outlined.CallEnd, "Decline", colors.error, colors.onError) {
            if (call.state == Call.STATE_RINGING) call.reject(false, null)
        }
        if (call.video) {
            RoundAction(Icons.Outlined.Phone, "Voice only", colors.raised, colors.onSurface) {
                if (call.state == Call.STATE_RINGING) call.answer(VideoProfile.STATE_AUDIO_ONLY)
            }
            RoundAction(Icons.Outlined.Videocam, "Answer", colors.primary, colors.onPrimary) {
                // Without the camera they can still be seen, and only our picture is missing.
                camera { allowed ->
                    if (call.state == Call.STATE_RINGING)
                        call.answer(
                            if (allowed) call.details.videoState else VideoProfile.STATE_RX_ENABLED
                        )
                }
            }
        } else
            RoundAction(Icons.Outlined.Phone, "Answer", colors.primary, colors.onPrimary) {
                if (call.state == Call.STATE_RINGING) call.answer(VideoProfile.STATE_AUDIO_ONLY)
            }
    }
}

@Composable
internal fun RoundAction(
    icon: ImageVector,
    label: String,
    color: Color,
    content: Color,
    tap: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    Column(
        Modifier.clickable(touches, null, role = Role.Button, onClick = tap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(64.dp).squish(touches, .88f).background(color, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(26.dp), tint = content)
        }
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

private val ROUTES =
    listOf(
        CallAudioState.ROUTE_EARPIECE to "Phone",
        CallAudioState.ROUTE_SPEAKER to "Speaker",
        CallAudioState.ROUTE_BLUETOOTH to "Bluetooth",
        CallAudioState.ROUTE_WIRED_HEADSET to "Headset",
    )

/** Always visible while recording, also with the keypad open. */
@Composable
private fun RecordingBar(call: Call) {
    val session = CallRecorder.session
    if (session?.call === call) {
        var seconds by remember(session) { mutableLongStateOf(0) }
        LaunchedEffect(session) {
            while (true) {
                seconds = (android.os.SystemClock.elapsedRealtime() - session.since) / 1000
                delay(500)
            }
        }
        Row(
            Modifier.padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Filled.FiberManualRecord,
                null,
                Modifier.size(16.dp),
                MaterialTheme.colorScheme.error,
            )
            Text("Recording " + callTime(seconds))
        }
    }
    val notice = CallRecorder.notice ?: return
    LaunchedEffect(notice) {
        delay(4_000)
        CallRecorder.notice = null
    }
    Text(
        notice,
        Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Live(
    call: Call,
    status: Int,
    keys: Boolean,
    tight: Boolean,
    toggleKeys: () -> Unit,
    service: InCallService?,
    record: () -> Unit,
) {
    CallRegistry.revision
    val context = LocalContext.current
    val camera = rememberCamera()
    val colors = MaterialTheme.colorScheme
    if (status == Call.STATE_SELECT_PHONE_ACCOUNT)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            accounts(context).forEach { line ->
                val label =
                    context.getSystemService(TelecomManager::class.java).getPhoneAccount(line)?.label
                SpringTonalButton(
                    { call.phoneAccountSelected(line, false) },
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = ACTION),
                ) {
                    Text(label?.toString() ?: "SIM")
                }
            }
        }
    else {
        val audio = CallRegistry.audio ?: service?.callAudioState
        val muted = audio?.isMuted == true
        val held = status == Call.STATE_HOLDING
        Row(Modifier.fillMaxWidth()) {
            Control("Mute", if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, muted) {
                service?.setMuted(!muted)
            }
            Control("Keypad", Icons.Outlined.Dialpad, keys, tap = toggleKeys)
            AudioControl(service)
        }
        if (tight) Spacer(Modifier.height(16.dp))
        else Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 24.dp)) {
            Control(
                "Hold",
                Icons.Outlined.Pause,
                held,
                enabled = call.details.can(Call.Details.CAPABILITY_HOLD),
            ) {
                if (held) call.unhold() else call.hold()
            }
            Control(
                "Message",
                Icons.Outlined.ChatBubbleOutline,
                false,
                toggles = false,
                enabled = call.number().isNotBlank(),
            ) {
                openChat(context, call.number())
            }
            // A phone line holds two calls, so joining them takes the place of adding one.
            if (CallRegistry.canMerge)
                Control("Merge", Icons.AutoMirrored.Outlined.CallMerge, false, toggles = false) {
                    CallRegistry.merge()
                }
            else
                Control(
                    "Add call",
                    Icons.Outlined.AddIcCall,
                    false,
                    toggles = false,
                    enabled = CallRegistry.other == null,
                ) {
                    openKeypad(context)
                }
            if (CallRecorder.supported(context)) {
                val on = CallRecorder.session?.call === call
                Control(
                    if (on) "Stop" else "Record",
                    if (on) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord,
                    on,
                    enabled = on || status == Call.STATE_ACTIVE,
                ) {
                    if (on) CallRecorder.stop(context) else record()
                }
            }
            val link = CallRegistry.videos[call]
            if (link != null && call.canAddVideo())
                Control(
                    "Video",
                    Icons.Outlined.Videocam,
                    false,
                    toggles = false,
                    enabled = status == Call.STATE_ACTIVE && !link.asking,
                ) {
                    camera { if (it) link.start() else link.notice = "Allow the camera to turn on video" }
                }
        }
    }
    RoundAction(Icons.Outlined.CallEnd, "End call", colors.error, colors.onError) {
        call.disconnect()
    }
}

@Composable
internal fun RowScope.Control(
    title: String,
    icon: ImageVector,
    on: Boolean,
    enabled: Boolean = true,
    toggles: Boolean = true,
    tap: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    val still = LocalReducedMotion.current
    val back by
        animateColorAsState(
            if (on) colors.primary else colors.raised,
            if (still) snap() else tween(220),
            label = title,
        )
    Column(
        Modifier.weight(1f)
            .then(
                if (toggles)
                    Modifier.toggleable(on, touches, null, enabled, Role.Switch) { tap() }
                else Modifier.clickable(touches, null, enabled, role = Role.Button, onClick = tap)
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(64.dp, 48.dp).squish(touches, .88f).background(back, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val tint = if (on) colors.onPrimary else colors.onSurface
            Icon(icon, null, tint = if (enabled) tint else tint.copy(alpha = .35f))
        }
        dev.connect.app.Capped {
            Text(
                title,
                maxLines = 1,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .4f),
            )
        }
    }
}

/** Where the sound goes. With Bluetooth there are three places, so it asks. */
@Composable
internal fun RowScope.AudioControl(service: InCallService?) {
    val audio = CallRegistry.audio ?: service?.callAudioState
    val routes = ROUTES.filter { (route, _) -> ((audio?.supportedRouteMask ?: 0) and route) != 0 }
    val external = routes.any { it.first == CallAudioState.ROUTE_BLUETOOTH }
    var choosing by remember { mutableStateOf(false) }
    Box(Modifier.weight(1f)) {
        val current = audio?.route
        val speaker = current == CallAudioState.ROUTE_SPEAKER
        Row {
            Control(
                if (external) routes.find { it.first == current }?.second ?: "Audio" else "Speaker",
                if (current == CallAudioState.ROUTE_BLUETOOTH) Icons.Outlined.Bluetooth
                else Icons.AutoMirrored.Outlined.VolumeUp,
                speaker || current == CallAudioState.ROUTE_BLUETOOTH,
            ) {
                if (external) choosing = true
                else
                    service?.setAudioRoute(
                        if (speaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE
                        else CallAudioState.ROUTE_SPEAKER
                    )
            }
        }
        DropdownMenu(choosing, { choosing = false }) {
            routes.forEach { (route, label) ->
                DropdownMenuItem(
                    { Text(label) },
                    {
                        service?.setAudioRoute(route)
                        choosing = false
                    },
                    trailingIcon = {
                        if (route == current) Icon(Icons.Outlined.Check, "Selected")
                    },
                )
            }
        }
    }
}
