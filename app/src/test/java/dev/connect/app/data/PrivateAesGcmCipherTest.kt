package dev.connect.app.data

import javax.crypto.KeyGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PrivateAesGcmCipherTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = PrivateAesGcmCipher { key }

    @Test
    fun roundTripAuthenticatesKeyName() {
        val plaintext = "private message body".toByteArray()
        val ciphertext = cipher.encrypt("message:42".toByteArray(), plaintext)

        assertArrayEquals(plaintext, cipher.decrypt("message:42".toByteArray(), ciphertext))
        try {
            cipher.decrypt("message:43".toByteArray(), ciphertext)
            throw AssertionError("Changing the authenticated key name must fail")
        } catch (_: javax.crypto.AEADBadTagException) {
            // Expected. The value cannot be moved under a different logical key.
        }
    }

    @Test
    fun eachEncryptionUsesFreshIvAndRejectsTampering() {
        val aad = "otp".toByteArray()
        val value = "739204".toByteArray()
        val first = cipher.encrypt(aad, value)
        val second = cipher.encrypt(aad, value)
        assertNotEquals(first.toList(), second.toList())

        val modified = first.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        try {
            cipher.decrypt(aad, modified)
            throw AssertionError("Modified ciphertext must fail authentication")
        } catch (_: javax.crypto.AEADBadTagException) {
            // Expected authentication failure.
        }
    }
}
