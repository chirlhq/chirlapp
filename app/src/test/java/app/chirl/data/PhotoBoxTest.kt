package app.chirl.data

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class PhotoBoxTest {
    private val words = "a long passphrase"
    private val key by lazy { newKey(words.toCharArray()) }
    private val head by lazy { sealArchive("{}".toByteArray(), key) }
    private val photos = listOf(ByteArray(0), ByteArray(200_000) { it.toByte() }, "small".toByteArray())
    private val file by lazy { ByteArrayOutputStream().also { writeBox(it, head, key, photos.asSequence()) }.toByteArray() }

    private fun read(bytes: ByteArray, count: Int = photos.size): List<ByteArray> {
        val input = bytes.inputStream()
        val (start, more) = readHead(input)
        assertTrue(more)
        return readPhotos(input, start, keyFor(start, words.toCharArray()), count).toList()
    }

    @Test
    fun photosComeBackInOrder() {
        val back = read(file)
        assertEquals(photos.size, back.size)
        photos.zip(back).forEach { (a, b) -> assertArrayEquals(a, b) }
    }

    @Test
    fun aBackupWithoutPhotosIsTheOrdinaryFile() {
        val (start, more) = readHead(head.inputStream())
        assertFalse(more)
        assertArrayEquals(head, start)
    }

    @Test
    fun aChangedCutOrLongerFileIsRefused() {
        fun refused(bytes: ByteArray, count: Int = photos.size) =
            assertThrows(ArchiveException::class.java) { read(bytes, count) }
        refused(file.copyOf().apply { this[lastIndex] = (last().toInt() xor 1).toByte() })
        refused(file.copyOf(file.size - 1))
        refused(file + 0)
        refused(file, photos.size - 1)
        refused(file, photos.size + 1)
    }

    @Test
    fun aPhotoFromAnotherBackupIsRefused() {
        val other = ByteArrayOutputStream().also { writeBox(it, sealArchive("{}".toByteArray(), key), key, photos.asSequence()) }.toByteArray()
        val mixed = file.copyOf(9 + head.size) + other.copyOfRange(9 + head.size, other.size)
        assertThrows(ArchiveException::class.java) { read(mixed) }
    }
}
