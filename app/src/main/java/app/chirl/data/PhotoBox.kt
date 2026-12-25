package app.chirl.data

import app.chirl.data.ArchiveException.Reason
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A backup with photos: an ordinary backup file first, then each photo locked on its own. Only one
 * photo is in memory at a time, so a large inbox needs no more room than a small one. A backup
 * without photos is still the ordinary file, which older versions of Chirl can open.
 */
private const val MARK = 0x4348524C // CHRL
private const val WITH_PHOTOS = 2
private const val HEAD_LIMIT = 64 * 1024 * 1024
private const val PHOTO_LIMIT = 32 * 1024 * 1024
private const val IV = 12
private const val TAG = 16

/** Ties a photo to its backup and its place there, so none can be swapped or moved. */
private fun Cipher.bind(head: ByteArray, index: Int) {
    updateAAD(head, 0, minOf(HEADER, head.size))
    updateAAD(ByteBuffer.allocate(4).putInt(index).array())
}

fun writeBox(out: OutputStream, head: ByteArray, key: ArchiveKey, photos: Sequence<ByteArray>, random: SecureRandom = SecureRandom()) {
    val data = DataOutputStream(out)
    data.writeInt(MARK)
    data.writeByte(WITH_PHOTOS)
    data.writeInt(head.size)
    data.write(head)
    photos.forEachIndexed { index, photo ->
        if (photo.size > PHOTO_LIMIT) throw ArchiveException(Reason.TooLarge)
        val iv = ByteArray(IV).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.key, "AES"), GCMParameterSpec(TAG * 8, iv))
        cipher.bind(head, index)
        val locked = cipher.doFinal(photo)
        data.writeInt(locked.size)
        data.write(iv)
        data.write(locked)
    }
    data.flush()
}

/** The ordinary backup at the start of [input], and whether photos follow it. */
fun readHead(input: InputStream): Pair<ByteArray, Boolean> {
    val start = input.readUpTo(5)
    val marked = start.size == 5 && ByteBuffer.wrap(start).int == MARK
    if (!marked || start[4].toInt() != WITH_PHOTOS) {
        val rest = input.readUpTo(HEAD_LIMIT + 1 - start.size)
        if (start.size + rest.size > HEAD_LIMIT) throw ArchiveException(Reason.TooLarge)
        return start + rest to false
    }
    val size = ByteBuffer.wrap(input.readUpTo(4).also { if (it.size < 4) damaged() }).int
    if (size !in 1..HEAD_LIMIT) damaged()
    return input.readUpTo(size).also { if (it.size < size) damaged() } to true
}

/** The [count] photos after the head, in order. A missing, extra or changed one is an error. */
fun readPhotos(input: InputStream, head: ByteArray, key: ArchiveKey, count: Int): Sequence<ByteArray> = sequence {
    val data = DataInputStream(input)
    try {
        repeat(count) { index ->
            val size = data.readInt()
            if (size !in TAG..PHOTO_LIMIT + TAG) damaged()
            val iv = ByteArray(IV).also(data::readFully)
            val locked = data.readUpTo(size).also { if (it.size < size) damaged() }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.key, "AES"), GCMParameterSpec(TAG * 8, iv))
            cipher.bind(head, index)
            yield(cipher.doFinal(locked))
        }
    } catch (_: GeneralSecurityException) {
        damaged()
    } catch (_: EOFException) {
        damaged()
    }
    if (data.read() >= 0) damaged()
}

/** Grows as it reads, so a damaged size cannot ask for memory that the file does not fill. */
private fun InputStream.readUpTo(size: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(minOf(size, 64 * 1024))
    val buffer = ByteArray(64 * 1024)
    while (out.size() < size) {
        val read = read(buffer, 0, minOf(buffer.size, size - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
