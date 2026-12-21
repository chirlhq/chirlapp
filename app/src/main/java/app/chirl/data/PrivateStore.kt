package app.chirl.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Synchronous encrypted storage for app-private values. */
class PrivateStore(context: Context) {
    private val store =
        PrivateFileStore(File(context.noBackupFilesDir, "private-store"), AndroidKeystoreCipher())

    fun read(key: String): String? = store.read(key)

    fun write(key: String, value: String) = store.write(key, value)

    fun readBytes(key: String): ByteArray? = store.readBytes(key)

    fun writeBytes(key: String, value: ByteArray) = store.writeBytes(key, value)

    fun remove(key: String) = store.remove(key)
}

/** Isolated storage and cipher boundary also used by local JVM tests. */
internal class PrivateFileStore(
    private val directory: File,
    private val cipher: PrivateValueCipher,
) {
    fun read(key: String): String? = readBytes(key)?.let { String(it, Charsets.UTF_8) }

    fun write(key: String, value: String) = writeBytes(key, value.toByteArray(Charsets.UTF_8))

    fun readBytes(key: String): ByteArray? {
        synchronized(lockFor(key)) {
            requireKey(key)
            val bytes =
                try {
                    atomicFile(key).openRead().use { it.readBytes() }
                } catch (_: java.io.FileNotFoundException) {
                    return null
                }
            return cipher.decrypt(key.toByteArray(Charsets.UTF_8), bytes)
        }
    }

    fun writeBytes(key: String, value: ByteArray) {
        synchronized(lockFor(key)) {
            requireKey(key)
            directory.mkdirs()
            val encrypted = cipher.encrypt(key.toByteArray(Charsets.UTF_8), value)
            val file = atomicFile(key)
            var output: FileOutputStream? = null
            try {
                output = file.startWrite()
                output.write(encrypted)
                file.finishWrite(output)
            } catch (failure: Throwable) {
                if (output != null) file.failWrite(output)
                throw failure
            }
        }
    }

    fun remove(key: String) {
        synchronized(lockFor(key)) {
            requireKey(key)
            atomicFile(key).delete()
        }
    }

    private fun atomicFile(key: String): AtomicFile = AtomicFile(File(directory, fileName(key)))

    private fun fileName(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) } + ".enc"
    }

    private fun requireKey(key: String) {
        require(key.isNotEmpty()) { "Key must not be empty" }
    }

    /** One lock per value, so reading settings never waits for a draft being written. */
    private fun lockFor(key: String): Any = LOCKS.computeIfAbsent(key) { Any() }

    private companion object {
        val LOCKS = java.util.concurrent.ConcurrentHashMap<String, Any>()
    }
}

internal interface PrivateValueCipher {
    fun encrypt(associatedData: ByteArray, plaintext: ByteArray): ByteArray

    fun decrypt(associatedData: ByteArray, ciphertext: ByteArray): ByteArray
}

/** AES/GCM authenticated encryption backed by a non-exportable Android Keystore key. */
internal class AndroidKeystoreCipher : PrivateValueCipher {
    private val aesGcm = PrivateAesGcmCipher(::getOrCreateKey)

    override fun encrypt(associatedData: ByteArray, plaintext: ByteArray): ByteArray =
        forgetOnFailure { aesGcm.encrypt(associatedData, plaintext) }

    override fun decrypt(associatedData: ByteArray, ciphertext: ByteArray): ByteArray =
        forgetOnFailure { aesGcm.decrypt(associatedData, ciphertext) }

    /** A failure may mean the key changed, so it is looked up again next time. */
    private inline fun <T> forgetOnFailure(work: () -> T): T =
        try {
            work()
        } catch (failure: Exception) {
            cached = null
            throw failure
        }

    private fun getOrCreateKey(): SecretKey = cached ?: findOrCreateKey().also { cached = it }

    private fun findOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let {
            return it
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "app.chirl.private-store.v1"
        const val KEY_SIZE_BITS = 256
    }
}

/** JCE AES/GCM implementation with the key supplied by a platform key manager. */
internal class PrivateAesGcmCipher(private val key: () -> SecretKey) : PrivateValueCipher {
    override fun encrypt(associatedData: ByteArray, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(associatedData)
        return byteArrayOf(VERSION) + cipher.iv + cipher.doFinal(plaintext)
    }

    override fun decrypt(associatedData: ByteArray, ciphertext: ByteArray): ByteArray {
        require(ciphertext.size > IV_LENGTH + 1 && ciphertext[0] == VERSION) {
            "Invalid private data"
        }
        val iv = ciphertext.copyOfRange(1, IV_LENGTH + 1)
        val encrypted = ciphertext.copyOfRange(IV_LENGTH + 1, ciphertext.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(encrypted)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_LENGTH_BITS = 128
        const val IV_LENGTH = 12
        const val VERSION: Byte = 1
    }
}

/**
 * Opening the Android Keystore is slow, so the key is found once for the whole app. Android still
 * checks every use of it, so a locked phone still refuses.
 */
@Volatile private var cached: SecretKey? = null
