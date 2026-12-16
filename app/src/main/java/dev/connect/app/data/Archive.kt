package dev.connect.app.data

import dev.connect.app.data.ArchiveException.Reason
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class ArchiveException(val reason: Reason) : Exception() {
    enum class Reason { NotABackup, NewerVersion, WrongPassphraseOrDamaged, TooLarge }
}

private const val MAGIC = 0x4348524C // CHRL
private const val HEADER = 37
private const val FILE_LIMIT = 64 * 1024 * 1024
private const val JSON_LIMIT = 4 * FILE_LIMIT
private val rounds = 100_000..5_000_000

private fun damaged(): Nothing = throw ArchiveException(Reason.WrongPassphraseOrDamaged)

private fun crypt(mode: Int, header: ByteArray, password: CharArray, input: ByteArray, offset: Int): ByteArray {
    val fields = ByteBuffer.wrap(header)
    fields.position(5)
    val count = fields.int
    if (count !in rounds) damaged()
    val salt = ByteArray(16)
    val iv = ByteArray(12)
    fields.get(salt).get(iv)
    val spec = PBEKeySpec(password, salt, count, 256)
    try {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(header)
            return cipher.doFinal(input, offset, input.size - offset)
        } finally {
            key.fill(0)
        }
    } finally {
        spec.clearPassword()
    }
}

fun sealArchive(
    json: ByteArray,
    passphrase: CharArray,
    random: SecureRandom = SecureRandom(),
    iterations: Int = 600_000,
): ByteArray {
    require(iterations in rounds)
    if (json.size > JSON_LIMIT) throw ArchiveException(Reason.TooLarge)
    val header =
        ByteBuffer.allocate(HEADER).putInt(MAGIC).put(1.toByte()).putInt(iterations)
            .put(ByteArray(16).also(random::nextBytes)).put(ByteArray(12).also(random::nextBytes)).array()
    val compressed = ByteArrayOutputStream()
    GZIPOutputStream(compressed).use { gzip ->
        var offset = 0
        while (offset < json.size) {
            val size = minOf(8192, json.size - offset)
            gzip.write(json, offset, size)
            offset += size
            if (compressed.size() > FILE_LIMIT) throw ArchiveException(Reason.TooLarge)
        }
    }
    if (compressed.size() > FILE_LIMIT - HEADER - 16) throw ArchiveException(Reason.TooLarge)
    return header + crypt(Cipher.ENCRYPT_MODE, header, passphrase, compressed.toByteArray(), 0)
}

fun openArchive(file: ByteArray, passphrase: CharArray): ByteArray {
    if (file.size > FILE_LIMIT) throw ArchiveException(Reason.TooLarge)
    if (file.size < 4 || ByteBuffer.wrap(file).int != MAGIC) throw ArchiveException(Reason.NotABackup)
    if (file.size < 5) damaged()
    val version = file[4].toInt() and 255
    if (version > 1) throw ArchiveException(Reason.NewerVersion)
    if (version != 1 || file.size < HEADER + 16) damaged()
    try {
        val compressed = crypt(Cipher.DECRYPT_MODE, file.copyOf(HEADER), passphrase, file, HEADER)
        val output = ByteArrayOutputStream()
        GZIPInputStream(compressed.inputStream()).use { gzip ->
            val buffer = ByteArray(8192)
            while (true) {
                val size = gzip.read(buffer)
                if (size < 0) break
                if (size > JSON_LIMIT - output.size()) throw ArchiveException(Reason.TooLarge)
                output.write(buffer, 0, size)
            }
        }
        return output.toByteArray()
    } catch (_: GeneralSecurityException) {
        damaged()
    } catch (_: IOException) {
        damaged()
    }
}
