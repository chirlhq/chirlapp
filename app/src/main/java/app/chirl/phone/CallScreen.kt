@file:Suppress("DEPRECATION")
@file:OptIn(ExperimentalMaterial3Api::class)

package app.chirl.phone

import app.chirl.look.*
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chirl.recording.CallRecorder
import app.chirl.smart.originOf
import app.chirl.smart.originWords
import app.chirl.smart.takesTexts
import app.chirl.sms.isSmsApp
import app.chirl.recording.Consent
import app.chirl.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
    var more by remember(call) { mutableStateOf(false) }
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
            else -> "Calling"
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
        VideoScreen(call, link, status, title, lineWords(line, remember(revision, call) { call.details.hasProperty(Call.Details.PROPERTY_HIGH_DEF_AUDIO) }), minimize)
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
    // No button stands on a fold.
    val scale = callScale(screen.screenWidthDp, screen.screenHeightDp)
    val split = halves(rememberFold(), screen.screenWidthDp / scale, screen.screenHeightDp / scale)
    val beside = wide || split is Halves.Beside
    // Very little height for the text size, so only what is needed for the call stays.
    val low = !wide && roomy < 560
    val live = status == Call.STATE_ACTIVE || status == Call.STATE_HOLDING
    val held = status == Call.STATE_HOLDING
    val camera = rememberCamera()
    val number = call.number()
    var typed by remember(call) { mutableStateOf("") }
    val story by
        produceState<Story?>(null, call, number, person?.id, unlocked, ringing) {
            value =
                // Someone you know needs no explaining: the screen shows only who it is.
                if (!unlocked || number.isBlank() || !ringing || person != null) Story()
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
    // The keys stand on the page, unless it is too short for them.
    val keysHere = open && roomyEnough
    val shown = if (person == null) displayNumber(name) else name
    val words = lineWords(line, clear)
    // The caller folds into one line when the page is needed for something else.
    val folded = open || live && (noting || wide)
    val type: (Char) -> Unit = { if (CallRegistry.sendDtmf(it)) typed += it }
    val busy = CallRegistry.other != null
    // Someone you talk to now, while another call comes in.
    val talking = CallRegistry.other?.takeIf { ringing && it.state == Call.STATE_ACTIVE }
    val faked =
        ringing && android.os.Build.VERSION.SDK_INT >= 30 &&
            call.details.callerNumberVerificationStatus == Connection.VERIFICATION_STATUS_FAILED
    val hidden = number.isBlank()
    val asked = Asks.of[call]
    // Until the contacts were read, only the number shows. A friend must not be greeted as a stranger.
    val say =
        if (!ringing || !(faked || hidden || person == null && call in CallRegistry.strangers)) null
        else
            remember(story, asked, faked, hidden, person, unlocked) {
                say(hidden, faked, unlocked, originWords(originOf(addressKey(number))), story, asked, Clock(System.currentTimeMillis(), java.time.ZoneId.systemDefault()))
            }
    // Only where a text can arrive, and only when Chirl can send one.
    val sim by
        produceState<Int?>(null, call, number, ringing) {
            // Android answers slowly about SIMs, and a ringing phone must not wait for it.
            value = withContext(Dispatchers.IO) { if (ringing && takesTexts(addressKey(number)) && isSmsApp(context)) simOf(context, call) else null }
        }
    if (ringing && person == null) WatchReply(call, number, unlocked)
    var blocking by remember(call) { mutableStateOf(false) }
    if (blocking && ringing)
        BlockSheet(person?.name, number, { blocking = false }) {
            blocking = false
            save(context, "Blocked") { BlockList(it).block(number) }
            if (call.state == Call.STATE_RINGING) call.reject(false, null)
        }
    val texts = ringing && call.details.can(Call.Details.CAPABILITY_RESPOND_VIA_TEXT)
    // Nothing says who it is, so refusing them for good is more likely than writing to them.
    val blocks = say != null && person == null && !hidden && talking == null && (say.warn || say.scene == Scene.Door && asked == null)
    val who: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (talking != null && !wide) Box(Modifier.widthIn(max = 520.dp).padding(bottom = 8.dp)) { OtherCall(talking) }
            Row(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = if (folded) 64.dp else 48.dp),
                Arrangement.spacedBy(10.dp),
                Alignment.CenterVertically,
            ) {
                if (folded) {
                    Capped { Portrait(person, 60.dp, held) }
                    Column(Modifier.weight(1f)) {
                        Text(shown, maxLines = if (cramped()) 2 else 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                        val now =
                            when {
                                calling -> title
                                held -> "On hold"
                                muted -> "You are muted"
                                recording -> "Recording"
                                else -> words
                            }
                        if (now != null)
                            Text(
                                now,
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                    }
                } else Box(Modifier.weight(1f)) { words?.let { LineChip(it, line != null) } }
                if (live)
                    Capped {
                        Text(
                            callTime(elapsed),
                            maxLines = 1,
                            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                // What gave its place under Answer to something likelier.
                if (blocks && texts) TopButton(Glyph.Message, "Text back and decline") { replies = true }
                if (talking != null) Hush(call)
                // On the lock screen there is nothing to go back to.
                if (unlocked || !ringing) TopButton(Glyph.Down, "Minimize", tap = minimize)
            }
            BoxWithConstraints(Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth()) {
                val room = maxHeight
                if (keysHere)
                    Column(Modifier.padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.weight(1f), Alignment.Center) { Typed(typed) }
                        CallKeys(((room - 100.dp) / 4).coerceIn(48.dp, 72.dp), type)
                    }
                else
                    Column(
                        Modifier.verticalScroll(rememberScrollState())
                            .fillMaxWidth()
                            .padding(top = if (noting) 10.dp else 14.dp, bottom = 14.dp),
                    ) {
                        val least = Modifier.heightIn(min = (room - 28.dp).coerceAtLeast(0.dp))
                        if (noting) CallNotes(person, call.details.connectTimeMillis, least)
                        else if (say != null)
                            StrangerCard(shown, say, least, sim?.let { line -> { Asks.send(context, call, number, line) } }) {
                                (context as? android.app.Activity)?.let { it.getSystemService(android.app.KeyguardManager::class.java).requestDismissKeyguard(it, null) }
                            }
                        else if (!folded)
                            CallerCard(shown, least, face = { Portrait(person, it, held) }) {
                                val state =
                                    when {
                                        held -> "On hold"
                                        live && muted -> "You are muted"
                                        // Choosing a SIM is said in the tray.
                                        ringing || live || status == Call.STATE_SELECT_PHONE_ACCOUNT -> null
                                        else -> title
                                    }
                                if (state != null)
                                    Text(
                                        state,
                                        Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                // What they answered before you picked up still says who it is.
                                if (live && unlocked) asked?.reply?.let { Text("“$it”", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge) }
                                // The first moment is only the call. Android then says that it is on its way.
                                val out = status == Call.STATE_DIALING && roomyEnough && unlocked && number.isNotBlank() && !busy
                                AnimatedVisibility(
                                    out,
                                    enter = fadeIn() + expandVertically(Springs.fold<androidx.compose.ui.unit.IntSize>().orCut()),
                                    exit = ExitTransition.None,
                                ) {
                                    WhileRinging(call, Modifier.padding(top = 18.dp))
                                }
                            }
                    }
            }
            if (link != null && !ringing) VideoRequest(link)
        }
    }
    val extras =
        remember(revision, call, recording) {
            extrasOf(
                status == Call.STATE_ACTIVE, number.isNotBlank(),
                link != null && call.canAddVideo(), !recording && CallRecorder.supported(context),
            )
        }
    if (more && live)
        MoreSheet(extras, if (person == null) "them" else shortName(name), link?.asking == true, { more = false }) {
            more = false
            when (it) {
                Extra.Message -> openChat(context, number)
                Extra.Video -> link?.let { on -> camera { yes -> if (yes) on.start() else on.notice = "Allow the camera to turn on video" } }
                Extra.Record -> consent = true
            }
        }
    val card: @Composable (Modifier) -> Unit = { modifier ->
        CallCard(modifier, wide) {
            if (ringing) {
                if (call.video) TrayTitle(title)
                Incoming(
                    call, talking,
                    when {
                        blocks -> Third.Block
                        !texts -> null
                        asked?.reply != null -> Third.WriteBack
                        else -> Third.TextBack
                    },
                ) {
                    if (it == Third.Block) blocking = true else replies = true
                }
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
                        keysHere ->
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GAP)) {
                                Tile("Mute", if (muted) Glyph.MicOff else Glyph.Mic, Modifier.weight(1f), on = muted) { service?.setMuted(!muted) }
                                AudioControl(service) { label, icon, on, tap -> Tile(label, icon, Modifier.weight(1f), on = on, tap = tap) }
                                Tile("Hide keys", Glyph.Down, Modifier.weight(1f)) { keys = false }
                            }
                        open -> {
                            val key = ((roomy * .72f - 230) / 4).coerceIn(if (wide) 44f else 48f, if (wide) 44f else 76f).dp
                            InCallKeys(typed, key, type)
                        }
                        else -> {
                            if (live) Recording(call)
                            else if (!calling) TrayTitle(title)
                            Live(call, status, service, takes, extras.isNotEmpty(), { more = true }) { keys = true }
                        }
                    }
                    RecordingNotice()
                }
                Row(Modifier.fillMaxWidth().hush(!settled), Arrangement.spacedBy(GAP)) {
                    if (open && !keysHere)
                        Pill(Glyph.Down, "Hide keys", LocalCallTone.current!!.let { it.button to it.text }, Modifier.weight(1f)) { keys = false }
                    Pill(Glyph.HangUp, if (live) "End call" else "Cancel call", CallColors.End to CallColors.OnEnd, Modifier.weight(1f)) { call.disconnect() }
                }
            }
        }
    }
    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        val page: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
                who(Modifier.weight(1f).padding(top = 8.dp))
                CallRegistry.other?.takeIf { it !== talking || wide }?.let {
                    Box(Modifier.widthIn(max = 520.dp).padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) { OtherCall(it) }
                }
            }
        }
        when (split) {
            is Halves.Above ->
                // Half folded on a table: who it is stands up, and the buttons lie flat below the fold.
                Column {
                    page(
                        Modifier.height(split.top.dp).fillMaxWidth()
                            .windowInsetsPadding(callInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    )
                    Spacer(Modifier.height(split.gap.dp))
                    card(Modifier.weight(1f))
                }
            is Halves.Beside, null ->
                if (beside)
                    Row {
                        val sides = split as? Halves.Beside
                        // The page starts on the right where people read from there.
                        val first = sides?.let { if (LocalLayoutDirection.current == LayoutDirection.Rtl) it.right else it.left }
                        page(
                            (if (first == null) Modifier.weight(1f) else Modifier.width(first.dp)).fillMaxHeight()
                                .windowInsetsPadding(callInsets.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                        )
                        if (sides != null) Spacer(Modifier.width(sides.gap.dp))
                        if (wide) card(Modifier.weight(1f).fillMaxHeight())
                        else
                            // Low, where the thumb is, and no taller than its buttons.
                            Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.Bottom) { card(Modifier) }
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
}

private val GAP = 10.dp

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
internal fun TrayTitle(text: String, detail: String? = null) =
    Column(
        Modifier.padding(vertical = 2.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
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

/** The parts of the screen that Android keeps for itself. */
internal val callInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

/** The colours of the green tray. A call that was put away keeps them. */
@Composable
internal fun trayTone(): CallTone {
    val colors = MaterialTheme.colorScheme
    val light = colors.background.luminance() > .5f
    return if (light) {
        CallTone(
            colors.primary, colors.onPrimary, lerp(colors.onPrimary, colors.primary, .14f),
            colors.primary.dimmed(.66f), colors.onPrimary, colors.primary,
        )
    } else
        CallTone(
            colors.primaryContainer, colors.onPrimaryContainer, colors.onPrimaryContainer,
            colors.primaryContainer.dimmed(.58f), colors.primary, colors.onPrimary,
        )
}

/**
 * The tray with the buttons. It is part of the screen: it rises out of the edge where the thumb is
 * and its colour runs on behind the system bar. Lying down, it takes the [side] instead.
 */
@Composable
internal fun CallCard(
    modifier: Modifier,
    side: Boolean = false,
    insets: WindowInsets = callInsets,
    /** The page above it is dark in both themes, as a video is. */
    dark: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tone = trayTone()
    val shape =
        if (side) Corners.SideSheet else Corners.Sheet
    val still = LocalReducedMotion.current
    val drop = remember { Animatable(if (still) 0f else 1f) }
    LaunchedEffect(Unit) { drop.animateTo(0f, Springs.fold()) }
    OnTray(side, dark)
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
private fun OnTray(side: Boolean, dark: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    val light = !dark && MaterialTheme.colorScheme.background.luminance() > .5f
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

/** Filled, because a bare icon is lost in the corner of a tall screen. */
@Composable
internal fun TopButton(icon: ImageVector, label: String, enabled: Boolean = true, tap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tone = LocalCallTone.current
    val touches = remember { MutableInteractionSource() }
    FilledIconButton(
        tap,
        Modifier.size(48.dp).squish(touches, .85f),
        enabled,
        shape = Corners.button(48.dp),
        colors = IconButtonDefaults.filledIconButtonColors(
                tone?.button ?: colors.raised,
                tone?.text ?: colors.onSurface,
            ),
        interactionSource = touches,
    ) {
        Icon(icon, label, Modifier.size(24.dp))
    }
}

/** Stops the ringing, and says that it did. */
@Composable
private fun rememberSilence(call: Call): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    var silent by remember(call) { mutableStateOf(false) }
    // Android also allows this for the default phone app, which lint does not know.
    @android.annotation.SuppressLint("MissingPermission")
    fun hush() {
        try {
            context.getSystemService(TelecomManager::class.java).silenceRinger()
            silent = true
        } catch (_: SecurityException) {
            // Chirl is no longer the phone app, so Android does not allow this.
        }
    }
    return silent to ::hush
}

@Composable
private fun Silence(call: Call, modifier: Modifier) {
    val (silent, hush) = rememberSilence(call)
    Tile(if (silent) "Silenced" else "Silence", Glyph.BellOff, modifier, enabled = !silent, tap = hush)
}

/** The same beside a second call, where ending the first one took its place. */
@Composable
private fun Hush(call: Call) {
    val (silent, hush) = rememberSilence(call)
    TopButton(Glyph.BellOff, if (silent) "Silenced" else "Silence", !silent, hush)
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
    Surface(Modifier.fillMaxWidth(), shape = Corners.Bar, color = colors.raised) {
        ChirlRow(
            androidx.compose.ui.text.AnnotatedString(if (CallRegistry.people[other] == null) displayNumber(other.title()) else other.title()),
            modifier = Modifier.padding(horizontal = 6.dp),
            detail = detail?.let { androidx.compose.ui.text.AnnotatedString(it) },
            lead = { Face(CallRegistry.people[other], 48.dp, number = other.number()) },
            trail = {
                if (state == Call.STATE_HOLDING && CallRegistry.current?.state != Call.STATE_RINGING)
                    SpringTonalButton({ other.unhold() }, Modifier.heightIn(min = 48.dp)) { Text("Switch") }
                // Only a silenced caller waits here, and can still be answered.
                else if (state == Call.STATE_RINGING)
                    SpringTonalButton({ other.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY) }, Modifier.heightIn(min = 48.dp)) { Text("Answer") }
                else if (state == Call.STATE_ACTIVE)
                    Text(
                        callTime(seconds),
                        Modifier.padding(end = 4.dp),
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    )
            },
        )
    }
}

/** The digits sent so far. */
@Composable
private fun Typed(typed: String, small: Boolean = false) =
    Capped {
        val style = if (small) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall
        Text(
            typed.takeLast(12),
            Modifier.heightIn(min = if (small) 36.dp else 48.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = style.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }

private val LETTERS = mapOf('2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL", '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ", '0' to "+")

/** The keypad on the page, so Mute and Speaker stay where they were. */
@Composable
private fun CallKeys(height: Dp, press: (Char) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("123", "456", "789", "*0#").forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                row.forEach { key ->
                    val touches = remember { MutableInteractionSource() }
                    Surface(
                        { press(key) },
                        Modifier.weight(1f).height(height).squish(touches, .94f, HapticFeedbackType.VirtualKey)
                            .semantics { contentDescription = key.toString() },
                        shape = Corners.button(height),
                        color = colors.surfaceContainerLow,
                        interactionSource = touches,
                    ) {
                        Column(Modifier.clearAndSetSemantics {}, Arrangement.Center, Alignment.CenterHorizontally) {
                            Capped {
                                Text(key.toString(), style = MaterialTheme.typography.headlineSmall)
                                if (height >= 60.dp)
                                    Text(LETTERS[key].orEmpty(), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The keypad takes the place of the other buttons. What was typed stays readable above it. */
@Composable
private fun InCallKeys(typed: String, height: Dp, press: (Char) -> Unit) {
    val tone = LocalCallTone.current ?: return
    Typed(typed, small = height < 48.dp)
    listOf("123", "456", "789", "*0#").forEach { row ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GAP)) {
            row.forEach { key ->
                val touches = remember { MutableInteractionSource() }
                Surface(
                    { press(key) },
                    Modifier.weight(1f).height(height).squish(touches, .94f, HapticFeedbackType.VirtualKey),
                    shape = Corners.button(height),
                    color = tone.button,
                    contentColor = tone.text,
                    interactionSource = touches,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Capped { Text(key.toString(), style = MaterialTheme.typography.headlineMedium) }
                    }
                }
            }
        }
    }
}

/** The last button under Answer. It is the likeliest thing to do about this caller. */
private enum class Third(val label: String, val icon: ImageVector) {
    TextBack("Text back", Glyph.Message),
    WriteBack("Write back", Glyph.Message),
    Block("Block", Glyph.Block),
}

/** Answer on its own, wide. The other choices stand under it. [talking] waits when this is answered. */
@Composable
private fun Incoming(call: Call, talking: Call?, third: Third?, choose: (Third) -> Unit) {
    CallRegistry.revision
    val camera = rememberCamera()
    val tone = LocalCallTone.current ?: return
    val quiet = tone.button to tone.text
    fun voice() {
        if (call.state == Call.STATE_RINGING) call.answer(VideoProfile.STATE_AUDIO_ONLY)
    }
    val first = talking?.let { shortName(it.title()) }?.takeIf { it.length <= 14 && it.any(Char::isLetter) } ?: "the other call"
    AnswerBar(call.video, if (talking == null) "Slide or tap to answer" else "Slide to answer, $first waits") {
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
    val tight = cramped()
    val decline: @Composable (Modifier) -> Unit = {
        Tile("Decline", Glyph.HangUp, it, paint = CallColors.End to CallColors.OnEnd) { if (call.state == Call.STATE_RINGING) call.reject(false, null) }
    }
    // Three words do not fit side by side in large text.
    if (tight) decline(Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GAP)) {
        if (!tight) decline(Modifier.weight(1f))
        if (talking == null) Silence(call, Modifier.weight(1f))
        else
            Tile(if (first.startsWith("the")) "End first" else "End $first", Glyph.Swap, Modifier.weight(1f), says = "End the call with ${talking.title()} and answer") {
                CallRegistry.answerInstead(talking, call)
            }
        if (third != null) Tile(third.label, third.icon, Modifier.weight(1f)) { choose(third) }
    }
}

@Composable
internal fun Pill(
    icon: ImageVector?,
    label: String,
    paint: Pair<Color, Color>,
    modifier: Modifier,
    height: Dp = LocalCallSizes.current.pill,
    enabled: Boolean = true,
    says: String = label,
    shape: Shape = Corners.button(height),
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
                    style = if (height < 56.dp) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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

/** What fits under More. Each one shows only while this call and this phone can do it. */
internal enum class Extra { Message, Video, Record }

internal fun extrasOf(active: Boolean, number: Boolean, video: Boolean, record: Boolean): List<Extra> =
    buildList {
        if (number) add(Extra.Message)
        if (active && video) add(Extra.Video)
        if (active && record) add(Extra.Record)
    }

@Composable
private fun MoreSheet(extras: List<Extra>, who: String, asking: Boolean, close: () -> Unit, choose: (Extra) -> Unit) =
    ChirlSheet("More", close, "The call keeps going.") {
        Column {
            extras.forEach { extra ->
                when (extra) {
                    Extra.Message -> MenuRow(Glyph.Message, "Message", "Send $who a text while you talk") { choose(extra) }
                    Extra.Video ->
                        if (asking) MenuRow(Glyph.Video, "Switch to video", "Waiting for their answer")
                        else MenuRow(Glyph.Video, "Switch to video", "They are asked first") { choose(extra) }
                    Extra.Record -> MenuRow(Glyph.Record, "Record", "Ask everyone on the call first") { choose(extra) }
                }
            }
        }
        BigButton("Back to the call", tap = close)
    }

/** Shows for as long as the call is recorded, and stops it. */
@Composable
private fun Recording(call: Call) {
    val context = LocalContext.current
    val session = CallRecorder.session?.takeIf { it.call === call } ?: return
    var seconds by remember(session) { mutableLongStateOf(0) }
    LaunchedEffect(session) {
        while (true) {
            seconds = (android.os.SystemClock.elapsedRealtime() - session.since) / 1000
            delay(500)
        }
    }
    Pill(
        Glyph.Record, "Stop recording, " + callTime(seconds), MaterialTheme.colorScheme.let { it.errorContainer to it.onErrorContainer }, Modifier.fillMaxWidth(),
        height = 48.dp, says = "Stop recording",
    ) {
        CallRecorder.stop(context)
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
        LocalCallTone.current?.let { tone ->
            Pill(Glyph.Sim, label, tone.button to tone.text, Modifier.fillMaxWidth()) { call.phoneAccountSelected(line, false) }
        }
    }
}

/** Mute and Speaker first, in the same order every time. Only what this call can do is shown. */
@Composable
private fun Live(
    call: Call,
    status: Int,
    service: InCallService?,
    /** False while the call cannot take digits. */
    takes: Boolean,
    extras: Boolean,
    more: () -> Unit,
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
        // Its place is kept while the call is set up or on hold, so nothing moves under a finger.
        add { Tile("Keypad", Glyph.Dial, it, enabled = takes, tap = keypad) }
        if (!active && !held) return@buildList
        if (held || call.details.can(Call.Details.CAPABILITY_HOLD))
            add { Tile("Hold", Glyph.Pause, it, on = held) { if (held) call.unhold() else call.hold() } }
        // A phone line holds two calls, so joining them takes the place of adding one.
        if (CallRegistry.canMerge)
            add { Tile("Merge", Glyph.Merge, it) { CallRegistry.merge() } }
        else if (CallRegistry.other == null)
            add { Tile("Add call", Glyph.AddPerson, it) { openKeypad(context) } }
        if (extras) add { Tile("More", Glyph.More, it, tap = more) }
    }
    val rows = if (tiles.size == 4) tiles.chunked(2) else tiles.chunked(3)
    rows.forEach { row ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GAP)) { row.forEach { it(Modifier.weight(1f)) } }
    }
}

/** One button in the tray: the icon inside it, the word under it. Both take the tap. */
@Composable
internal fun Tile(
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
                .background(back, Corners.button(60.dp)),
            Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(28.dp), ink.copy(alpha = seen))
        }
        Capped {
            Text(
                label,
                color = tone.text.copy(alpha = seen),
                style = MaterialTheme.typography.titleSmall,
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
                .background(back, if (tone?.round == true) CircleShape else Corners.button(56.dp)),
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
