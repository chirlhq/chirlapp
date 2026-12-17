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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val wide = screen.screenHeightDp < 480
    // The open keypad needs the space of the less urgent parts, unless the screen is very tall.
    val tight = keys && !ringing && screen.screenHeightDp < 860
    // Very little height for the text size. The name then shares the top line with the timer.
    val low = !wide && screen.screenHeightDp / androidx.compose.ui.platform.LocalDensity.current.fontScale < 520
    val bare = keys && !ringing && low
    val live = status == Call.STATE_ACTIVE || status == Call.STATE_HOLDING
    val camera = rememberCamera()
    val who: @Composable (Modifier) -> Unit = { modifier ->
        Column(
            modifier.padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SpringIconButton(minimize) { Icon(Icons.Outlined.KeyboardArrowDown, "Minimize") }
                Box(Modifier.weight(1f)) {
                    Capped {
                        Text(
                            listOfNotNull(title, if (bare) name else line).joinToString(" / "),
                            Modifier.fillMaxWidth().semantics {
                                // The timer would otherwise be read out every second.
                                if (status != Call.STATE_ACTIVE) liveRegion = LiveRegionMode.Polite
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primary,
                        )
                    }
                }
                when {
                    ringing -> Silence()
                    link != null && remember(revision, call) { call.canAddVideo() } ->
                        SpringIconButton(
                            {
                                camera {
                                    if (it) link.start()
                                    else link.notice = "Allow the camera to turn on video"
                                }
                            },
                            enabled = status == Call.STATE_ACTIVE && !link.asking,
                        ) {
                            Icon(Icons.Outlined.Videocam, "Turn on video")
                        }
                    else -> Spacer(Modifier.width(48.dp))
                }
            }
            CallRegistry.other?.let { OtherCall(it) }
            if (link != null && !ringing) VideoRequest(link)
            Spacer(Modifier.height(if (tight || wide || low) 0.dp else 20.dp))
            if (!bare) Text(
                name,
                style = MaterialTheme.typography.displaySmall,
                fontSize = if (name.length > 16) 28.sp else 36.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = if (tight || wide || low) 1 else 2,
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
                val most = minOf(maxHeight * .58f, if (live) 116.dp else 140.dp)
                val key = ((maxHeight - 76.dp) / 4).coerceIn(36.dp, 58.dp)
                val still = LocalReducedMotion.current
                // Settles to a smaller picture once people are talking.
                val size by
                    animateDpAsState(
                        most,
                        if (still) snap() else spring(.85f, 220f),
                        label = "picture",
                    )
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
                    if (open)
                        Box(Modifier.verticalScroll(rememberScrollState())) { InCallKeys(call, key) }
                    // Smaller than this it would be a dot, and the name already says who it is.
                    else if (most > 48.dp)
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Caller(
                                person,
                                size,
                                waiting = !live,
                                pose =
                                    when {
                                        ringing -> Pose.Attentive
                                        status == Call.STATE_HOLDING -> Pose.Sleeping
                                        CallRegistry.audio?.isMuted == true -> Pose.Quiet
                                        else -> Pose.Idle
                                    }.takeIf { showPip },
                            )
                        }
                }
            }
        }
    }
    val controls: @Composable () -> Unit = {
        if (ringing) Incoming(call) { replies = true }
        else {
            link?.let { Notice(it) }
            RecordingBar(call)
            if (consent && status == Call.STATE_ACTIVE) {
                Consent({ consent = false }) { CallRecorder.start(context, call) }
                EndCall(call)
            } else Live(call, status, keys, tight, { keys = !keys }, service) { consent = true }
        }
    }
    Surface(
        Modifier.fillMaxSize(),
        color = lerp(colors.background, colors.primaryContainer, .7f),
        contentColor = colors.onBackground,
    ) {
        val edges = WindowInsets.safeDrawing
        if (wide)
            Row {
                who(
                    Modifier.weight(1f)
                        .fillMaxHeight()
                        .windowInsetsPadding(
                            edges.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
                        )
                )
                CallPanel(
                    Modifier.weight(1f).fillMaxHeight(),
                    RoundedCornerShape(topStart = 32.dp, bottomStart = 32.dp),
                    edges.only(WindowInsetsSides.Vertical + WindowInsetsSides.End),
                    low,
                    controls,
                )
            }
        else
            Column {
                who(
                    Modifier.weight(1f)
                        .windowInsetsPadding(
                            edges.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        )
                )
                CallPanel(
                    Modifier.fillMaxWidth(),
                    RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
                    edges.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    low,
                    controls,
                )
            }
    }
}

