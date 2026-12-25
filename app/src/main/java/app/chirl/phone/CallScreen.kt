@file:Suppress("DEPRECATION")
@file:OptIn(ExperimentalMaterial3Api::class)

package app.chirl.phone

import app.chirl.look.*
import androidx.activity.compose.BackHandler
import androidx.compose.ui.unit.em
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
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

internal fun callTime(seconds: Long): String =
    if (seconds < 3600) "%02d:%02d".format(seconds / 60, seconds % 60)
    else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)

@Composable
internal fun VoiceScreen(
    call: Call,
    revision: Int,
    unlocked: Boolean = rememberUnlocked(),
    /** Reads what happened before. Tests give their own. */
    history: suspend (android.content.Context, String, Person?) -> Story = ::readStory,
    /** Set when the alert's Text back was used. [replied] says that it was seen. */
    replying: Boolean = false,
    replied: () -> Unit = {},
    minimize: () -> Unit,
) {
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
    LaunchedEffect(replying, call) {
        if (replying) {
            replies = ringing
            replied()
        }
    }
    // Back puts the keys away first. The call screen itself stays.
    BackHandler(keys) { keys = false }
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
    // On hold there is no picture, and the ordinary page has Resume and the other call.
    if (link != null && !ringing && status != Call.STATE_HOLDING && remember(revision, call) { call.video }) {
        VideoScreen(call, link, status, listOfNotNull(title, line).joinToString(", "), minimize)
        return
    }
    if (replies && ringing)
        ReplySheet(person, name, call.number(), { replies = false }) { text ->
            replies = false
            if (call.state == Call.STATE_RINGING) call.reject(text != null, text)
        }
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val sizes = LocalCallSizes.current
    val roomy = sizes.room
    val wide = screen.screenHeightDp < 480
    // Very little height for the text size, so only what is needed for the call stays.
    val low = !wide && roomy < 560
    val live = status == Call.STATE_ACTIVE || status == Call.STATE_HOLDING
    val held = status == Call.STATE_HOLDING
    val camera = rememberCamera()
    val number = call.number()
    var typed by remember(call) { mutableStateOf("") }
    val story by
        produceState<Story?>(null, call, number, person?.id, unlocked) {
            value =
                if (!unlocked || number.isBlank()) Story()
                else history(context.applicationContext, number, person)
        }
    // Digits only reach a call that is connected, or one that rings at the other end.
    val takes = status == Call.STATE_ACTIVE || status == Call.STATE_DIALING
    val open = keys && takes
    // The call buttons appear where Answer was, so a second tap must not reach them.
    var settled by remember(call) { mutableStateOf(!ringing) }
    LaunchedEffect(ringing) {
        if (!ringing && !settled) {
            delay(500)
            settled = true
        }
    }
    val muted = (CallRegistry.audio ?: service?.callAudioState)?.isMuted == true
    val recording = CallRecorder.session?.call === call
    val still = LocalReducedMotion.current
    val clear = remember(revision, call) { call.details.hasProperty(Call.Details.PROPERTY_HIGH_DEF_AUDIO) }
    val roomyEnough = !low && !wide
    val calling = status == Call.STATE_DIALING || status == Call.STATE_CONNECTING
    // Notes belong to someone, so a number that is not saved has none.
    val noting = live && !held && !open && unlocked && person != null && roomyEnough
    val who: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = 48.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { lineWords(line, clear)?.let { LineChip(it) } }
                if (live)
                    Capped {
                        Text(
                            callTime(elapsed),
                            fontSize = 32.sp,
                            lineHeight = 38.sp,
                            maxLines = 1,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                TopButton(Glyph.Down, "Minimize", tap = minimize)
            }
            val busy = CallRegistry.other != null
            val lines =
                remember(story, ringing, person, unlocked, busy) {
                    val all =
                        story?.let {
                            reasons(
                                it,
                                call.details.callDirection != Call.Details.DIRECTION_OUTGOING,
                                person != null,
                                System.currentTimeMillis(),
                                java.time.ZoneId.systemDefault(),
                            )
                        }
                    val faked =
                        ringing && android.os.Build.VERSION.SDK_INT >= 30 &&
                            call.details.callerNumberVerificationStatus == Connection.VERIFICATION_STATUS_FAILED
                    buildList {
                        if (!unlocked) add(Reason(Mark.Hidden, "History is hidden", "Unlock to see it"))
                        else addAll(all.orEmpty())
                        // Second, so it is still there when only two fit.
                        if (faked)
                            add(minOf(1, size), Reason(Mark.Warn, "This number may be faked", "Your network couldn’t confirm it"))
                    }.take(if (low || wide || busy || roomy < 660) 1 else if (roomy < 760) 2 else 3)
                }
            val shown = if (person == null) displayNumber(name) else name
            val state =
                when {
                    held -> "On hold"
                    live ->
                        listOfNotNull("muted".takeIf { muted }, "recording".takeIf { recording && open })
                            .joinToString(", ").replaceFirstChar(Char::uppercase).ifEmpty { null }
                    calling ->
                        listOfNotNull(
                            if (status == Call.STATE_DIALING) "Ringing" else "Calling",
                            spokeWords(story?.spoke ?: 0, java.time.LocalDate.now(), java.time.ZoneId.systemDefault())
                                ?.replaceFirstChar(Char::lowercase),
                        ).joinToString(", ")
                    else -> null
                }
            val digits = displayNumber(number).takeIf { person != null && number.isNotBlank() }
            BoxWithConstraints(Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth()) {
                val room = maxHeight
                Column(
                    Modifier.verticalScroll(rememberScrollState())
                        .fillMaxWidth()
                        .heightIn(min = maxHeight)
                        .padding(vertical = 8.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterHorizontally,
                ) {
                    if (noting) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            Arrangement.spacedBy(14.dp),
                            Alignment.CenterVertically,
                        ) {
                            Portrait(person, 72.dp, held)
                            Column(Modifier.weight(1f)) {
                                Text(shown, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp))
                                (state ?: digits)?.let {
                                    Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                        CallNotes(person!!, call.details.connectTimeMillis, Modifier.heightIn(min = room - 104.dp))
                    } else {
                        Spacer(Modifier)
                        Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Portrait(
                                person,
                                when {
                                    low || wide -> 48.dp
                                    open -> 76.dp
                                    ringing && lines.size < 3 -> sizes.caller
                                    calling -> sizes.callee
                                    roomy < 720 -> 96.dp
                                    else -> 148.dp
                                },
                                held,
                            )
                            CallName(shown, Modifier.padding(top = if (low) 6.dp else 12.dp), big = roomyEnough && !open)
                            // While it rings, the lines below say more than the number does.
                            if (!low && !ringing && digits != null)
                                Text(digits, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                            if (state != null)
                                Text(
                                    state,
                                    textAlign = TextAlign.Center,
                                    color = if (calling) colors.primary else colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                        }
                        if (calling && roomyEnough && unlocked && !open && number.isNotBlank() && CallRegistry.other == null)
                            WhileRinging(call, Modifier.padding(top = 12.dp))
                        else if (!live && !open && lines.isNotEmpty())
                            Reasons(lines, Modifier.padding(top = 12.dp))
                        else Spacer(Modifier)
                    }
                }
            }
            if (link != null && !ringing) VideoRequest(link)
        }
    }
    val card: @Composable (Modifier) -> Unit = { modifier ->
        CallCard(modifier, wide) {
            if (ringing) {
                val talking = CallRegistry.other?.takeIf { it.state == Call.STATE_ACTIVE }
                if (talking != null && !call.video)
                    TrayTitle("Second call", "Answering puts ${shortName(talking.title())} on hold")
                else if (call.video) TrayTitle(title)
                Incoming(call) { replies = true }
            } else {
                Column(
                    Modifier.weight(1f, false)
                        .verticalScroll(rememberScrollState())
                        .hush(!settled),
                    Arrangement.spacedBy(GAP),
                    Alignment.CenterHorizontally,
                ) {
                    link?.let { Notice(it, LocalContentColor.current) }
                    CallRegistry.waiting[call]?.let { digits ->
                        TrayTitle("Send $digits?", "The number asks for it now")
                        LocalCallTone.current?.let { tone ->
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GAP)) {
                                Pill(null, "No", tone.button to tone.text, Modifier.weight(1f)) { CallRegistry.sendWaiting(call, false) }
                                Pill(null, "Send", tone.strong to tone.onStrong, Modifier.weight(1f)) { CallRegistry.sendWaiting(call, true) }
                            }
                        }
                    }
                    when {
                        status == Call.STATE_SELECT_PHONE_ACCOUNT -> {
                            TrayTitle(title)
                            PickLine(call)
                        }
                        consent && status == Call.STATE_ACTIVE ->
                            Consent({ consent = false }) { CallRecorder.start(context, call) }
                        open -> {
                            val key = ((roomy * .72f - 230) / 4).coerceIn(if (wide) 44f else 48f, if (wide) 44f else 76f).dp
                            InCallKeys(typed, key) {
                                if (CallRegistry.sendDtmf(it)) typed += it
                            }
                        }
                        else -> {
                            if (live) Record(call) { consent = true }
                            else if (!calling) TrayTitle(title)
                            Live(call, status, link, camera, service, takes) { keys = true }
                        }
                    }
                    RecordingNotice()
                }
                Row(Modifier.fillMaxWidth().hush(!settled), Arrangement.spacedBy(GAP)) {
                    if (open)
                        Tile("Hide", Glyph.Down, Modifier.weight(1f), says = "Hide keypad") { keys = false }
                    Tile(if (live) "End call" else "Cancel call", Glyph.HangUp, Modifier.weight(2f), paint = coral()) { call.disconnect() }
                }
            }
        }
    }
    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        val page: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
                who(Modifier.weight(1f).padding(top = 8.dp))
                CallRegistry.other?.let {
                    Box(Modifier.widthIn(max = 520.dp).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) { OtherCall(it) }
                }
            }
        }
        if (wide)
            Row {
                page(
                    Modifier.weight(1f).fillMaxHeight()
                        .windowInsetsPadding(callInsets.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                )
                card(Modifier.weight(1f).fillMaxHeight())
            }
        else
            BoxWithConstraints {
                val most = maxHeight * .8f
                Column {
                    page(
                        Modifier.weight(1f).fillMaxWidth()
                            .windowInsetsPadding(callInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    )
                    card(Modifier.heightIn(max = most))
                }
            }
    }
}

