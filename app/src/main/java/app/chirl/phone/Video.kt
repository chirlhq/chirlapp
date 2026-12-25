@file:Suppress("DEPRECATION")

package app.chirl.phone

import app.chirl.look.*
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.*
import android.telecom.Connection.VideoProvider
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.chirl.*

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

/** What just happened to the video, for a few seconds. */
@Composable
internal fun Notice(link: VideoLink, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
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
            color = color,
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
            val already = link.call.video
            Text(link.call.title() + if (already) " asks you to turn on your camera" else " wants to switch to video")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpringTonalButton(link::refuse, Modifier.weight(1f).heightIn(min = ACTION)) {
                    Text(if (already) "Not now" else "Stay on voice")
                }
                SpringButton(
                    { camera { link.accept(it) } },
                    Modifier.weight(1f).heightIn(min = ACTION),
                ) {
                    Text(if (already) "Turn on" else "Turn on video")
                }
            }
        }
    }
}
