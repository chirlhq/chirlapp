@file:Suppress("DEPRECATION")

package dev.connect.app.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraAccessException
import android.telecom.*
import android.telecom.Connection.VideoProvider
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
class VideoLink(val call: Call, val video: InCallService.VideoCall) {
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

    private var using: String? = null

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
                if (capabilities.width > 0) camera = capabilities.width to capabilities.height
            }
        }

    init {
        video.registerCallback(callback)
    }

    fun close() = video.unregisterCallback(callback)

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

    fun useCamera(context: Context, on: Boolean) {
        val id = if (on) cameraId(context, front) else null
        if (id == using) return
        using = id
        video.setCamera(id)
        if (id != null) video.requestCameraCapabilities()
        else if (on) notice = "The camera isn’t available"
    }

    fun flip(context: Context) {
        front = !front
        if (using != null) useCamera(context, true)
    }
}

private fun cameraId(context: Context, front: Boolean): String? =
    try {
        val manager = context.getSystemService(CameraManager::class.java)
        val wanted =
            if (front) CameraCharacteristics.LENS_FACING_FRONT
            else CameraCharacteristics.LENS_FACING_BACK
        manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == wanted
        } ?: manager.cameraIdList.firstOrNull()
    } catch (_: CameraAccessException) {
        null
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

/** Fills the view without stretching the picture. Null until the size is known. */
internal fun cover(view: Pair<Int, Int>, picture: Pair<Int, Int>): Pair<Float, Float> {
    val shown = view.first.toFloat() / view.second
    val real = picture.first.toFloat() / picture.second
    return if (real > shown) real / shown to 1f else 1f to shown / real
}

@Composable
private fun Picture(
    size: Pair<Int, Int>?,
    modifier: Modifier,
    mirrored: Boolean = false,
    attach: (Surface?) -> Unit,
) {
    val current by rememberUpdatedState(attach)
    AndroidView(
        { context ->
            TextureView(context).apply {
                surfaceTextureListener =
                    object : TextureView.SurfaceTextureListener {
                        private var surface: Surface? = null

                        override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
                            surface = Surface(t).also(current)
                            fit()
                        }

                        override fun onSurfaceTextureSizeChanged(
                            t: SurfaceTexture,
                            w: Int,
                            h: Int,
                        ) = fit()

                        override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
                            current(null)
                            surface?.release()
                            surface = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
                    }
            }
        },
        modifier,
        update = {
            it.tag = size to mirrored
            it.fit()
        },
    )
}

@Suppress("UNCHECKED_CAST")
private fun TextureView.fit() {
    val (size, mirrored) = tag as? Pair<Pair<Int, Int>?, Boolean> ?: return
    if (width == 0 || height == 0) return
    val (x, y) = if (size == null) 1f to 1f else cover(width to height, size)
    setTransform(
        Matrix().apply { setScale(if (mirrored) -x else x, y, width / 2f, height / 2f) }
    )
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
    LifecycleStartEffect(call, call.sends) {
        link.useCamera(context, call.sends && context.cameraAllowed())
        onStopOrDispose { link.useCamera(context, false) }
    }
    val turn = view.display?.rotation ?: Surface.ROTATION_0
    LaunchedEffect(turn) { link.video.setDeviceOrientation(turn * 90) }
    DisposableEffect(view) {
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
        Box(Modifier.clickable(onClickLabel = "Show or hide controls") { hidden = !hidden }) {
            if (call.receives)
                Picture(link.peer, Modifier.fillMaxSize()) { link.video.setDisplaySurface(it) }
            if (call.sends)
                Picture(
                    link.camera,
                    if (large) Modifier.fillMaxSize()
                    else
                        Modifier.safeDrawingPadding()
                            .padding(top = 72.dp, end = 16.dp)
                            .align(Alignment.TopEnd)
                            .size(104.dp, 148.dp)
                            .clip(RoundedCornerShape(20.dp)),
                    mirrored = link.front,
                ) {
                    link.video.setPreviewSurface(it)
                }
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
                        .background(Color(0x99101311))
                        .statusBarsPadding()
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
                    SpringIconButton({ link.flip(context) }, enabled = call.sends) {
                        Icon(
                            Icons.Outlined.Cameraswitch,
                            "Switch camera",
                            tint = Color.White.copy(alpha = if (call.sends) 1f else .4f),
                        )
                    }
                }
                Surface(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = colors.background,
                    contentColor = colors.onBackground,
                ) {
                    Column(
                        Modifier.navigationBarsPadding()
                            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Notice(link)
                        Row(Modifier.fillMaxWidth()) {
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
                        RoundAction(
                            Icons.Outlined.CallEnd,
                            "End call",
                            colors.error,
                            colors.onError,
                        ) {
                            call.disconnect()
                        }
                    }
                }
            }
        }
    }
}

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