private val GAP = 12.dp

/** Swallows touches for a moment. */
private fun Modifier.hush(on: Boolean) =
    if (!on) this
    else
        pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }

@Composable
internal fun CallName(name: String, modifier: Modifier = Modifier, big: Boolean = false) =
    Text(
        name,
        modifier,
        style = if (big) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp),
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )

@Composable
internal fun TrayTitle(text: String, detail: String? = null) =
    Column(
        Modifier.padding(vertical = 2.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, fontSize = 20.sp, lineHeight = 28.sp, textAlign = TextAlign.Center)
        if (detail != null) Text(detail, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
    }

/** The one full-width answer in a tray. */
@Composable
internal fun TrayButton(label: String, tap: () -> Unit) {
    val tone = LocalCallTone.current ?: return
    Pill(null, label, tone.strong to tone.onStrong, Modifier.fillMaxWidth(), tap = tap)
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

private fun Color.dimmed(by: Float) = Color(red * by, green * by, blue * by)

internal val LocalCallTone = compositionLocalOf<CallTone?> { null }

/** Decline and End call. Clear, but softer than the red used for errors. */
private val Coral = Color(0xFFF59A8F)
private val CoralDark = Color(0xFF4A1215)
internal val CoralPale = Color(0xFFFFD9D2)
internal val CoralInk = Color(0xFF6E211C)

private fun coral() = Coral to CoralDark

/** The parts of the screen that Android keeps for itself. */
internal val callInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

/**
 * The tray with the buttons. It is part of the screen: it rises out of the edge where the thumb is
 * and its colour runs on behind the system bar. Lying down, it takes the [side] instead.
 */
@Composable
internal fun CallCard(
    modifier: Modifier,
    side: Boolean = false,
    insets: WindowInsets = callInsets,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val light = colors.background.luminance() > .5f
    val tone =
        if (light) {
            CallTone(
                colors.primary, colors.onPrimary, lerp(colors.onPrimary, colors.primary, .14f),
                colors.primary.dimmed(.66f), colors.onPrimary, colors.primary,
            )
        } else
            CallTone(
                colors.primaryContainer, colors.onPrimaryContainer, colors.onPrimaryContainer,
                colors.primaryContainer.dimmed(.58f), colors.primary, colors.onPrimary,
            )
    val shape =
        if (side) RoundedCornerShape(topStart = 32.dp, bottomStart = 32.dp)
        else RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val still = LocalReducedMotion.current
    val drop = remember { Animatable(if (still) 0f else 1f) }
    LaunchedEffect(Unit) { drop.animateTo(0f, Springs.fold()) }
    OnTray(side)
    CompositionLocalProvider(LocalCallTone provides tone) {
        Surface(
            modifier.fillMaxWidth()
                // The spring may go a little too far, and that would lift the tray off the edge.
                .graphicsLayer { translationY = size.height * drop.value.coerceAtLeast(0f) },
            shape = shape,
            color = tone.back,
            contentColor = tone.text,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Column(
                    Modifier.windowInsetsPadding(
                            insets.only(
                                if (side) WindowInsetsSides.End + WindowInsetsSides.Vertical
                                else WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                            )
                        )
                        .widthIn(max = 520.dp)
                        .animateContentSize(if (still) snap() else Springs.fold())
                        .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
                    Arrangement.spacedBy(GAP),
                    Alignment.CenterHorizontally,
                    content,
                )
            }
        }
    }
}

/** Light system buttons on the tray, and no pale strip behind them. Android undoes both after a turn. */
@Composable
private fun OnTray(side: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    val light = MaterialTheme.colorScheme.background.luminance() > .5f
    DisposableEffect(view, side, light, androidx.compose.ui.platform.LocalConfiguration.current) {
        val window = (view.context as? android.app.Activity)?.window
        val system = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        window?.isNavigationBarContrastEnforced = false
        system?.isAppearanceLightNavigationBars = false
        // On its side the tray also lies under the clock's row. Only half of that row is green.
        system?.isAppearanceLightStatusBars = light
        onDispose { system?.isAppearanceLightNavigationBars = light }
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
        Modifier.size(48.dp).squish(touches, .85f),
        enabled,
        colors = IconButtonDefaults.filledIconButtonColors(
                tone?.button ?: colors.raised,
                tone?.text ?: colors.onSurface,
            ),
        interactionSource = touches,
    ) {
        Icon(icon, label, Modifier.size(24.dp))
    }
}

// Android also allows this for the default phone app, which lint does not know.
@android.annotation.SuppressLint("MissingPermission")
@Composable
private fun Silence(call: Call, modifier: Modifier) {
    val context = LocalContext.current
    var silent by remember(call) { mutableStateOf(false) }
    Tile(
        if (silent) "Silenced" else "Silence",
        if (silent) Glyph.BellOff else Glyph.Bell,
        modifier,
        enabled = !silent,
    ) {
        try {
            context.getSystemService(TelecomManager::class.java).silenceRinger()
            silent = true
        } catch (_: SecurityException) {
            // Chirl is no longer the phone app, so Android does not allow this.
        }
    }
}

/** The tone of a card on the page, the same as rows have elsewhere. */
internal val ColorScheme.raised
    get() = surfaceContainer

/** The second call, so nobody waiting is forgotten. */
@Composable
internal fun OtherCall(other: Call) {
    // The call object stays the same when its state changes, so this is what redraws it.
    CallRegistry.revision
    val colors = MaterialTheme.colorScheme
    val state = other.state
    var seconds by remember(other) { mutableLongStateOf(0) }
    LaunchedEffect(other, state) {
        while (state == Call.STATE_ACTIVE) {
            seconds = ((System.currentTimeMillis() - other.details.connectTimeMillis) / 1000).coerceAtLeast(0)
            delay(1000)
        }
    }
    val detail =
        when (state) {
            Call.STATE_HOLDING -> "On hold"
            Call.STATE_ACTIVE -> "Talking now"
            Call.STATE_RINGING -> "Calling you"
            else -> null
        }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = colors.raised) {
        ChirlRow(
            androidx.compose.ui.text.AnnotatedString(if (CallRegistry.people[other] == null) displayNumber(other.title()) else other.title()),
            detail = detail?.let { androidx.compose.ui.text.AnnotatedString(it) },
            lead = { Face(CallRegistry.people[other], 42.dp, number = other.number()) },
            trail = {
                if (state == Call.STATE_HOLDING && CallRegistry.current?.state != Call.STATE_RINGING)
                    SpringTonalButton({ other.unhold() }, Modifier.heightIn(min = 48.dp)) { Text("Switch") }
                // Only a silenced caller waits here, and can still be answered.
                else if (state == Call.STATE_RINGING)
                    SpringTonalButton({ other.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY) }, Modifier.heightIn(min = 48.dp)) { Text("Answer") }
                else if (state == Call.STATE_ACTIVE)
                    Text(
                        callTime(seconds),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    )
            },
        )
    }
}

