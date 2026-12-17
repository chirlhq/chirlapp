@file:Suppress("DEPRECATION")
@file:OptIn(ExperimentalMaterial3Api::class)

package dev.connect.app.phone

import android.telecom.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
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
fun VoiceScreen(call: Call, revision: Int, minimize: () -> Unit) {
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
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Row(
                        Modifier.clip(CircleShape).background(colors.primaryContainer)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!bare) Icon(
                            if (status == Call.STATE_HOLDING) Icons.Outlined.Pause else Icons.Outlined.Phone,
                            null, Modifier.size(16.dp), tint = colors.primary,
                        )
                        Capped {
                            Text(
                                listOfNotNull(title, if (bare) name else line).joinToString(" / "),
                                Modifier.weight(1f, fill = false).semantics {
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
            val identity: @Composable () -> Unit = {
                if (!bare) Text(
                    name,
                    style = MaterialTheme.typography.displaySmall,
                    fontSize = if (name.length > 16) 32.sp else 42.sp,
                    lineHeight = if (name.length > 16) 38.sp else 48.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = if (tight || wide || low) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!tight && name != call.number() && call.number().isNotBlank())
                    Text(
                        displayNumber(call.number()),
                        Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant,
                    )
            }
            val below = !wide && !low && (ringing || !keys)
            if (!below) identity()
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                // The name and number stay close under the picture, so leave them room.
                val most = minOf(
                    if (below) maxHeight - if (name.length > 16) 150.dp else 116.dp else maxHeight * .86f,
                    // Grows with the screen, so a tall phone is not left with empty space.
                    (screen.screenHeightDp * if (live) .31f else .36f).dp.coerceAtMost(344.dp),
                )
                val key = ((maxHeight - 76.dp) / 4).coerceIn(48.dp, 58.dp)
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
                    else
                        Column(
                            Modifier.fillMaxSize(),
                            Arrangement.Center,
                            Alignment.CenterHorizontally,
                        ) {
                            if (most > 48.dp) BloomPortrait(person, size, waiting = !live)
                            if (below) {
                                Spacer(Modifier.height(16.dp))
                                identity()
                            }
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
            } else Live(call, status, keys, { keys = !keys }, service) { consent = true }
        }
    }
    Surface(
        Modifier.fillMaxSize(),
        color = lerp(colors.background, colors.primaryContainer, .14f),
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
        color = lerp(colors.background, colors.primaryContainer, .14f),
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
private fun InCallKeys(call: Call, height: androidx.compose.ui.unit.Dp) {
    var typed by remember(call) { mutableStateOf("") }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            typed.takeLast(18),
            Modifier.height(44.dp),
            style = MaterialTheme.typography.headlineSmall,
        )
        DialKeys(height) {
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
        SpringTonalButton(reply, Modifier.heightIn(min = 52.dp)) {
            Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(24.dp))
            Spacer(Modifier.width(10.dp))
            Text("Reply with text", style = MaterialTheme.typography.titleMedium)
        }
    Row(Modifier.widthIn(max = 384.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
        val big = Modifier.weight(1f)
        val tall = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp > 860
        val diameter = if (call.video) 80.dp else if (tall) 104.dp else 92.dp
        WideAction(
            Icons.Outlined.CallEnd,
            "Decline",
            colors.error,
            colors.onError,
            big,
            diameter,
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
                diameter,
                stacked = true,
            ) {
                if (call.state == Call.STATE_RINGING) call.answer(VideoProfile.STATE_AUDIO_ONLY)
            }
        else CallSlide(call, Modifier.weight(.94f).height(diameter + 18.dp))
        WideAction(
            if (call.video) Icons.Outlined.Videocam else Icons.Outlined.Phone,
            "Answer",
            colors.primary,
            colors.onPrimary,
            big,
            diameter,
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

/** Only a drag started between the buttons can slide. Releasing early cancels. */
@Composable
private fun CallSlide(call: Call, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    var drag by remember(call) { mutableFloatStateOf(0f) }
    val still = LocalReducedMotion.current
    val offset by animateFloatAsState(
        drag, if (still || drag != 0f) snap() else spring(.8f, 420f), label = "Call slider",
    )
    val currentHaptics by rememberUpdatedState(haptics)
    Box(
        modifier.pointerInput(call, direction) {
            val threshold = 52.dp.toPx()
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragCancel = { drag = 0f },
                onDragEnd = {
                    val distance = drag * direction
                    drag = 0f
                    if (call.state == Call.STATE_RINGING && !call.video) {
                        if (distance >= threshold) {
                            currentHaptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            call.answer(VideoProfile.STATE_AUDIO_ONLY)
                        } else if (distance <= -threshold) {
                            currentHaptics.performHapticFeedback(HapticFeedbackType.Reject)
                            call.reject(false, null)
                        }
                    }
                },
            ) { change, dx ->
                change.consume()
                drag = (drag + dx).coerceIn(-threshold * 1.5f, threshold * 1.5f)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Icon(if (direction == 1) Icons.Outlined.ChevronLeft else Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = colors.outline)
            Icon(if (direction == 1) Icons.Outlined.ChevronRight else Icons.Outlined.ChevronLeft, null, Modifier.size(18.dp), tint = colors.outline)
        }
        Box(
            Modifier.graphicsLayer { translationX = offset }
                .size(40.dp).background(colors.raised, CircleShape),
            Alignment.Center,
        ) {
            Icon(Icons.Outlined.DragIndicator, null, Modifier.size(21.dp),
                tint = when {
                    drag * direction > 0 -> colors.primary
                    drag * direction < 0 -> colors.error
                    else -> colors.onSurfaceVariant
                })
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
        Modifier.widthIn(max = 366.dp).fillMaxWidth(),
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
    if (stacked) {
        val declining = icon == Icons.Outlined.CallEnd
        val haptics = LocalHapticFeedback.current
        val pressed by touches.collectIsPressedAsState()
        val still = LocalReducedMotion.current
        val progress by animateFloatAsState(
            if (pressed) 1f else 0f,
            if (still) snap() else spring(.75f, 650f), label = "Receiver lift"
        )
        Column(
            modifier.clip(RoundedCornerShape(24.dp))
                .clickable(touches, null, role = Role.Button) {
                    haptics.performHapticFeedback(if (declining) HapticFeedbackType.Reject else HapticFeedbackType.Confirm)
                    tap()
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(height + 18.dp), Alignment.Center) {
                val pulse = if (!declining && !still)
                    rememberInfiniteTransition(label = "Answer").animateFloat(
                        0f, 1f, infiniteRepeatable(tween(1450), RepeatMode.Reverse), label = "Halo")
                else null
                Spacer(Modifier.fillMaxSize().graphicsLayer {
                    scaleX = .88f + .12f * (pulse?.value ?: .5f)
                    scaleY = scaleX
                }.background(color.copy(alpha = .12f), CircleShape))
                Box(Modifier.size(height).graphicsLayer {
                    translationY = (if (declining) 5.dp else (-6).dp).toPx() * progress
                    rotationZ = (if (declining) 12f else -22f) * progress
                }.background(color, CircleShape), Alignment.Center) {
                    Icon(icon, null, Modifier.size(height * .48f), tint = content)
                }
            }
            Capped { Text(label, maxLines = 1, style = MaterialTheme.typography.titleMedium) }
        }
    } else {
        Surface(tap, modifier.squish(touches, .96f, HapticFeedbackType.VirtualKey), shape = CircleShape,
            color = color, contentColor = content, interactionSource = touches) {
            Row(
                Modifier.heightIn(min = height).padding(horizontal = 12.dp),
                Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(30.dp))
                Capped { Text(label, maxLines = 1, style = MaterialTheme.typography.titleMedium) }
            }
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
            // The open keypad needs the space, and closing it brings the rest back.
            if (keys) return@buildList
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
        Column(
            Modifier.widthIn(max = 366.dp).fillMaxWidth()
                .animateContentSize(if (LocalReducedMotion.current) snap() else spring(.9f, 460f))
                .background(lerp(colors.background, colors.primaryContainer, .65f), RoundedCornerShape(32.dp))
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
            if (on) colors.primary else Color.Transparent,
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
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Box(
            Modifier.size(width = 72.dp, height = 56.dp)
                .squish(touches, .92f)
                .background(back, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val tint = if (on) colors.onPrimary else colors.onPrimaryContainer
            Icon(icon, null, Modifier.size(30.dp), tint = if (enabled) tint else tint.copy(alpha = .35f))
        }
        dev.connect.app.Capped {
            Text(
                title,
                maxLines = 1,
                style = MaterialTheme.typography.labelLarge,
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