/** Everything that can be pressed during a call, apart from the person above it. */
@Composable
internal fun CallPanel(
    modifier: Modifier,
    shape: Shape,
    insets: WindowInsets,
    low: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier,
        shape = shape,
        color =
            if (colors.background.luminance() > .5f) colors.surfaceContainerLowest
            else colors.background,
        contentColor = colors.onBackground,
    ) {
        Column(
            Modifier.windowInsetsPadding(insets)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = if (low) 16.dp else 24.dp, bottom = if (low) 12.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (low) 12.dp else 20.dp, Alignment.CenterVertically),
        ) {
            content()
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
                        Call.STATE_HOLDING -> " / On hold"
                        Call.STATE_ACTIVE -> " / Active"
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

/** Pebble rings spread slowly while waiting for an answer. They stop once people are talking. */
@Composable
private fun Caller(person: Person?, size: Dp, waiting: Boolean, pose: Pose?) {
    val colors = MaterialTheme.colorScheme
    Box(contentAlignment = Alignment.Center) {
        if (waiting) {
            val pulse =
                if (LocalReducedMotion.current) remember { mutableFloatStateOf(.35f) }
                else
                    rememberInfiniteTransition(label = "waiting")
                        .animateFloat(
                            0f,
                            1f,
                            infiniteRepeatable(tween(4_000, easing = LinearEasing)),
                            label = "rings",
                        )
            Canvas(Modifier.size(size)) {
                val ring = Pebble.path(this.size)
                for ((offset, turn) in listOf(0f to 40f, .5f to -40f)) {
                    val at = (pulse.value + offset) % 1f
                    val grown = 1.06f + .5f * at
                    rotate(turn * at) {
                        scale(grown) {
                            drawPath(
                                ring,
                                colors.primary,
                                alpha = .4f * (1f - at) * minOf(1f, at * 6),
                                style = Stroke(1.5.dp.toPx() / grown),
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.size(size)) {
            Box(
                Modifier.fillMaxSize().background(colors.raised, Pebble).padding(size * .045f)
            ) {
                Face(person, size * .91f, shape = Pebble)
            }
            if (pose != null)
                PipOnCall(
                    pose,
                    Modifier.align(Alignment.BottomEnd)
                        .offset(size * .2f, size * .12f)
                        .size(size * .5f, size * .56f),
                )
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
        WideAction(
            Icons.Outlined.ChatBubbleOutline,
            "Reply with text",
            colors.primaryContainer,
            colors.onPrimaryContainer,
            Modifier.fillMaxWidth(),
            52.dp,
            tap = reply,
        )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val big = Modifier.weight(1f)
        WideAction(
            Icons.Outlined.CallEnd,
            "Decline",
            colors.error,
            colors.onError,
            big,
            80.dp,
            stacked = true,
        ) {
            if (call.state == Call.STATE_RINGING) call.reject(false, null)
        }
        if (call.video)
            WideAction(
                Icons.Outlined.Phone,
                "Voice only",
                colors.primaryContainer,
                colors.onPrimaryContainer,
                big,
                80.dp,
                stacked = true,
            ) {
                if (call.state == Call.STATE_RINGING) call.answer(VideoProfile.STATE_AUDIO_ONLY)
            }
        WideAction(
            if (call.video) Icons.Outlined.Videocam else Icons.Outlined.Phone,
            "Answer",
            colors.primary,
            colors.onPrimary,
            big,
            80.dp,
            stacked = true,
        ) {
            if (!call.video) {
                if (call.state == Call.STATE_RINGING) call.answer(VideoProfile.STATE_AUDIO_ONLY)
            } else
                // Without the camera they can still be seen, and only our picture is missing.
                camera { allowed ->
                    if (call.state == Call.STATE_RINGING)
                        call.answer(
                            if (allowed) call.details.videoState else VideoProfile.STATE_RX_ENABLED
                        )
                }
        }
    }
}

@Composable
internal fun EndCall(call: Call) {
    val colors = MaterialTheme.colorScheme
    WideAction(
        Icons.Outlined.CallEnd,
        "End call",
        colors.error,
        colors.onError,
        Modifier.fillMaxWidth(),
        64.dp,
    ) {
        call.disconnect()
    }
}

/** A button wide enough to hit without looking. */
@Composable
private fun WideAction(
    icon: ImageVector,
    label: String,
    color: Color,
    content: Color,
    modifier: Modifier,
    height: Dp,
    stacked: Boolean = false,
    tap: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        modifier.squish(touches, .96f, HapticFeedbackType.VirtualKey),
        shape = RoundedCornerShape(if (stacked) 32.dp else 28.dp),
        color = color,
        contentColor = content,
        interactionSource = touches,
    ) {
        if (stacked)
            Column(
                Modifier.heightIn(min = height).padding(vertical = 8.dp),
                Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                Icon(icon, null, Modifier.size(28.dp))
                Capped { Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
            }
        else
            Row(
                Modifier.heightIn(min = height).padding(horizontal = 16.dp),
                Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(24.dp))
                Text(label, maxLines = 1, style = MaterialTheme.typography.titleMedium)
            }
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
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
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
        val cells = buildList<@Composable RowScope.() -> Unit> {
            add {
                Control("Mute", if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, muted) {
                    service?.setMuted(!muted)
                }
            }
            add { Control("Keypad", Icons.Outlined.Dialpad, keys, tap = toggleKeys) }
            add { AudioControl(service) }
            if (tight) return@buildList
            add {
                Control(
                    "Hold",
                    Icons.Outlined.Pause,
                    held,
                    enabled = call.details.can(Call.Details.CAPABILITY_HOLD),
                ) {
                    if (held) call.unhold() else call.hold()
                }
            }
            add {
                Control(
                    "Message",
                    Icons.Outlined.ChatBubbleOutline,
                    false,
                    toggles = false,
                    enabled = call.number().isNotBlank(),
                ) {
                    openChat(context, call.number())
                }
            }
            add {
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
            }
            if (CallRecorder.supported(context)) add {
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
        }
        // Equal columns, so the rows line up whatever this phone supports.
        val columns = if (cells.size > 6) 4 else 3
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            cells.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { it() }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    EndCall(call)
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
            if (on) colors.primary else colors.primaryContainer,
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
            Modifier.fillMaxWidth()
                .height(60.dp)
                .squish(touches, .94f)
                .background(back, RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val tint = if (on) colors.onPrimary else colors.onPrimaryContainer
            Icon(icon, null, Modifier.size(26.dp), tint = if (enabled) tint else tint.copy(alpha = .35f))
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
