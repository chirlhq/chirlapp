@file:Suppress("DEPRECATION")

package app.chirl.phone

import app.chirl.look.*
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.telecom.*
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import kotlin.math.roundToInt
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import app.chirl.*

/** [turn] is for our own camera, whose picture stays upright for a phone held upright. */
@Composable
private fun Picture(
    size: Pair<Int, Int>?,
    modifier: Modifier,
    turn: Int = 0,
    fill: Boolean = false,
    resized: () -> Unit = {},
    drawn: () -> Unit = {},
    attach: (SurfaceTexture?, Surface?) -> Unit,
) {
    val attached by rememberUpdatedState(attach)
    val changed by rememberUpdatedState(resized)
    val frame by rememberUpdatedState(drawn)
    // A plain view hides its label and its tap from screen readers, so the box around it has them.
    Box(modifier) {
    AndroidView(
        { context ->
            TextureView(context).apply {
                surfaceTextureListener =
                    object : TextureView.SurfaceTextureListener {
                        private var surface: Surface? = null

                        override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
                            surface = Surface(t).also { attached(t, it) }
                            fit()
                        }

                        override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {
                            changed()
                            fit()
                        }

                        override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
                            attached(null, null)
                            surface?.release()
                            surface = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(t: SurfaceTexture) = frame()
                    }
            }
        },
        Modifier.fillMaxSize(),
        update = {
            it.tag = Shown(size, turn, fill)
            it.fit()
        },
    )
    }
}

private class Shown(val size: Pair<Int, Int>?, val turn: Int, val fill: Boolean)

private fun TextureView.fit() {
    val shown = tag as? Shown ?: return
    if (width == 0 || height == 0) return
    val put = place(width to height, shown.size ?: (3 to 4), shown.turn, shown.fill)
    setTransform(
        Matrix().apply {
            setScale(put.x, put.y, width / 2f, height / 2f)
            postRotate(put.degrees, width / 2f, height / 2f)
        }
    )
}

/** The rotation of the display in quarter turns. A half turn changes nothing else on the screen. */
@Composable
private fun rememberTurn(): Int {
    val view = LocalView.current
    var turn by remember { mutableIntStateOf(view.display?.rotation ?: Surface.ROTATION_0) }
    DisposableEffect(view) {
        val displays = view.context.getSystemService(DisplayManager::class.java)
        val listener =
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(id: Int) {}

                override fun onDisplayRemoved(id: Int) {}

                override fun onDisplayChanged(id: Int) {
                    view.display?.let { turn = it.rotation }
                }
            }
        displays.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { displays.unregisterDisplayListener(listener) }
    }
    return turn
}

private val Night = Color(0xff101311)
private val Shade = Color(0xb3101311)
private val VideoTone =
    CallTone(
        back = Night,
        text = Color.White,
        soft = Color(0xffc3c9c5),
        button = Color(0xff2b312e),
        strong = Color.White,
        onStrong = Night,
        round = true,
    )

private val BareTone =
    VideoTone.run { CallTone(back, text, soft, button, strong, onStrong, round = true, bare = true) }

/** The largest size with the shape of [picture] that fits in an area. */
internal fun frame(width: Float, height: Float, picture: Pair<Int, Int>): Pair<Float, Float> {
    val scale = minOf(width / picture.first, height / picture.second)
    return picture.first * scale to picture.second * scale
}

/** The corner nearest to a point in an area: 0 and 1 at the top, 2 and 3 at the bottom. */
internal fun corner(x: Float, y: Float, width: Float, height: Float): Int =
    (if (x > width / 2) 1 else 0) + (if (y > height / 2) 2 else 0)

/**
 * A video call. The picture is a card in the middle with the same space around it, so no button
 * covers a face. End call is in the centre, with the same number of buttons on both sides.
 */
