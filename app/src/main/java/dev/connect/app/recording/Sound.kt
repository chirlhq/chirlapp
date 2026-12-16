package dev.connect.app.recording

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Decodes the audio to one channel. [take] gets samples, how many, and their rate. */
internal suspend fun decode(source: MediaDataSource, take: (ShortArray, Int, Int) -> Unit) =
    withContext(Dispatchers.Default) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(source)
            val track =
                (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
                } ?: throw IOException("no audio")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo()
            var fed = false
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!fed) {
                    val slot = codec.dequeueInputBuffer(5_000)
                    if (slot >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(slot)!!, 0)
                        fed = size < 0
                        codec.queueInputBuffer(
                            slot,
                            0,
                            maxOf(size, 0),
                            maxOf(extractor.sampleTime, 0),
                            if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0,
                        )
                        if (!fed) extractor.advance()
                    }
                }
                val slot = codec.dequeueOutputBuffer(info, 5_000)
                if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (slot >= 0) {
                    val samples = codec.getOutputBuffer(slot)!!.asShortBuffer()
                    val frames = info.size / 2 / channels
                    val mono = ShortArray(frames)
                    for (i in 0 until frames) {
                        var sum = 0
                        for (c in 0 until channels) sum += samples.get(i * channels + c)
                        mono[i] = (sum / channels).toShort()
                    }
                    codec.releaseOutputBuffer(slot, false)
                    if (frames > 0) take(mono, frames, rate)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { codec?.release() }
            extractor.release()
        }
    }

/** Joins readings into [bars] equal parts, with the loudest at 100. */
internal fun bars(readings: List<Int>, bars: Int): List<Int> {
    if (readings.isEmpty()) return emptyList()
    val joined =
        List(bars) { i ->
            val from = i * readings.size / bars
            val to = maxOf(from + 1, (i + 1) * readings.size / bars)
            readings.subList(from, minOf(to, readings.size)).max()
        }
    val top = maxOf(joined.max(), 1)
    return joined.map { it * 100 / top }
}

internal suspend fun peaks(source: MediaDataSource, count: Int = 36): List<Int> {
    val readings = ArrayList<Int>()
    var loud = 0
    var seen = 0
    decode(source) { samples, size, rate ->
        for (i in 0 until size) {
            loud = maxOf(loud, abs(samples[i].toInt()))
            if (++seen >= rate / 10) {
                readings += loud
                loud = 0
                seen = 0
            }
        }
    }
    if (seen > 0) readings += loud
    return bars(readings, count)
}

/** Speech to text by the recogniser on this phone. It never falls back to one on the internet. */
internal object Speech {
    class Failed(val reason: String, val model: Boolean = false) : Exception(reason)

    /** Set only by debug builds, for emulators without a speech service. */
    internal var trial: android.content.ComponentName? = null

    @RequiresApi(33)
    private fun create(context: Context) =
        trial?.let { SpeechRecognizer.createSpeechRecognizer(context, it) }
            ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(context)

    fun available(context: Context) =
        trial != null || Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    @RequiresApi(33)
    private fun ask() =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(
                RecognizerIntent.EXTRA_ENABLE_FORMATTING,
                RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY,
            )

    /** Asks the phone's speech service to fetch the model for the current language. */
    @RequiresApi(33)
    fun getModel(context: Context) {
        val recognizer = create(context)
        recognizer.triggerModelDownload(ask())
        recognizer.destroy()
    }

    @RequiresApi(33)
    suspend fun write(context: Context, source: MediaDataSource): List<String> = coroutineScope {
        val (read, write) = ParcelFileDescriptor.createPipe()
        val done = CompletableDeferred<List<String>>()
        val lines = ArrayList<String>()
        val recognizer =
            withContext(Dispatchers.Main) { create(context) }
        val feed =
            launch(Dispatchers.IO) {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(write).buffered(32 * 1024).use { out ->
                        // Recognisers expect 16 kHz.
                        var position = 0.0
                        decode(source) { samples, size, rate ->
                            while (position < size) {
                                val value = samples[position.toInt()].toInt()
                                out.write(value and 0xff)
                                out.write(value shr 8 and 0xff)
                                position += rate / 16_000.0
                            }
                            position -= size
                        }
                    }
                } catch (_: IOException) {
                    // The recogniser closed its end, and it reports why.
                }
            }
        try {
            withContext(Dispatchers.Main) {
                recognizer.setRecognitionListener(
                    object : RecognitionListener {
                        private fun keep(results: Bundle) {
                            results
                                .getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                ?.takeIf { it.isNotBlank() }
                                ?.let { lines += it }
                        }

                        override fun onSegmentResults(results: Bundle) = keep(results)

                        override fun onEndOfSegmentedSession() {
                            done.complete(lines)
                        }

                        override fun onResults(results: Bundle) {
                            keep(results)
                            done.complete(lines)
                        }

                        override fun onError(error: Int) {
                            val failure =
                                when (error) {
                                    SpeechRecognizer.ERROR_NO_MATCH,
                                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
                                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ->
                                        Failed("This phone can’t write down speech in your language.")
                                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                                        Failed("Your phone needs its speech model first.", true)
                                    else -> Failed("Your phone couldn’t write down this recording.")
                                }
                            if (failure == null) done.complete(lines)
                            else done.completeExceptionally(failure)
                        }

                        override fun onReadyForSpeech(params: Bundle?) = Unit

                        override fun onBeginningOfSpeech() = Unit

                        override fun onRmsChanged(rmsdB: Float) = Unit

                        override fun onBufferReceived(buffer: ByteArray?) = Unit

                        override fun onEndOfSpeech() = Unit

                        override fun onPartialResults(partialResults: Bundle?) = Unit

                        override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    }
                )
                recognizer.startListening(
                    ask()
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        .putExtra(
                            RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,
                            AudioFormat.ENCODING_PCM_16BIT,
                        )
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16_000)
                        .putExtra(
                            RecognizerIntent.EXTRA_SEGMENTED_SESSION,
                            RecognizerIntent.EXTRA_AUDIO_SOURCE,
                        )
                )
            }
            done.await()
        } finally {
            feed.cancel()
            runCatching { read.close() }
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { recognizer.destroy() }
        }
    }
}
