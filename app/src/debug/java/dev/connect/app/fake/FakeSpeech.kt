package dev.connect.app.fake

import android.content.Intent
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlin.concurrent.thread

/** Measures the sound it gets and answers with fixed sentences, because it understands nothing. */
@androidx.annotation.RequiresApi(33)
class FakeSpeech : RecognitionService() {
    override fun onStartListening(intent: Intent, listener: Callback) {
        @Suppress("DEPRECATION")
        val audio =
            intent.getParcelableExtra<ParcelFileDescriptor>(RecognizerIntent.EXTRA_AUDIO_SOURCE)!!
        thread {
            val size = ParcelFileDescriptor.AutoCloseInputStream(audio).use { it.readBytes().size }
            listOf("This recording has ${size / 32_000} seconds of sound.", "Meet me at the cafe tomorrow at 6 pm.", "Bring the sketches.")
                .forEach {
                    listener.segmentResults(
                        Bundle().apply {
                            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(it))
                        }
                    )
                }
            listener.endOfSegmentedSession()
        }
    }

    override fun onCancel(listener: Callback) = Unit

    override fun onStopListening(listener: Callback) = Unit
}
