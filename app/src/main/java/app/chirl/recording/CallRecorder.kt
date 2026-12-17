package app.chirl.recording

import app.chirl.BuildConfig
import app.chirl.phone.CallRegistry
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.telecom.Call
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chirl.model.AppGraph
import app.chirl.phone.number
import app.chirl.phone.video
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android gives both sides of a call only to apps that came with the phone and hold
 * CAPTURE_AUDIO_OUTPUT. Anyone else gets silence, so the button is not shown there.
 */
object CallRecorder {
    class Session
    internal constructor(
        val call: Call,
        internal val id: String,
        internal val recorder: MediaRecorder,
        internal val copied: Deferred<Unit>,
        internal val sink: ParcelFileDescriptor,
        internal val others: Int,
    ) {
        val since = SystemClock.elapsedRealtime()
    }

    var session by mutableStateOf<Session?>(null)
        private set

    var notice by mutableStateOf<String?>(null)
    private var starting = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Set only by debug builds, to try the screens with a pretend carrier. */
    internal var trial: Int? = null

    fun supported(context: Context) =
        BuildConfig.CALL_RECORDING &&
            (trial != null ||
                context.checkSelfPermission(Manifest.permission.CAPTURE_AUDIO_OUTPUT) ==
                    PackageManager.PERMISSION_GRANTED)

    /** Call this only after the person confirmed that everyone agreed. */
    fun start(context: Context, call: Call) {
        if (session != null || starting || call.state != Call.STATE_ACTIVE) return
        val app = context.applicationContext
        val recordings = AppGraph.of(app).recordings
        starting = true
        notice = null
        scope.launch {
            var id: String? = null
            try {
                if (!withContext(Dispatchers.IO) { recordings.roomToRecord() }) {
                    notice = "Free up storage to record"
                    return@launch
                }
                val (recording, writer) = recordings.begin(call.number())
                id = recording.id
                val (source, sink) = ParcelFileDescriptor.createPipe()
                val copied =
                    scope.async(Dispatchers.IO) {
                        writer.use { out ->
                            ParcelFileDescriptor.AutoCloseInputStream(source).use { it.copyTo(out) }
                        }
                        Unit
                    }
                val recorder =
                    @Suppress("DEPRECATION")
                    if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(app) else MediaRecorder()
                try {
                    withContext(Dispatchers.IO) {
                        recorder.setAudioSource(trial ?: MediaRecorder.AudioSource.VOICE_CALL)
                        // This format needs no header at the end, so a crash loses only the last seconds.
                        recorder.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
                        recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                        recorder.setAudioSamplingRate(16_000)
                        recorder.setAudioEncodingBitRate(32_000)
                        recorder.setOutputFile(sink.fileDescriptor)
                        recorder.prepare()
                        recorder.start()
                    }
                } catch (e: Exception) {
                    recorder.release()
                    sink.close()
                    throw e
                }
                recorder.registerAudioRecordingCallback(
                    app.mainExecutor,
                    object : AudioManager.AudioRecordingCallback() {
                        override fun onRecordingConfigChanged(
                            configs: List<AudioRecordingConfiguration>
                        ) {
                            if (trial == null && configs.any { it.isClientSilenced })
                                stop(app, "Android blocked the recording")
                        }
                    },
                )
                recorder.setOnErrorListener { _, _, _ -> stop(app, "Recording stopped") }
                session = Session(call, recording.id, recorder, copied, sink, call.children.size)
                copied.invokeOnCompletion { failure ->
                    if (failure != null)
                        scope.launch { stop(app, "Recording stopped. Check your storage.") }
                }
                // The call may have ended while this was being prepared.
                follow(app, call)
                CallRegistry.recordingChanged()
            } catch (e: Exception) {
                id?.let { runCatching { recordings.delete(it) } }
                recordings.live = null
                notice = "This phone couldn’t record the call"
                if (e is kotlinx.coroutines.CancellationException) throw e
            } finally {
                starting = false
            }
        }
    }

    /** Only the people who agreed are recorded. Any other call, or someone joining, ends it. */
    fun follow(context: Context, current: Call?) {
        val now = session ?: return
        if (
            current !== now.call ||
                now.call.state != Call.STATE_ACTIVE ||
                now.call.children.size > now.others ||
                // The video screen has no recording sign.
                now.call.video
        )
            stop(context)
    }

    fun stop(context: Context, why: String? = null) {
        val ended = session ?: return
        session = null
        val length = SystemClock.elapsedRealtime() - ended.since
        scope.launch { CallRegistry.recordingChanged() }
        val recordings = AppGraph.of(context).recordings
        scope.launch {
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    // This throws when nothing was recorded yet.
                    runCatching { ended.recorder.stop() }
                    ended.recorder.release()
                    runCatching { ended.sink.close() }
                }
                val whole = runCatching { ended.copied.await() }.isSuccess
                val saved = runCatching {
                    // Zero makes the next load read the real length from what was written.
                    if (length < 1_000) recordings.delete(ended.id)
                    else recordings.change(ended.id) { it.copy(length = if (whole) length else 0) }
                }
                recordings.live = null
                notice =
                    why
                        ?: if (saved.isFailure) "The recording couldn’t be saved"
                        else if (length < 1_000) null else "Recording saved"
            }
        }
    }
}
