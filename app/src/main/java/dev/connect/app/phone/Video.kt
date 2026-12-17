@file:Suppress("DEPRECATION")

package dev.connect.app.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.*
import android.telecom.Connection.VideoProvider
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.connect.app.*

/** The video part of one call over the mobile network. Android passes the pictures through. */
internal class VideoLink(val call: Call, val video: InCallService.VideoCall) {
    /** The other person asks for this kind of call, and waits for an answer. */
    var request by mutableStateOf<VideoProfile?>(null)
        private set

    /** We asked for video and wait for the other person. */
    var asking by mutableStateOf(false)
        private set

    var notice by mutableStateOf<String?>(null)
    var peer by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    var camera by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    var front by mutableStateOf(true)
        private set

    /** The other camera is starting, and its picture has not arrived yet. */
    var turning by mutableStateOf(false)
        private set

    private var using: Lens? = null
    private var preview: Pair<SurfaceTexture, Surface>? = null

    // The network names its picture size after a camera is chosen, and the preview follows that.
    private var settling = true
    private var arrived = false
    private var tries = 0
    private var changed = 0L
    private val later = Handler(Looper.getMainLooper())
    private val settle = Runnable { settled() }
    private val turned = Runnable { turning = false }

    /** No picture came, so the camera is open but idle. Start again from an empty preview. */
    private val nudge = Runnable {
        if (using == null || arrived || preview == null || tries++ >= 2) return@Runnable
        video.setPreviewSurface(null)
        give()
    }

    private val callback =
        object : InCallService.VideoCall.Callback() {
            override fun onSessionModifyRequestReceived(profile: VideoProfile) {
                // Turning video off needs no permission from us.
                if (VideoProfile.isVideo(profile.videoState) && !grows(profile)) {
                    video.sendSessionModifyResponse(profile)
                } else if (VideoProfile.isVideo(profile.videoState)) request = profile
                else video.sendSessionModifyResponse(profile)
            }

            override fun onSessionModifyResponseReceived(
                status: Int,
                requested: VideoProfile?,
                response: VideoProfile?,
            ) {
                asking = false
                if (status != VideoProvider.SESSION_MODIFY_REQUEST_SUCCESS)
                    notice =
                        when (status) {
                            VideoProvider.SESSION_MODIFY_REQUEST_REJECTED_BY_REMOTE ->
                                "They chose to stay on voice"
                            VideoProvider.SESSION_MODIFY_REQUEST_TIMED_OUT -> "No answer to video"
                            else -> "Couldn’t change to video"
                        }
            }

            override fun onCallSessionEvent(event: Int) {
                if (
                    event == VideoProvider.SESSION_EVENT_CAMERA_FAILURE ||
                        event == VideoProvider.SESSION_EVENT_CAMERA_PERMISSION_ERROR
                )
                    notice = "The camera isn’t available"
            }

            override fun onPeerDimensionsChanged(width: Int, height: Int) {
                if (width > 0 && height > 0) peer = width to height
            }

            override fun onVideoQualityChanged(quality: Int) {}

            override fun onCallDataUsageChanged(usage: Long) {}

            override fun onCameraCapabilitiesChanged(capabilities: VideoProfile.CameraCapabilities) {
                if (capabilities.width <= 0 || capabilities.height <= 0) return
                camera = capabilities.width to capabilities.height
                if (settling) settled() else size()
            }
        }

    init {
        video.registerCallback(callback)
    }

    fun close() {
        later.removeCallbacksAndMessages(null)
        video.unregisterCallback(callback)
    }

    private fun settled() {
        later.removeCallbacks(settle)
        settling = false
        give()
    }

    /** Each camera starts only after it gets the preview, even if the one before had the same. */
    private fun give() {
        size()
        val now = preview ?: return
        video.setPreviewSurface(now.second)
        later.removeCallbacks(nudge)
        if (using != null && !arrived) later.postDelayed(nudge, 1_500)
    }

