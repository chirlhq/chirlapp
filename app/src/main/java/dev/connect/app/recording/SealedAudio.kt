package dev.connect.app.recording

import android.media.MediaDataSource
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Audio is encrypted in pieces, so playing from the middle doesn't need the whole file. Each file has
 * its own random key and each piece is written once, so the piece number is a safe nonce. The key is
 * in [Recordings], which Android Keystore protects.
 */
private const val PIECE = 16 * 1024
private const val TAG = 16

private fun cipher(mode: Int, key: ByteArray, piece: Long): Cipher =
    Cipher.getInstance("AES/GCM/NoPadding").apply {
        val nonce = ByteBuffer.allocate(12).putInt(0).putLong(piece).array()
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG * 8, nonce))
    }

internal class SealedWriter(file: File, private val key: ByteArray) : OutputStream() {
    private val out = file.outputStream()
    private val buffer = ByteArray(PIECE)
    private var held = 0
    private var piece = 0L

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var from = off
        var left = len
        while (left > 0) {
            val size = minOf(left, PIECE - held)
            b.copyInto(buffer, held, from, from + size)
            held += size
            from += size
            left -= size
            if (held == PIECE) seal()
        }
    }

    private fun seal() {
        if (held == 0) return
        out.write(cipher(Cipher.ENCRYPT_MODE, key, piece++).doFinal(buffer, 0, held))
        held = 0
    }

    override fun close() =
        out.use {
            seal()
            it.fd.sync()
        }
}

internal class SealedReader(file: File, private val key: ByteArray) : MediaDataSource() {
    private val input = RandomAccessFile(file, "r")
    private val length = input.length()
    private var opened = -1L
    private var plain = ByteArray(0)

    override fun getSize(): Long {
        val rest = length % (PIECE + TAG)
        return length / (PIECE + TAG) * PIECE + maxOf(0, rest - TAG)
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (position >= getSize()) return -1
        val piece = position / PIECE
        if (piece != opened) {
            val start = piece * (PIECE + TAG)
            val sealed = ByteArray(minOf((PIECE + TAG).toLong(), length - start).toInt())
            input.seek(start)
            input.readFully(sealed)
            plain =
                try {
                    cipher(Cipher.DECRYPT_MODE, key, piece).doFinal(sealed)
                } catch (e: java.security.GeneralSecurityException) {
                    throw IOException(e)
                }
            opened = piece
        }
        val from = (position % PIECE).toInt()
        val count = minOf(size, plain.size - from)
        plain.copyInto(buffer, offset, from, from + count)
        return count
    }

    @Synchronized override fun close() = input.close()
}