@Composable
internal fun VideoScreen(
    call: Call,
    link: VideoLink,
    status: Int,
    caption: String,
    minimize: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val service = CallRegistry.service
    val camera = rememberCamera()
    val active = status == Call.STATE_ACTIVE
    var swapped by remember(call) { mutableStateOf(false) }
    // Nobody should look at a blank picture while the other side is still ringing.
    val mine = call.sends && (!active || (swapped && call.receives))
    var whole by remember(call) { mutableStateOf(false) }
    var peek by remember(call) { mutableStateOf(false) }
    val full = whole && (call.receives || mine)
    // Someone who listens to the screen would have no way to find the buttons again.
    val spoken =
        remember {
            context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
                .isTouchExplorationEnabled
        }
    val bars = !full || peek || spoken
    var place by remember(call) { mutableIntStateOf(3) }
    var allowed by remember { mutableStateOf(context.cameraAllowed()) }
    val refused = "Allow the camera for Chirl in Android settings"
    LaunchedEffect(call) {
        camera {
            allowed = it
            if (!it && call.sends) {
                link.stopCamera()
                link.notice = refused
            }
        }
    }
    val lenses by produceState(Lenses.known) { value = Lenses.load(context) }
    LifecycleStartEffect(call, call.sends, lenses, allowed) {
        lenses?.let { link.useCamera(it, call.sends && context.cameraAllowed()) }
        onStopOrDispose { link.useCamera(emptyList(), false) }
    }
    // Nobody holds the phone to their ear while they look at it. Headphones stay as they are.
    LaunchedEffect(call) {
        if ((CallRegistry.audio ?: service?.callAudioState)?.route == CallAudioState.ROUTE_EARPIECE)
            service?.setAudioRoute(CallAudioState.ROUTE_SPEAKER)
    }
    val turn = rememberTurn()
    LaunchedEffect(turn) { link.video.setDeviceOrientation(turn * 90) }
    // Android chooses the bar colours again after a turn.
    DisposableEffect(view, LocalConfiguration.current) {
        view.keepScreenOn = true
        val window = (view.context as? android.app.Activity)?.window
        val system = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val light = system?.isAppearanceLightStatusBars == true
        // The background is dark in both themes.
        system?.isAppearanceLightStatusBars = false
        onDispose {
            view.keepScreenOn = false
            system?.isAppearanceLightStatusBars = light
        }
    }
    val theirShape = link.peer ?: (3 to 4)
    // The camera names its size lying down, and its picture is upright for an upright phone.
    val upright = link.camera?.let { (w, h) -> minOf(w, h) to maxOf(w, h) } ?: (3 to 4)
    val ourShape = if (turn % 2 == 0) upright else upright.second to upright.first
    val seen by
        animateFloatAsState(
            // Not quite gone, because Android stops reporting pictures of a view that is.
            if (link.turning) .02f else 1f,
            tween(if (link.turning) 90 else 220),
            label = "Camera",
        )

    CompositionLocalProvider(LocalCallTone provides VideoTone) {
        Surface(Modifier.fillMaxSize(), color = Night, contentColor = Color.White) {
            BoxWithConstraints {
                val density = LocalDensity.current
                val direction = LocalLayoutDirection.current
                val lying = maxWidth > maxHeight
                // Space taken by the buttons on each side, in pixels.
                var top by remember(lying) { mutableIntStateOf(0) }
                var bottom by remember(lying) { mutableIntStateOf(0) }
                var left by remember(lying) { mutableIntStateOf(0) }
                var right by remember(lying) { mutableIntStateOf(0) }
                val safe = WindowInsets.safeDrawing
                val gap = with(density) { 12.dp.toPx() }
                val area =
                    if (bars)
                        Rect(
                            left + gap,
                            top + gap,
                            constraints.maxWidth - right - gap,
                            constraints.maxHeight - bottom - gap,
                        )
                    else
                        Rect(
                            safe.getLeft(density, direction) + gap,
                            safe.getTop(density) + gap,
                            constraints.maxWidth - safe.getRight(density, direction) - gap,
                            constraints.maxHeight - safe.getBottom(density) - gap,
                        )
                val (cardWidth, cardHeight) =
                    frame(
                        area.width.coerceAtLeast(1f),
                        area.height.coerceAtLeast(1f),
                        if (mine) ourShape else theirShape,
                    )
                val card = Rect(area.center - Offset(cardWidth / 2, cardHeight / 2), Size(cardWidth, cardHeight))
                val screen = Rect(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                val stage = if (full) screen else card
                // Beside a narrow card there is room for the small picture next to it.
                val home = if (full || lying) area else card.deflate(gap)
                val long = minOf(with(density) { 148.dp.toPx() }, minOf(card.width, card.height) * .46f)
                val (smallWidth, smallHeight) = frame(long, long, if (mine) theirShape else ourShape)
                val spot =
                    Rect(
                        Offset(
                            if (place % 2 == 0) home.left else home.right - smallWidth,
                            if (place < 2) home.top else home.bottom - smallHeight,
                        ),
                        Size(smallWidth, smallHeight),
                    )
                var drag by remember { mutableStateOf(Offset.Zero) }
                val now by rememberUpdatedState(spot to home)
                fun at(r: Rect, moved: Offset = Offset.Zero) =
                    Modifier.offset { IntOffset((r.left + moved.x).roundToInt(), (r.top + moved.y).roundToInt()) }
                        .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
                val large =
                    at(stage)
                        .clip(RoundedCornerShape(if (full) 0.dp else 28.dp))
                        .background(Color(0xff1b201d))
                        .clickable(
                            onClickLabel =
                                if (!full) "Fill the screen" else if (peek) "Hide buttons" else "Show buttons"
                        ) {
                            if (full) peek = !peek else { whole = true; peek = false }
                        }
                val small =
                    at(spot, drag)
                        .zIndex(1f)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragEnd = {
                                    val (from, within) = now
                                    val centre = from.center + drag - within.topLeft
                                    place = corner(centre.x, centre.y, within.width, within.height)
                                    drag = Offset.Zero
                                },
                                onDragCancel = { drag = Offset.Zero },
                            ) { change, by ->
                                change.consume()
                                drag += by
                            }
                        }
                        .border(2.dp, Night, RoundedCornerShape(20.dp))
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xff2b312e))
                        .clickable(onClickLabel = "Make this picture large") { swapped = !swapped }

                if (call.receives)
                    Picture(
                        link.peer,
                        (if (mine) small else large).semantics { contentDescription = "Video of " + call.title() },
                        fill = full && !mine,
                    ) { _, it ->
                        link.video.setDisplaySurface(it)
                    }
                else if (active)
                    Column(
                        large,
                        Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                        Alignment.CenterHorizontally,
                    ) {
                        Face(CallRegistry.people[call], 112.dp)
                        Text("Their camera is off", style = MaterialTheme.typography.titleMedium)
                    }
                if (call.sends)
                    Picture(
                        upright,
                        (if (mine) large else small)
                            .semantics { contentDescription = "Your camera" }
                            .graphicsLayer { alpha = seen },
                        turn,
                        fill = full && mine,
                        link::size,
                        link::drawn,
                        link::show,
                    )

                if (!bars) return@BoxWithConstraints
                val audio = CallRegistry.audio ?: service?.callAudioState
                val muted = audio?.isMuted == true
                val back = if (full) Modifier.background(Shade) else Modifier
                val mute: @Composable RowScope.() -> Unit = {
                    Control("Mute", if (muted) Glyph.MicOff else Glyph.Mic, muted) {
                        service?.setMuted(!muted)
                    }
                }
                val lens: @Composable RowScope.() -> Unit = {
                    Control(
                        if (call.sends) "Camera" else "Camera off",
                        if (call.sends) Glyph.Video else Glyph.VideoOff,
                        !call.sends,
                        enabled = active,
                    ) {
                        if (call.sends) link.stopCamera() else camera {
                            allowed = it
                            if (it) link.start() else link.notice = refused
                        }
                    }
                }
                val flip: @Composable RowScope.() -> Unit = {
                    Control(
                        "Flip",
                        Glyph.Flip,
                        false,
                        enabled = call.sends && !link.turning,
                        toggles = false,
                    ) {
                        link.flip(lenses.orEmpty())
                    }
                }
                val names: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            call.title(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            caption,
                            maxLines = 1,
                            style = MaterialTheme.typography.bodyMedium,
                            color = VideoTone.soft,
                        )
                    }
                }
                val fillIcon = if (full) Glyph.Narrow else Glyph.Wide
                val fillLabel = if (full) "Show whole picture" else "Fill the screen"
                val fillTap = {
                    whole = !full
                    peek = false
                }
                val canFill = call.receives || mine
                if (lying) {
                    @Composable
                    fun Rail(modifier: Modifier, vararg items: @Composable RowScope.() -> Unit) =
                        Column(
                            modifier.fillMaxHeight().then(back).verticalScroll(rememberScrollState()),
                            Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                            Alignment.CenterHorizontally,
                        ) {
                            items.forEach { Row(Modifier.width(84.dp), content = it) }
                        }
                    // Four buttons must fit, because End call is the last of them.
                    val words = 61.dp + 20.dp * minOf(density.fontScale, 1.3f)
                    val bare = maxHeight < words * 4 + 50.dp
                    CompositionLocalProvider(LocalCallTone provides if (bare) BareTone else VideoTone) {
                    Rail(
                        Modifier.align(Alignment.CenterStart)
                            .onSizeChanged { left = it.width }
                            .windowInsetsPadding(safe.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                            .padding(start = 8.dp),
                        {
                            Control("Minimize", Glyph.Down, false, toggles = false, tap = minimize)
                        },
                        mute,
                        lens,
                        {
                            Control("Voice only", Glyph.Phone, false, active, false) { link.voiceOnly() }
                        },
                    )
                    Rail(
                        Modifier.align(Alignment.CenterEnd)
                            .onSizeChanged { right = it.width }
                            .windowInsetsPadding(safe.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
                            .padding(end = 8.dp),
                        {
                            Control(if (full) "Fit" else "Fill", fillIcon, false, canFill, false, tap = fillTap)
                        },
                        flip,
                        { AudioControl(service) },
                        {
                            Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp), Alignment.CenterHorizontally) {
                                Hang(call, 60.dp)
                                if (!bare) Capped { Text("End", style = MaterialTheme.typography.labelLarge) }
                            }
                        },
                    )
                    }
                    Column(
                        Modifier.align(Alignment.TopCenter)
                            // Over the picture, which a navigation bar on one side moves.
                            .offset { IntOffset((left - right) / 2, 0) }
                            .onSizeChanged { top = it.height }
                            .windowInsetsPadding(safe.only(WindowInsetsSides.Top))
                            .padding(top = 4.dp)
                            .widthIn(max = 320.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        names(Modifier)
                        Notice(link, VideoTone.soft)
                        Night {
                            VideoRequest(link)
                            CallRegistry.other?.let { OtherCall(it) }
                        }
                    }
                } else {
                    Row(
                        Modifier.align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .onSizeChanged { top = it.height }
                            .then(back)
                            .windowInsetsPadding(safe.only(WindowInsetsSides.Top))
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        Arrangement.spacedBy(12.dp),
                        Alignment.CenterVertically,
                    ) {
                        TopButton(Glyph.Down, "Minimize", tap = minimize)
                        names(Modifier.weight(1f))
                        TopButton(fillIcon, fillLabel, canFill, fillTap)
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .onSizeChanged { bottom = it.height }
                            .then(back)
                            .windowInsetsPadding(safe.only(WindowInsetsSides.Bottom))
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Notice(link, VideoTone.soft)
                        Night {
                            VideoRequest(link)
                            CallRegistry.other?.let { OtherCall(it) }
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                            WideAction(
                                Glyph.Phone,
                                "Voice only",
                                VideoTone.button,
                                VideoTone.text,
                                Modifier.weight(1f),
                                50.dp,
                                small = true,
                                enabled = active,
                            ) {
                                link.voiceOnly()
                            }
                            WideAction(
                                Glyph.Message,
                                "Message",
                                VideoTone.button,
                                VideoTone.text,
                                Modifier.weight(1f),
                                50.dp,
                                small = true,
                                enabled = call.number().isNotBlank(),
                            ) {
                                openChat(context, call.number())
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            mute()
                            lens()
                            Box(Modifier.weight(1.15f), Alignment.Center) { Hang(call, 76.dp) }
                            flip()
                            AudioControl(service)
                        }
                    }
                }
            }
        }
    }
}

/** Cards from the ordinary call page in the colours of this one, which is dark in both themes. */
@Composable
private fun Night(content: @Composable () -> Unit) =
    MaterialTheme(
        MaterialTheme.colorScheme.copy(
            surfaceContainer = VideoTone.button,
            onSurface = VideoTone.text,
            onSurfaceVariant = VideoTone.soft,
            primary = VideoTone.strong,
            onPrimary = VideoTone.onStrong,
            secondaryContainer = VideoTone.strong,
            onSecondaryContainer = VideoTone.onStrong,
        ),
        content = content,
    )

@Composable
private fun Hang(call: Call, size: Dp) {
    val touches = remember { MutableInteractionSource() }
    FilledIconButton(
        { call.disconnect() },
        Modifier.size(size).squish(touches, .92f),
        shape = Corners.button(size),
        colors = IconButtonDefaults.filledIconButtonColors(CallColors.End, CallColors.OnEnd),
        interactionSource = touches,
    ) {
        Icon(Glyph.HangUp, "End call", Modifier.size(size * .46f))
    }
}
