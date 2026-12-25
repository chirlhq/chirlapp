@file:Suppress("DEPRECATION")

package app.chirl.fake

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.*
import android.view.Surface

/**
 * Two pretend SIMs. Calls through them run in Android's real call system, so the screens, alerts and
 * history can be checked without a phone line. A number ending in 9 refuses video,
 * and one ending in 8 never picks up.
 */
class FakeCarrier : ConnectionService() {
    override fun onCreateOutgoingConnection(
        account: PhoneAccountHandle?,
        request: ConnectionRequest,
    ): Connection =
        Line(request.videoState).also {
            it.setAddress(request.address, TelecomManager.PRESENTATION_ALLOWED)
            it.setDialing()
            join(it)
            if (request.address?.schemeSpecificPart?.endsWith('8') != true)
                main.postDelayed({ if (it.state == Connection.STATE_DIALING) it.setActive() }, 3_000)
        }

    override fun onCreateIncomingConnection(
        account: PhoneAccountHandle?,
        request: ConnectionRequest,
    ): Connection {
        val number = request.extras.getString("number").orEmpty()
        return Line(
                request.extras.getInt(
                    TelecomManager.EXTRA_INCOMING_VIDEO_STATE,
                    VideoProfile.STATE_AUDIO_ONLY,
                )
            )
            .also {
                it.setAddress(
                    Uri.fromParts("tel", number, null),
                    if (number.isEmpty()) TelecomManager.PRESENTATION_RESTRICTED
                    else TelecomManager.PRESENTATION_ALLOWED,
                )
                if (android.os.Build.VERSION.SDK_INT >= 30 && request.extras.getBoolean("forged"))
                    it.callerNumberVerificationStatus = Connection.VERIFICATION_STATUS_FAILED
                it.setRinging()
                join(it)
            }
    }

    private fun join(line: Line) {
        lines += line
        lines.forEach { it.setConferenceables(lines.filter { other -> other !== it }) }
    }

    override fun onConference(first: Connection, second: Connection) {
        val group =
            object : Conference((first as Line).account) {
                override fun onDisconnect() {
                    connections.toList().forEach { (it as Line).end(DisconnectCause.LOCAL) }
                    setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
                    destroy()
                }
            }
        group.addConnection(first)
        group.addConnection(second)
        group.setActive()
        addConference(group)
    }

    inner class Line(state: Int) : Connection() {
        val account = handle(this@FakeCarrier, 1)

        init {
            connectionCapabilities =
                CAPABILITY_HOLD or
                    CAPABILITY_SUPPORT_HOLD or
                    CAPABILITY_MUTE or
                    CAPABILITY_RESPOND_VIA_TEXT or
                    CAPABILITY_SUPPORTS_VT_LOCAL_BIDIRECTIONAL or
                    CAPABILITY_SUPPORTS_VT_REMOTE_BIDIRECTIONAL
            audioModeIsVoip = false
            videoProvider = Pictures(this)
            videoState = state
        }

        fun end(cause: Int) {
            lines -= this
            setDisconnected(DisconnectCause(cause))
            destroy()
        }

        override fun onAnswer(state: Int) {
            videoState = state
            setActive()
        }

        override fun onReject() = end(DisconnectCause.REJECTED)

        override fun onDisconnect() = end(DisconnectCause.LOCAL)

        override fun onAbort() = end(DisconnectCause.CANCELED)

        override fun onHold() = setOnHold()

        override fun onUnhold() {
            lines.filter { it !== this && it.state == STATE_ACTIVE }.forEach { it.setOnHold() }
            setActive()
        }
    }

    /** Draws moving colours where the pictures of both people would be. */
    class Pictures(private val line: Line) : Connection.VideoProvider() {
        private var remote: Surface? = null
        private var own: Surface? = null
        private var camera: String? = null
        private var frame = 0
        private val paint = Paint()
        private val tick =
            object : Runnable {
                override fun run() {
                    frame++
                    remote?.let { draw(it, 0xff3f6552.toInt(), "Them") }
                    if (camera != null) own?.let { draw(it, 0xff4a5f7a.toInt(), "You $camera") }
                    if (remote != null || own != null) main.postDelayed(this, 80)
                }
            }