    /** Android sets the size of the view again when the view changes, so this follows each change. */
    fun size() {
        val (w, h) = previewSize(using?.sizes.orEmpty(), camera ?: (640 to 480))
        preview?.first?.setDefaultBufferSize(w, h)
    }

    fun show(texture: SurfaceTexture?, surface: Surface?) {
        preview = if (texture == null || surface == null) null else texture to surface
        if (preview != null) {
            if (!settling) give()
        } else {
            later.removeCallbacks(nudge)
            video.setPreviewSurface(null)
        }
    }

    /** A picture arrived. The last ones of the old camera can still come after the change. */
    fun drawn() {
        if (arrived || settling || SystemClock.uptimeMillis() - changed < 350) return
        arrived = true
        later.removeCallbacks(nudge)
        later.removeCallbacks(turned)
        turning = false
    }

    private fun grows(profile: VideoProfile) =
        (profile.videoState and VideoProfile.STATE_BIDIRECTIONAL) and
            call.details.videoState.inv() != 0

    private fun ask(state: Int) {
        notice = null
        asking = state and call.details.videoState.inv() != 0
        video.sendSessionModifyRequest(VideoProfile(state))
    }

    fun start() = ask(VideoProfile.STATE_BIDIRECTIONAL)

    fun stopCamera() =
        ask(call.details.videoState and VideoProfile.STATE_TX_ENABLED.inv())

    fun voiceOnly() = ask(VideoProfile.STATE_AUDIO_ONLY)

    /** [camera] is false when the person accepts without showing themselves. */
    fun accept(camera: Boolean) {
        val wanted = request ?: return
        request = null
        video.sendSessionModifyResponse(
            if (camera) wanted else VideoProfile(wanted.videoState and VideoProfile.STATE_TX_ENABLED.inv())
        )
    }

    fun refuse() {
        request = null
        video.sendSessionModifyResponse(VideoProfile(call.details.videoState))
    }

    fun useCamera(lenses: List<Lens>, on: Boolean) {
        val lens = if (on) lenses.firstOrNull { it.front == front } ?: lenses.firstOrNull() else null
        if (on && lens == null) notice = "The camera isn’t available"
        if (lens?.id == using?.id) return
        using = lens
        settling = true
        arrived = false
        tries = 0
        changed = SystemClock.uptimeMillis()
        later.removeCallbacks(settle)
        later.removeCallbacks(nudge)
        if (lens != null) size()
        video.setCamera(lens?.id)
        if (lens == null) return
        video.requestCameraCapabilities()
        // Some networks never name a size.
        later.postDelayed(settle, 800)
    }

    fun flip(lenses: List<Lens>) {
        if (turning || using == null || lenses.none { it.front != front }) return
        front = !front
        turning = true
        later.postDelayed(turned, 4_000)
        useCamera(lenses, true)
    }
}

internal fun Context.cameraAllowed() =
    checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

internal val Call.sends
    get() = VideoProfile.isTransmissionEnabled(details.videoState)
internal val Call.receives
    get() = VideoProfile.isReceptionEnabled(details.videoState)
internal val Call.video
    get() = VideoProfile.isVideo(details.videoState)

/** Both sides and the network can change this voice call to video. */
internal fun Call.canAddVideo() =
    videoCall != null &&
        details.can(Call.Details.CAPABILITY_SUPPORTS_VT_LOCAL_BIDIRECTIONAL) &&
        details.can(Call.Details.CAPABILITY_SUPPORTS_VT_REMOTE_RX)

/** Runs the action with the answer. It asks for the camera only when it is first needed. */
@Composable
internal fun rememberCamera(): ((Boolean) -> Unit) -> Unit {
    val context = LocalContext.current
    var next by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            next?.invoke(it)
            next = null
        }
    return { action ->
        if (context.cameraAllowed()) action(true)
        else {
            next = action
            launcher.launch(Manifest.permission.CAMERA)
        }
    }
}

