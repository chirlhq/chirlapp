@file:Suppress("DEPRECATION")
@file:OptIn(ExperimentalMaterial3Api::class)

package app.chirl.phone

import android.telecom.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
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
import app.chirl.recording.CallRecorder
import app.chirl.recording.Consent
import app.chirl.*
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
                ?.let { lineLabel(context, it) }
        }
    // Read through the revision, because the call object stays the same when its video changes.
    if (link != null && !ringing && remember(revision, call) { call.video }) {
        VideoScreen(call, link, status, listOfNotNull(title, line).joinToString(", "), minimize)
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
    val roomy = screen.screenHeightDp / androidx.compose.ui.platform.LocalDensity.current.fontScale
    val wide = screen.screenHeightDp < 480
    // Very little height for the text size, so only what is needed for the call stays.
    val low = !wide && roomy < 560
    val live = status == Call.STATE_ACTIVE || status == Call.STATE_HOLDING
    val camera = rememberCamera()
    val unlocked = rememberUnlocked()
    val number = call.number()
    var told by remember(call) { mutableIntStateOf(0) }
    val story by
        produceState<Story?>(null, call, number, person?.id, unlocked, told) {
            value =
                if (!unlocked || number.isBlank()) Story()
                else readStory(context.applicationContext, number, person)
        }
    val open = keys && !ringing
    // Someone new, or a locked phone, gets a large picture in place of the history.
    val blank = story?.moments?.isEmpty() == true && !open && !low
    val who: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.padding(horizontal = 16.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                if (blank) Spacer(Modifier.weight(1f))
                else {
                    Face(person, if (low) 44.dp else 56.dp, shape = Pebble)
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (person == null) displayNumber(name) else name,
                            style = MaterialTheme.typography.headlineMedium,
                            fontSize = if (name.length > 16) 22.sp else 28.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val spoke =
                            spokeWords(
                                story?.spoke ?: 0,
                                java.time.LocalDate.now(),
                                java.time.ZoneId.systemDefault(),
                            )
                        (spoke ?: displayNumber(number).takeIf { it.isNotBlank() && person != null })
                            ?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    maxLines = if (low) 2 else 1,
                                )
                            }
                    }
                }
                if (ringing) Silence()
                TopButton(Icons.Outlined.KeyboardArrowDown, "Minimize", tap = minimize)
            }
            CallRegistry.other?.let { OtherCall(it) }
            if (link != null && !ringing) VideoRequest(link)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.BottomCenter) {
                val room = maxHeight
                when {
                    open -> {
                        val key = ((maxHeight - 76.dp) / 4).coerceIn(48.dp, 58.dp)
                        Box(Modifier.verticalScroll(rememberScrollState())) { InCallKeys(call, key) }
                    }
                    blank ->
                        Column(
                            Modifier.fillMaxSize(),
                            Arrangement.Center,
                            Alignment.CenterHorizontally,
                        ) {
                            val picture = minOf(room - 130.dp, 260.dp)
                            if (picture > 64.dp) {
                                BloomPortrait(person, picture, waiting = !live)
                                Spacer(Modifier.height(16.dp))
                            }
                            Text(
                                if (person == null) displayNumber(name) else name,
                                style = MaterialTheme.typography.displaySmall,
                                fontSize = if (name.length > 14) 30.sp else 40.sp,
                                lineHeight = if (name.length > 14) 36.sp else 46.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                maxLines = if (room < 260.dp) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (person != null && number.isNotBlank())
                                Text(
                                    displayNumber(number),
                                    Modifier.padding(top = 4.dp),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurfaceVariant,
                                )
                        }
                    maxHeight > 60.dp -> story?.let { StoryList(it, Modifier.fillMaxSize()) }
                }
            }
        }
    }
    val card: @Composable (Modifier) -> Unit = { modifier ->
        val mine = call.details.callDirection == Call.Details.DIRECTION_OUTGOING
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CallCard(mine, waiting = mine && !live) {
                val tone = LocalCallTone.current!!
                if (live)
                    Row(
                        Modifier.fillMaxWidth().padding(start = 6.dp),
                        Arrangement.spacedBy(12.dp),
                        Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Capped {
                                Text(
                                    title,
                                    fontSize = if (low) 30.sp else 44.sp,
                                    lineHeight = if (low) 34.sp else 48.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                if (line != null)
                                    Text(
                                        "On $line",
                                        color = tone.soft,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                            }
                        }
                        if (link != null && remember(revision, call) { call.canAddVideo() })
                            WideAction(
                                Icons.Outlined.Videocam,
                                "Video",
                                tone.button,
                                tone.text,
                                Modifier.semantics { contentDescription = "Turn on video" },
                                58.dp,
                                small = true,
                                enabled = status == Call.STATE_ACTIVE && !link.asking,
                            ) {
                                camera {
                                    if (it) link.start()
                                    else link.notice = "Allow the camera to turn on video"
                                }
                            }
                    }
                else
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            val known = person != null
                            Capped {
                                Text(
                                    when {
                                        status == Call.STATE_DISCONNECTING ||
                                            status == Call.STATE_SELECT_PHONE_ACCOUNT -> title
                                        ringing && known -> shortName(name) + " is calling you"
                                        ringing -> "Incoming call"
                                        known -> "You’re calling " + shortName(name)
                                        else -> "Calling"
                                    },
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    fontSize = if (low) 22.sp else 28.sp,
                                    lineHeight = if (low) 26.sp else 33.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val state =
                                when {
                                    ringing -> if (call.video) "Video call" else "Voice call"
                                    status == Call.STATE_DIALING -> "Ringing"
                                    status == Call.STATE_CONNECTING -> "Connecting"
                                    else -> null
                                }
                            listOfNotNull(state, line?.let { "on $it" })
                                .joinToString(", ")
                                .takeIf(String::isNotEmpty)
                                ?.let { Text(it, Modifier.padding(top = 6.dp), color = tone.soft, maxLines = 1) }
                        }
                        if (!low && !wide) BirdSinging(tone.text, Modifier.width(104.dp))
                    }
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
            if (status == Call.STATE_ACTIVE && unlocked && person != null && !low && !wide && !open)
                CallNote(person) { told++ }
        }
    }
    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        Box(Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
            if (wide)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    who(Modifier.weight(1f).fillMaxHeight())
                    card(
                        Modifier.weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(end = 16.dp, top = 8.dp, bottom = 8.dp)
                    )
                }
            else
                Column {
                    who(Modifier.weight(1f).padding(top = 8.dp))
                    card(
                        Modifier.heightIn(max = (screen.screenHeightDp * .74f).dp)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
                    )
                }
        }
    }
}