/** The keypad takes the place of the other buttons. What was typed stays readable above it. */
@Composable
private fun InCallKeys(typed: String, height: Dp, press: (Char) -> Unit) {
    val tone = LocalCallTone.current ?: return
    Capped {
        Text(
            typed.takeLast(12),
            Modifier.heightIn(min = if (height < 48.dp) 36.dp else 48.dp).semantics { liveRegion = LiveRegionMode.Polite },
            fontSize = if (height < 48.dp) 26.sp else 34.sp,
            lineHeight = if (height < 48.dp) 34.sp else 46.sp,
            maxLines = 1,
        )
    }
    listOf("123", "456", "789", "*0#").forEach { row ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GAP)) {
            row.forEach { key ->
                val touches = remember { MutableInteractionSource() }
                Surface(
                    { press(key) },
                    Modifier.weight(1f).height(height).squish(touches, .94f, HapticFeedbackType.VirtualKey),
                    shape = RoundedCornerShape(24.dp),
                    color = tone.button,
                    contentColor = tone.text,
                    interactionSource = touches,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Capped { Text(key.toString(), fontSize = 32.sp, lineHeight = 38.sp) }
                    }
                }
            }
        }
    }
}

/** Answer on its own, wide. The other choices stand under it. */
@Composable
private fun Incoming(call: Call, reply: () -> Unit) {
    CallRegistry.revision
    val camera = rememberCamera()
    val tone = LocalCallTone.current ?: return
    val quiet = tone.button to tone.text
    fun voice() {
        if (call.state == Call.STATE_RINGING) call.answer(VideoProfile.STATE_AUDIO_ONLY)
    }
    AnswerBar(Modifier.rocking(), call.video) {
        if (!call.video) voice()
        else
            // Without the camera they can still be seen, and only our picture is missing.
            camera { allowed ->
                if (call.state == Call.STATE_RINGING)
                    call.answer(if (allowed) call.details.videoState else VideoProfile.STATE_RX_ENABLED)
            }
    }
    if (call.video)
        Pill(null, "Answer without video", quiet, Modifier.fillMaxWidth(), 48.dp, tap = ::voice)
    val texts = call.details.can(Call.Details.CAPABILITY_RESPOND_VIA_TEXT)
    val tight = cramped()
    val decline: @Composable (Modifier) -> Unit = {
        Tile("Decline", Glyph.HangUp, it, paint = coral()) { if (call.state == Call.STATE_RINGING) call.reject(false, null) }
    }
    // Three words do not fit side by side in large text.
    if (tight) decline(Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GAP)) {
        if (!tight) decline(Modifier.weight(1f))
        Silence(call, Modifier.weight(1f))
        if (texts) Tile("Text back", Glyph.Message, Modifier.weight(1f), tap = reply)
    }
}

