package app.chirl.data

import app.chirl.data.ArchiveException.Reason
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
internal const val HEADER = 37
private const val FILE_LIMIT = 64 * 1024 * 1024
private const val JSON_LIMIT = 4 * FILE_LIMIT
private val rounds = 100_000..5_000_000

internal fun damaged(): Nothing = throw ArchiveException(Reason.WrongPassphraseOrDamaged)

private const val ROUNDS = 600_000

/** A passphrase already turned into a key, so a backup can be made again without asking for it. */
class ArchiveKey(val salt: ByteArray, val key: ByteArray)

private fun derive(password: CharArray, salt: ByteArray, count: Int): ByteArray {
    val spec = PBEKeySpec(password, salt, count, 256)
    try {
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
    }
}

fun newKey(passphrase: CharArray, random: SecureRandom = SecureRandom()): ArchiveKey {
    val salt = ByteArray(16).also(random::nextBytes)
    return ArchiveKey(salt, derive(passphrase, salt, ROUNDS))
}

/** The key that [passphrase] gives for this file. */
fun keyFor(file: ByteArray, passphrase: CharArray): ArchiveKey {
    if (file.size < 4 || ByteBuffer.wrap(file).int != MAGIC) throw ArchiveException(Reason.NotABackup)
    if (file.size < 5) damaged()
    if (file[4].toInt() and 255 > 1) throw ArchiveException(Reason.NewerVersion)
    if (file.size < HEADER) damaged()
    val fields = ByteBuffer.wrap(file, 5, HEADER - 5)
    val count = fields.int
    if (count !in rounds) damaged()
    val salt = ByteArray(16).also { fields.get(it) }
    return ArchiveKey(salt, derive(passphrase, salt, count))
}

/** [keyFor] gives the key for the salt and count that the header names. */
private fun crypt(mode: Int, header: ByteArray, input: ByteArray, offset: Int, keyFor: (ByteArray, Int) -> ByteArray): ByteArray {
    val fields = ByteBuffer.wrap(header)
    fields.position(5)
    val count = fields.int
    if (count !in rounds) damaged()
    val salt = ByteArray(16)
    val iv = ByteArray(12)
    fields.get(salt).get(iv)
    val key = keyFor(salt, count)
    try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(header)
        return cipher.doFinal(input, offset, input.size - offset)
    } finally {
        key.fill(0)
    }
}

fun sealArchive(
    json: ByteArray,
    passphrase: CharArray,
    random: SecureRandom = SecureRandom(),
    iterations: Int = ROUNDS,
): ByteArray = seal(json, ByteArray(16).also(random::nextBytes), iterations, random) { salt, count -> derive(passphrase, salt, count) }

/** The same file as with the passphrase itself, so the passphrase opens it. Each file has its own IV. */
fun sealArchive(json: ByteArray, key: ArchiveKey, random: SecureRandom = SecureRandom()): ByteArray =
    seal(json, key.salt, ROUNDS, random) { _, _ -> key.key.copyOf() }

private fun seal(json: ByteArray, salt: ByteArray, iterations: Int, random: SecureRandom, keyFor: (ByteArray, Int) -> ByteArray): ByteArray {
    require(iterations in rounds)
    if (json.size > JSON_LIMIT) throw ArchiveException(Reason.TooLarge)
    val header =
        ByteBuffer.allocate(HEADER).putInt(MAGIC).put(1.toByte()).putInt(iterations)
            .put(salt).put(ByteArray(12).also(random::nextBytes)).array()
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
    return header + crypt(Cipher.ENCRYPT_MODE, header, compressed.toByteArray(), 0, keyFor)
}

fun openArchive(file: ByteArray, passphrase: CharArray): ByteArray = unseal(file) { salt, count -> derive(passphrase, salt, count) }

/** Opens a file this phone made itself. */
fun openArchive(file: ByteArray, key: ArchiveKey): ByteArray =
    unseal(file) { salt, _ -> if (salt.contentEquals(key.salt)) key.key.copyOf() else damaged() }

private fun unseal(file: ByteArray, keyFor: (ByteArray, Int) -> ByteArray): ByteArray {
    if (file.size > FILE_LIMIT) throw ArchiveException(Reason.TooLarge)
    if (file.size < 4 || ByteBuffer.wrap(file).int != MAGIC) throw ArchiveException(Reason.NotABackup)
    if (file.size < 5) damaged()
    val version = file[4].toInt() and 255
    if (version > 1) throw ArchiveException(Reason.NewerVersion)
    if (version != 1 || file.size < HEADER + 16) damaged()
    try {
        val compressed = crypt(Cipher.DECRYPT_MODE, file.copyOf(HEADER), file, HEADER, keyFor)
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