/** [turn] is for our own camera, whose picture stays upright for a phone held upright. */
@Composable
private fun Picture(
    size: Pair<Int, Int>?,
    modifier: Modifier,
    turn: Int = 0,
    resized: () -> Unit = {},
    drawn: () -> Unit = {},
    attach: (SurfaceTexture?, Surface?) -> Unit,
) {
    val attached by rememberUpdatedState(attach)
    val changed by rememberUpdatedState(resized)
    val frame by rememberUpdatedState(drawn)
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
        modifier,
        update = {
            it.tag = size to turn
            it.fit()
        },
    )
}

@Suppress("UNCHECKED_CAST")
private fun TextureView.fit() {
    val (size, turn) = tag as? Pair<Pair<Int, Int>?, Int> ?: return
    if (width == 0 || height == 0) return
    val put = place(width to height, size ?: (3 to 4), turn)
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

/** A video call. The picture has the whole screen, and a tap hides everything else. */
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
    val colors = MaterialTheme.colorScheme
    val service = CallRegistry.service
    val camera = rememberCamera()
    val active = status == Call.STATE_ACTIVE
    // Nobody should look at a blank picture while the other side is still ringing.
    val large = !active || !call.receives
    var hidden by remember(call) { mutableStateOf(false) }
    val quiet = hidden && active && call.receives
    LaunchedEffect(call) { camera { if (!it) link.stopCamera() } }
    val lenses by produceState(Lenses.known) { value = Lenses.load(context) }
    LifecycleStartEffect(call, call.sends, lenses) {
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
        val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val light = bars?.isAppearanceLightStatusBars == true
        // The picture is dark in both themes.
        bars?.isAppearanceLightStatusBars = false
        onDispose {
            view.keepScreenOn = false
            bars?.isAppearanceLightStatusBars = light
        }
    }
    Surface(Modifier.fillMaxSize(), color = Color(0xff101311), contentColor = Color.White) {
        BoxWithConstraints(Modifier.clickable(onClickLabel = "Show or hide controls") { hidden = !hidden }) {
            val room = constraints.maxWidth to constraints.maxHeight
            val lying = maxWidth > maxHeight
            var top by remember { mutableIntStateOf(0) }
            // The height of the buttons, or their width when the phone lies on its side.
            var panel by remember(lying) { mutableIntStateOf(0) }
            // A picture that leaves space moves up into the part that the buttons do not cover.
            fun lift(picture: Pair<Int, Int>?, turn: Int = 0): Float {
                if (quiet || picture == null) return 0f
                val put = place(room, picture, turn)
                return if (lying) -minOf((room.first - put.width) / 2, panel / 2f).coerceAtLeast(0f)
                else -minOf((room.second - put.height) / 2, (panel - top) / 2f).coerceAtLeast(0f)
            }
            // The camera names its size lying down, and the picture is upright.
            val own = link.camera?.let { (w, h) -> minOf(w, h) to maxOf(w, h) }
            val theirs by animateFloatAsState(lift(link.peer), label = "Their picture")
            val mine by animateFloatAsState(if (large) lift(own ?: (3 to 4), turn) else 0f, label = "Our picture")
            val seen by
                animateFloatAsState(// Not quite gone, because Android stops reporting pictures of a view that is.
                    if (link.turning) .02f else 1f, tween(if (link.turning) 90 else 220), label = "Camera")
            if (call.receives)
                Picture(link.peer, Modifier.fillMaxSize().graphicsLayer { if (lying) translationX = theirs else translationY = theirs }) { _, it ->
                    link.video.setDisplaySurface(it)
                }
            if (call.sends)
                Picture(
                    own,
                    (if (large) Modifier.fillMaxSize()
                    else
                        Modifier.safeDrawingPadding()
                            .padding(top = 72.dp, start = 16.dp, end = 16.dp)
                            .align(if (lying) Alignment.TopStart else Alignment.TopEnd)
                            .then(if (lying) Modifier.size(152.dp, 114.dp) else Modifier.size(114.dp, 152.dp))
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xff2a2f2c)))
                        .graphicsLayer {
                            alpha = seen
                            if (lying) translationX = mine else translationY = mine
                        },
                    turn,
                    link::size,
                    link::drawn,
                    link::show,
                )
            if (active && !call.receives)
                Text(
                    "Their camera is off",
                    Modifier.align(Alignment.Center)
                        .background(Color(0xcc101311), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            if (!quiet) {
                Row(
                    Modifier.fillMaxWidth()
                        .padding(end = if (lying) SIDE else 0.dp)
                        .onSizeChanged { top = it.height }
                        .background(Color(0x99101311))
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SpringIconButton(minimize) {
                        Icon(Icons.Outlined.KeyboardArrowDown, "Minimize", tint = Color.White)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            call.title(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(caption, style = MaterialTheme.typography.bodyMedium)
                    }
                    SpringIconButton({ link.flip(lenses.orEmpty()) }, enabled = call.sends && !link.turning) {
                        Icon(
                            Icons.Outlined.Cameraswitch,
                            "Switch camera",
                            tint = Color.White.copy(alpha = if (call.sends) 1f else .4f),
                        )
                    }
                }
                Surface(
                    if (lying)
                        Modifier.align(Alignment.CenterEnd).width(SIDE).fillMaxHeight().onSizeChanged { panel = it.width }
                    else Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { panel = it.height },
                    shape =
                        if (lying) RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
                        else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = colors.background,
                    contentColor = colors.onBackground,
                ) {
                    Column(
                        (if (lying)
                                Modifier.windowInsetsPadding(
                                        WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)
                                    )
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState())
                            else Modifier.navigationBarsPadding())
                            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    ) {
                        Notice(link)
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            maxItemsInEachRow = if (lying) 2 else 4,
                        ) {
                            val audio = CallRegistry.audio ?: service?.callAudioState
                            val muted = audio?.isMuted == true
                            Control(
                                "Mute",
                                if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                                muted,
                            ) {
                                service?.setMuted(!muted)
                            }
                            Control(
                                if (call.sends) "Camera" else "Camera off",
                                if (call.sends) Icons.Outlined.Videocam
                                else Icons.Outlined.VideocamOff,
                                !call.sends,
                                enabled = active,
                            ) {
                                if (call.sends) link.stopCamera()
                                else camera { if (it) link.start() }
                            }
                            AudioControl(service)
                            Control(
                                "Voice only",
                                Icons.Outlined.Phone,
                                false,
                                toggles = false,
                                enabled = active,
                            ) {
                                link.voiceOnly()
                            }
                        }
                        EndCall(call)
                    }
                }
            }
        }
    }
}

/** Width of the buttons beside the picture when the phone lies on its side. */
private val SIDE = 300.dp

/** What just happened to the video, for a few seconds. */
@Composable
internal fun Notice(link: VideoLink) {
    val text = if (link.asking) "Waiting for them to turn on video…" else link.notice
    LaunchedEffect(link.notice) {
        if (link.notice != null) {
            kotlinx.coroutines.delay(5_000)
            link.notice = null
        }
    }
    if (text != null)
        Text(
            text,
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
}

/** The other person wants to change the call to video. */
@Composable
internal fun VideoRequest(link: VideoLink) {
    if (link.request == null) return
    val camera = rememberCamera()
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = colors.raised,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(link.call.title() + " wants to switch to video")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpringTonalButton(link::refuse, Modifier.weight(1f).heightIn(min = ACTION)) {
                    Text("Stay on voice")
                }
                SpringButton(
                    { camera { link.accept(it) } },
                    Modifier.weight(1f).heightIn(min = ACTION),
                ) {
                    Text("Turn on video")
                }
            }
        }
    }
}
