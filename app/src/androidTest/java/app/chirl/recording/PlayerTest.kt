package app.chirl.recording

import android.media.AudioManager
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import app.chirl.model.AppGraph
import app.chirl.smart.Speed
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Plays a made-up sound in the test app, to see that the speed is real. */
class PlayerTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val context = tools.targetContext

    private fun <T> main(work: () -> T): T {
        var result: Result<T>? = null
        tools.runOnMainSync { result = runCatching(work) }
        return result!!.getOrThrow()
    }

    private fun tone(seconds: Int) =
        File(context.cacheDir, "tone.wav").also { file ->
            DataOutputStream(file.outputStream().buffered()).use { out ->
                fun little(value: Int, bytes: Int) = repeat(bytes) { out.write(value shr (8 * it)) }
                val size = seconds * 8000
                out.writeBytes("RIFF"); little(36 + size, 4); out.writeBytes("WAVEfmt "); little(16, 4); little(1, 2); little(1, 2)
                little(8000, 4); little(8000, 4); little(1, 2); little(8, 2); out.writeBytes("data"); little(size, 4)
                repeat(size) { out.write(128 + it % 20) }
            }
        }

    @Test
    fun speedChangesThePaceAndNeverStartsAPausedPlayer() {
        assumeTrue(context.packageName.endsWith(".gallery"))
        val recordings = AppGraph.of(context).recordings
        val sound = tone(60)
        val recording = runBlocking { recordings.add(Uri.fromFile(sound), "4155550166") }
        val player = main { Player(recordings, recording, context.getSystemService(AudioManager::class.java)) }
        fun now() = main { player.tick(); player.position }
        fun moved(): Long {
            Thread.sleep(700)
            val from = now()
            Thread.sleep(3000)
            return now() - from
        }
        try {
            main { player.play() }
            assertTrue("plays", main { player.playing })
            val normal = moved()
            main { player.speed = Speed.Faster }
            val faster = moved()
            main { player.speed = Speed.Slower }
            val slower = moved()
            assertTrue("$slower < $normal < $faster", slower < normal * 0.9 && faster > normal * 1.25)
            main { player.pause() }
            main { player.speed = Speed.Faster }
            Thread.sleep(300)
            val stood = now()
            Thread.sleep(1000)
            assertFalse(main { player.playing })
            assertEquals(stood, now())
        } finally {
            main { player.close() }
            runBlocking { recordings.delete(recording.id) }
            sound.delete()
        }
    }
}
