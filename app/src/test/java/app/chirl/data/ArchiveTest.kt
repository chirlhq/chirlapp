package app.chirl.data

import app.chirl.data.ArchiveException.Reason
import org.junit.Assert.*
import org.junit.Test

class ArchiveTest {
    private val password = "नमस्ते🔐".toCharArray()
    private val json = """{"text":"hello"}""".toByteArray()
    private val file by lazy { sealArchive(json, password, iterations = 100_000) }

    private fun failure(bytes: ByteArray, key: CharArray = password) =
        assertThrows(ArchiveException::class.java) { openArchive(bytes, key) }.reason

    private fun flip(index: Int) = file.copyOf().apply { this[index] = (this[index].toInt() xor 1).toByte() }

    @Test fun unicodeRoundTrip() = assertArrayEquals(json, openArchive(file, password))
    @Test fun wrongPassword() = assertEquals(Reason.WrongPassphraseOrDamaged, failure(file, "bad".toCharArray()))
    @Test fun header() { repeat(37) { failure(flip(it)) } }
    @Test fun body() = assertEquals(Reason.WrongPassphraseOrDamaged, failure(flip(37)))
    @Test fun tag() = assertEquals(Reason.WrongPassphraseOrDamaged, failure(flip(file.lastIndex)))
    @Test fun truncated() { for (size in 1 until file.size step 3) failure(file.copyOf(size)) }
    @Test fun empty() = assertEquals(Reason.NotABackup, failure(byteArrayOf()))
    @Test fun random() = assertEquals(Reason.NotABackup, failure(ByteArray(100) { it.toByte() }))
    @Test fun newer() = assertEquals(Reason.NewerVersion, failure(file.copyOf().apply { this[4] = 2 }))
    @Test fun freshSaltAndIv() {
        assertFalse(file.contentEquals(sealArchive(json, password, iterations = 100_000)))
    }
}

class ArchiveKeyTest {
    private val json = """{"text":"hello"}""".toByteArray()

    @Test
    fun aFileMadeWithTheKeyOpensWithThePassphrase() {
        val key = newKey("a long passphrase".toCharArray())
        val file = sealArchive(json, key)
        assertArrayEquals(json, openArchive(file, "a long passphrase".toCharArray()))
        assertArrayEquals(json, openArchive(file, key))
        assertFalse(file.contentEquals(sealArchive(json, key)))
        assertThrows(ArchiveException::class.java) { openArchive(file, newKey("another one".toCharArray())) }
    }
}