/** Only Answer moves, twice a ring. It rests after five rings, while the phone keeps ringing. */
@Composable
private fun Modifier.rocking(): Modifier {
    val turn = remember { Animatable(0f) }
    val still = LocalReducedMotion.current
    LaunchedEffect(still) {
        if (still) {
            turn.snapTo(0f)
            return@LaunchedEffect
        }
        delay(500)
        repeat(5) {
            turn.animateTo(
                0f,
                keyframes {
                    durationMillis = 1250
                    -1.2f at 100 using EaseInOut
                    1.2f at 200 using EaseInOut
                    -1.2f at 300 using EaseInOut
                    1.2f at 400 using EaseInOut
                    0f at 625 using EaseInOut
                },
            )
        }
    }
    return graphicsLayer { rotationZ = turn.value }
}

@Composable
private fun Pill(
    icon: ImageVector?,
    label: String,
    paint: Pair<Color, Color>,
    modifier: Modifier,
    height: Dp = LocalCallSizes.current.pill,
    enabled: Boolean = true,
    says: String = label,
    shape: Shape = CircleShape,
    tap: () -> Unit,
) {
    val touches = remember { MutableInteractionSource() }
    Surface(
        tap,
        modifier.squish(touches, .96f, HapticFeedbackType.VirtualKey),
        enabled,
        shape = shape,
        color = paint.first,
        contentColor = if (enabled) paint.second else paint.second.copy(alpha = .6f),
        interactionSource = touches,
    ) {
        Row(
            Modifier.heightIn(min = height)
                .padding(horizontal = 12.dp)
                .clearAndSetSemantics { contentDescription = says },
            Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(if (height < 56.dp) 19.dp else 24.dp))
            Capped {
                Text(
                    label,
                    fontSize = if (height < 56.dp) 15.sp else 18.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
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

/** Only where this phone can record. The time itself is at the top. */
@Composable
private fun Record(call: Call, record: () -> Unit) {
    val context = LocalContext.current
    val tone = LocalCallTone.current ?: return
    val session = CallRecorder.session?.takeIf { it.call === call }
    if (session == null && (call.state != Call.STATE_ACTIVE || !CallRecorder.supported(context))) return
    Row(Modifier.fillMaxWidth()) {
        var seconds by remember(session) { mutableLongStateOf(0) }
        if (session != null)
            LaunchedEffect(session) {
                while (true) {
                    seconds = (android.os.SystemClock.elapsedRealtime() - session.since) / 1000
                    delay(500)
                }
            }
        val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp /
            androidx.compose.ui.platform.LocalDensity.current.fontScale < 350
        Tile(
            when {
                session == null -> "Record"
                narrow -> callTime(seconds)
                else -> "Recording " + callTime(seconds)
            },
            Glyph.Record,
            Modifier.fillMaxWidth(),
            paint = if (session != null) CoralPale to CoralInk else tone.button to tone.text,
            says = if (session != null) "Stop recording" else "Record",
        ) {
            if (session != null) CallRecorder.stop(context) else record()
        }
    }
}

@Composable
private fun RecordingNotice() {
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
private fun PickLine(call: Call) {
    val context = LocalContext.current
    accounts(context).forEach { line ->
        val label = lineLabel(context, line)
        SpringTonalButton(
            { call.phoneAccountSelected(line, false) },
            Modifier.fillMaxWidth().heightIn(min = ACTION),
        ) {
            Text(label)
        }
    }
}

/** Mute and Speaker first, in the same order every time. Only what this call can do is shown. */
@Composable
private fun Live(
    call: Call,
    status: Int,
    link: VideoLink?,
    camera: ((Boolean) -> Unit) -> Unit,
    service: InCallService?,
    /** False while the call cannot take digits. */
    takes: Boolean,
    keypad: () -> Unit,
) {
    CallRegistry.revision
    val context = LocalContext.current
    val muted = (CallRegistry.audio ?: service?.callAudioState)?.isMuted == true
    val held = status == Call.STATE_HOLDING
    val active = status == Call.STATE_ACTIVE
    val tiles = buildList<@Composable (Modifier) -> Unit> {
        add { Tile("Mute", if (muted) Glyph.MicOff else Glyph.Mic, it, on = muted) { service?.setMuted(!muted) } }
        add { modifier ->
            Row(modifier) {
                AudioControl(service) { title, icon, on, tap -> Tile(title, icon, Modifier.weight(1f), on = on, tap = tap) }
            }
        }
        if (active && link != null && call.canAddVideo())
            add {
                Tile("Video", Glyph.Video, it, enabled = !link.asking, says = "Turn on video") {
                    camera { yes -> if (yes) link.start() else link.notice = "Allow the camera to turn on video" }
                }
            }
        // Its place is kept while the call is being set up, so nothing moves under a finger.
        if (!held) add { Tile("Keypad", Glyph.Dial, it, enabled = takes, tap = keypad) }
        if (!active && !held) return@buildList
        if (held || call.details.can(Call.Details.CAPABILITY_HOLD))
            add { Tile("Hold", Glyph.Pause, it, on = held) { if (held) call.unhold() else call.hold() } }
        // A phone line holds two calls, so joining them takes the place of adding one.
        if (CallRegistry.canMerge)
            add { Tile("Merge", Glyph.Merge, it) { CallRegistry.merge() } }
        else if (CallRegistry.other == null)
            add { Tile("Add call", Glyph.Plus, it) { openKeypad(context) } }
        if (call.number().isNotBlank())
            add { Tile("Message", Glyph.Message, it) { openChat(context, call.number()) } }
    }
    // Three large ones first. The rest share the next row, so none is left alone.
    val rows =
        when {
            tiles.size == 4 -> tiles.chunked(2)
            tiles.size == 7 && !cramped() -> listOf(tiles.take(3), tiles.drop(3))
            tiles.size == 7 -> listOf(tiles.take(3), tiles.subList(3, 5), tiles.drop(5))
            else -> tiles.chunked(3)
        }
    rows.forEach { row ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (row.size > 3) 8.dp else GAP)) { row.forEach { it(Modifier.weight(1f)) } }
    }
}

/** One button in the tray: the icon inside it, the word under it. Both take the tap. */
@Composable
private fun Tile(
    label: String,
    icon: ImageVector,
    modifier: Modifier,
    on: Boolean? = null,
    enabled: Boolean = true,
    says: String = label,
    /** Its own colours, as Decline has. */
    paint: Pair<Color, Color>? = null,
    tap: () -> Unit,
) {
    val tone = LocalCallTone.current ?: return
    val touches = remember { MutableInteractionSource() }
    val still = LocalReducedMotion.current
    val back by
        animateColorAsState(paint?.first ?: if (on == true) tone.strong else tone.button, if (still) snap() else tween(180), label = label)
    val ink = paint?.second ?: if (on == true) tone.onStrong else tone.text
    val seen = if (enabled) 1f else .45f
    Column(
        modifier
            .then(
                if (on != null) Modifier.toggleable(on, touches, null, enabled, Role.Switch) { tap() }
                else Modifier.clickable(touches, null, enabled, role = Role.Button, onClick = tap)
            )
            .clearAndSetSemantics { contentDescription = says },
        Arrangement.spacedBy(6.dp),
        Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth()
                .height(LocalCallSizes.current.tile)
                .squish(touches, .94f)
                .background(back, RoundedCornerShape(22.dp)),
            Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(28.dp), ink.copy(alpha = seen))
        }
        Capped {
            Text(
                label,
                color = tone.text.copy(alpha = seen),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                letterSpacing = (-.01).em,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
        if (tone?.bare != true) app.chirl.look.Capped {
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
internal fun RowScope.AudioControl(
    service: InCallService?,
    button: @Composable RowScope.(String, ImageVector, Boolean, () -> Unit) -> Unit = { title, icon, on, tap ->
        Control(title, icon, on, tap = tap)
    },
) {
    val audio = CallRegistry.audio ?: service?.callAudioState
    val routes = ROUTES.filter { (route, _) -> ((audio?.supportedRouteMask ?: 0) and route) != 0 }
    val external = routes.any { it.first == CallAudioState.ROUTE_BLUETOOTH }
    var choosing by remember { mutableStateOf(false) }
    Box(Modifier.weight(1f)) {
        val current = audio?.route
        val speaker = current == CallAudioState.ROUTE_SPEAKER
        Row {
            button(
                if (external) routes.find { it.first == current }?.second ?: "Audio" else "Speaker",
                if (current == CallAudioState.ROUTE_BLUETOOTH) Glyph.Bluetooth
                else Glyph.Speaker,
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
                        if (route == current) Icon(Glyph.Check, "Selected")
                    },
                )
            }
        }
    }
}
