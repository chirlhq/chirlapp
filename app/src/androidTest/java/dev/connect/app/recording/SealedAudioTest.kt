package dev.connect.app.recording

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SealedAudioTest {
    private val file =
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "sealed-test")
    private val key = Random.nextBytes(32)

    @After fun clean() = check(!file.exists() || file.delete())

    private fun SealedReader.all(): ByteArray {
        val out = ByteArray(getSize().toInt())
        var at = 0
        while (at < out.size) at += readAt(at.toLong(), out, at, out.size - at)
        return out
    }

    @Test
    fun readsBackAnySizeFromAnyPlace() {
        for (size in listOf(0, 1, 16_383, 16_384, 16_385, 300_000)) {
            val data = Random.nextBytes(size)
            SealedWriter(file, key).use { out -> data.toList().chunked(7_001).forEach { out.write(it.toByteArray()) } }
            SealedReader(file, key).use {
                assertEquals(size.toLong(), it.getSize())
                assertArrayEquals(data, it.all())
                assertEquals(-1, it.readAt(size.toLong(), ByteArray(4), 0, 4))
                if (size > 70_000) {
                    val part = ByteArray(10)
                    it.readAt(70_000, part, 0, 10)
                    assertArrayEquals(data.copyOfRange(70_000, 70_010), part)
                }
            }
        }
    }

    @Test
    fun theFileShowsNothingAndRefusesChanges() {
        val data = "spoken words ".repeat(10_000).toByteArray()
        SealedWriter(file, key).use { it.write(data) }
        val raw = file.readBytes()
        assertFalse(String(raw, Charsets.ISO_8859_1).contains("spoken"))
        raw[100] = (raw[100] + 1).toByte()
        file.writeBytes(raw)
        assertThrows(IOException::class.java) { SealedReader(file, key).use { it.all() } }
        assertThrows(IOException::class.java) {
            SealedReader(file, Random.nextBytes(32)).use { it.all() }
        }
    }
}