/** Colours inside the call card, where the usual ones would not stand out. */
internal class CallTone(
    val back: Color,
    val text: Color,
    val soft: Color,
    val button: Color,
    val strong: Color,
    val onStrong: Color,
    val round: Boolean = false,
    /** No words under the buttons. Screen readers still hear them. */
    val bare: Boolean = false,
)

internal val LocalCallTone = compositionLocalOf<CallTone?> { null }

/**
 * The call is the newest line of the conversation. Its one sharp corner points to whoever started
 * it, as with a text.
 */
@Composable
private fun CallCard(mine: Boolean, waiting: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val light = colors.background.luminance() > .5f
    val tone =
        when {
            light && !waiting ->
                CallTone(
                    colors.primary, colors.onPrimary, lerp(colors.onPrimary, colors.primary, .14f),
                    lerp(colors.primary, Color.Black, .24f), colors.onPrimary, colors.primary,
                )
            else ->
                CallTone(
                    if (waiting) colors.secondaryContainer else colors.primaryContainer,
                    colors.onPrimaryContainer, colors.onPrimaryContainer,
                    lerp(colors.primaryContainer, colors.background, if (light) .6f else .45f),
                    colors.primary, colors.onPrimary,
                )
        }
    CompositionLocalProvider(LocalCallTone provides tone) {
        Surface(
            Modifier.fillMaxWidth(),
            shape =
                RoundedCornerShape(
                    topStart = 34.dp,
                    topEnd = 34.dp,
                    bottomEnd = if (mine) 8.dp else 34.dp,
                    bottomStart = if (mine) 34.dp else 8.dp,
                ),
            color = tone.back,
            contentColor = tone.text,
        ) {
            Column(
                Modifier.animateContentSize(if (LocalReducedMotion.current) snap() else spring(.9f, 420f))
                    .padding(16.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterHorizontally,
                content,
            )
        }
    }
}

/** A filled circle, because a bare icon is lost in the corner of a tall screen. */
@Composable
internal fun TopButton(icon: ImageVector, label: String, enabled: Boolean = true, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tone = LocalCallTone.current
    val touches = remember { MutableInteractionSource() }
    FilledIconButton(
        tap,
        Modifier.size(52.dp).squish(touches, .85f),
        enabled,
        colors = IconButtonDefaults.filledIconButtonColors(
                tone?.button ?: colors.raised,
                tone?.text ?: colors.onSurface,
            ),
        interactionSource = touches,
    ) {
        Icon(icon, label, Modifier.size(28.dp))
    }
}

// Android also allows this for the default phone app, which lint does not know.
@android.annotation.SuppressLint("MissingPermission")
@Composable
private fun Silence() {
    val context = LocalContext.current
    var silent by remember { mutableStateOf(false) }
    TopButton(
        if (silent) Icons.Outlined.NotificationsOff else Icons.Outlined.Notifications,
        if (silent) "Ringing silenced" else "Silence ringing",
        !silent,
    ) {
        try {
            context.getSystemService(TelecomManager::class.java).silenceRinger()
            silent = true
        } catch (_: SecurityException) {
            // Chirl is no longer the phone app, so Android does not allow this.
        }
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
                        Call.STATE_HOLDING -> ", on hold"
                        Call.STATE_ACTIVE -> ", active"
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

/** Answer is the large one. Decline and the rest sit under it, apart from each other. */
@Composable
private fun Incoming(call: Call, reply: () -> Unit) {
    CallRegistry.revision
    val camera = rememberCamera()
    val tone = LocalCallTone.current ?: return
    fun voice() {
        if (call.state == Call.STATE_RINGING) call.answer(VideoProfile.STATE_AUDIO_ONLY)
    }
    WideAction(
        if (call.video) Icons.Outlined.Videocam else Icons.Outlined.Phone,
        "Answer",
        tone.strong,
        tone.onStrong,
        Modifier.fillMaxWidth(),
        72.dp,
    ) {
        if (!call.video) voice()
        else
            // Without the camera they can still be seen, and only our picture is missing.
            camera { allowed ->
                if (call.state == Call.STATE_RINGING)
                    call.answer(
                        if (allowed) call.details.videoState else VideoProfile.STATE_RX_ENABLED
                    )
            }
    }
    @Composable
    fun RowScope.More(icon: ImageVector, label: String, tap: () -> Unit) =
        WideAction(icon, label, tone.button, tone.text, Modifier.weight(1f), 58.dp, small = true, tap = tap)
    if (call.video)
        Row(Modifier.fillMaxWidth()) { More(Icons.Outlined.Phone, "Answer without video", ::voice) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        More(Icons.Outlined.CallEnd, "Decline") {
            if (call.state == Call.STATE_RINGING) call.reject(false, null)
        }
        if (call.details.can(Call.Details.CAPABILITY_RESPOND_VIA_TEXT))
            More(Icons.Outlined.ChatBubbleOutline, "Text back", reply)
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
internal fun WideAction(
    icon: ImageVector,
    label: String,
    color: Color,
    content: Color,
    modifier: Modifier,
    height: Dp,
    small: Boolean = false,
    enabled: Boolean = true,
    tap: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    Surface(tap, modifier.squish(touches, .96f, HapticFeedbackType.VirtualKey), enabled, shape = CircleShape,
        color = color, contentColor = if (enabled) content else content.copy(alpha = .5f), interactionSource = touches) {
        Row(
            Modifier.heightIn(min = height).padding(horizontal = if (small) 16.dp else 12.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(if (small) 24.dp else 30.dp))
            Capped {
                Text(
                    label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style =
                        if (small) MaterialTheme.typography.titleMedium
                        else MaterialTheme.typography.titleLarge,
                )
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
        // The card around this scrolls.
        Column {
            accounts(context).forEach { line ->
                val label = lineLabel(context, line)
                SpringTonalButton(
                    { call.phoneAccountSelected(line, false) },
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = ACTION),
                ) {
                    Text(label)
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
            if (keys || (!held && status != Call.STATE_ACTIVE)) return@buildList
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
            Modifier.fillMaxWidth()
                .padding(vertical = 2.dp),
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
    val tone = LocalCallTone.current
    val touches = remember { MutableInteractionSource() }
    val still = LocalReducedMotion.current
    val back by
        animateColorAsState(
            if (on) tone?.strong ?: colors.primary else tone?.button ?: Color.Transparent,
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
            (if (tone?.round == true) Modifier.size(60.dp) else Modifier.size(width = 72.dp, height = 56.dp))
                .squish(touches, .92f)
                .background(back, if (tone?.round == true) CircleShape else RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val tint =
                if (on) tone?.onStrong ?: colors.onPrimary else tone?.text ?: colors.onPrimaryContainer
            Icon(icon, title.takeIf { tone?.bare == true }, Modifier.size(30.dp), tint = if (enabled) tint else tint.copy(alpha = .35f))
        }
        if (tone?.bare != true) app.chirl.Capped {
            Text(
                title,
                maxLines = 1,
                style = MaterialTheme.typography.labelLarge,
                color = (tone?.text ?: colors.onSurface).copy(alpha = if (enabled) 1f else .5f),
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

/** Shown for a moment after a call ends, so the screen never just vanishes. */
@Composable
fun CallEnded(name: String) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                name,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text("Call ended", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