        private fun draw(surface: Surface, color: Int, text: String) {
            try {
                val canvas = surface.lockCanvas(null)
                canvas.drawColor(color)
                paint.color = 0xffffe1be.toInt()
                val x = canvas.width * (.5f + .2f * kotlin.math.sin(frame / 8f))
                canvas.drawCircle(x, canvas.height * .42f, canvas.width * .18f, paint)
                paint.color = Color.WHITE
                paint.textSize = canvas.width * .08f
                canvas.drawText(text, canvas.width * .08f, canvas.height * .62f, paint)
                surface.unlockCanvasAndPost(canvas)
            } catch (_: IllegalArgumentException) {
                // The view has just gone.
            } catch (_: IllegalStateException) {
                // The view has just gone.
            }
        }

        private fun run() {
            main.removeCallbacks(tick)
            main.post(tick)
        }

        override fun onSetCamera(id: String?) {
            camera = id
            run()
        }

        override fun onSetPreviewSurface(surface: Surface?) {
            own = surface
            run()
        }

        override fun onSetDisplaySurface(surface: Surface?) {
            remote = surface
            run()
        }

        override fun onSetDeviceOrientation(rotation: Int) {}

        override fun onSetZoom(value: Float) {}

        override fun onSendSessionModifyRequest(from: VideoProfile, to: VideoProfile) {
            val more = to.videoState and from.videoState.inv() != 0
            main.postDelayed(
                {
                    if (more && line.address?.schemeSpecificPart?.endsWith("9") == true)
                        receiveSessionModifyResponse(
                            SESSION_MODIFY_REQUEST_REJECTED_BY_REMOTE,
                            to,
                            from,
                        )
                    else {
                        line.videoState = to.videoState
                        receiveSessionModifyResponse(SESSION_MODIFY_REQUEST_SUCCESS, to, to)
                    }
                },
                if (more) 1_500 else 100,
            )
        }

        override fun onSendSessionModifyResponse(profile: VideoProfile) {
            line.videoState = profile.videoState
        }

        override fun onRequestCameraCapabilities() {}

        override fun onRequestConnectionDataUsage() {}

        override fun onSetPauseImage(uri: Uri?) {}
    }

    companion object {
        val lines = mutableListOf<Line>()
        val main = Handler(Looper.getMainLooper())

        fun handle(context: Context, sim: Int) =
            PhoneAccountHandle(ComponentName(context, FakeCarrier::class.java), "fake$sim")
    }
}

/**
 * adb shell am broadcast -n app.chirl/.fake.FakeCarrierControl -a setup|remove|ring|video|end
 */
class FakeCarrierControl : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(TelecomManager::class.java)
        val sim = intent.getIntExtra("sim", 1)
        when (intent.action) {
            "setup" ->
                for (i in 1..2) {
                    var can = PhoneAccount.CAPABILITY_CALL_PROVIDER
                    if (i == 1)
                        can =
                            can or
                                PhoneAccount.CAPABILITY_VIDEO_CALLING or
                                PhoneAccount.CAPABILITY_SUPPORTS_VIDEO_CALLING
                    manager.registerPhoneAccount(
                        PhoneAccount.builder(FakeCarrier.handle(context, i), "Fake SIM $i")
                            .setCapabilities(can)
                            .addSupportedUriScheme("tel")
                            .build()
                    )
                }
            // Records the emulator's microphone in place of the call.
            "record" ->
                app.chirl.recording.CallRecorder.trial =
                    android.media.MediaRecorder.AudioSource.MIC
            "speech" ->
                app.chirl.recording.Speech.trial =
                    ComponentName(context, FakeSpeech::class.java)
            "remove" ->
                for (i in 1..2) manager.unregisterPhoneAccount(FakeCarrier.handle(context, i))
            "ring" ->
                manager.addNewIncomingCall(
                    FakeCarrier.handle(context, sim),
                    Bundle().apply {
                        putString("number", intent.getStringExtra("number"))
                        putBoolean("forged", intent.getBooleanExtra("forged", false))
                        if (intent.getBooleanExtra("video", false))
                            putInt(
                                TelecomManager.EXTRA_INCOMING_VIDEO_STATE,
                                VideoProfile.STATE_BIDIRECTIONAL,
                            )
                    },
                )
            // The other person asks for video.
            "video" ->
                FakeCarrier.lines
                    .lastOrNull()
                    ?.videoProvider
                    ?.receiveSessionModifyRequest(VideoProfile(VideoProfile.STATE_BIDIRECTIONAL))
            "end" -> FakeCarrier.lines.toList().forEach { it.end(DisconnectCause.MISSED) }
        }
    }
}
