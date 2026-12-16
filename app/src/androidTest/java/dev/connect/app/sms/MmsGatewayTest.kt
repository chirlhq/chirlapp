package dev.connect.app.sms

import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Telephony.Mms
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.connect.app.Download
import dev.connect.app.Interaction
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator only. Start tools/fake_mmsc.py on the computer first. */
@RunWith(AndroidJUnit4::class)
class MmsGatewayTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val server = "http://10.0.2.2:8099"
    private val gateway = MmsGateway(context, server)
    private val from = "+15555210103"
    private val run = System.nanoTime().toString()

    @Before
    fun setUp() {
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        val command = "cmd role add-role-holder android.app.role.SMS ${context.packageName}"
        instrumentation.uiAutomation.executeShellCommand(command).let {
            ParcelFileDescriptor.AutoCloseInputStream(it).use { out -> out.readBytes() }
        }
        await("SMS role") { isSmsApp(context) }
        clear()
    }

    @After
    fun clearUnlessKept() {
        // Run with -e keep true to look at the result in the app.
        if (InstrumentationRegistry.getArguments().getString("keep") == null) clear()
    }

    private fun clear() {
        if (!isSmsApp(context)) return
        mine().forEach {
            resolver.delete(Uri.withAppendedPath(Mms.CONTENT_URI, it.id.substring(4)), null, null)
        }
    }

    private fun mine(): List<Interaction> =
        photoMessages(context).filter { it.number == from || from in it.members }

    private fun await(message: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 90_000
        while (!check()) {
            assertTrue(message + " " + mine(), System.currentTimeMillis() < end)
            Thread.sleep(100)
        }
    }

    private fun line() = (smsLine(context, null) as LineChoice.Ready).id

    private fun notice(path: String): ByteArray {
        fun text(value: String) = value.toByteArray() + 0
        val sender = byteArrayOf(0x80.toByte()) + text("$from/TYPE=PLMN")
        return byteArrayOf(0x8C.toByte(), 0x82.toByte(), 0x98.toByte()) +
            text("T$run") +
            byteArrayOf(0x8D.toByte(), 0x92.toByte(), 0x89.toByte(), sender.size.toByte()) +
            sender +
            byteArrayOf(0x88.toByte(), 5, 0x81.toByte(), 3, 3, 0xF4.toByte(), 0x80.toByte()) +
            byteArrayOf(0x83.toByte()) +
            text("$server/$path/$run")
    }

    private fun photo(): File {
        val bitmap = Bitmap.createBitmap(3000, 2000, Bitmap.Config.ARGB_8888)
        val random = java.util.Random(1)
        // Noise compresses badly, so this really has to be made smaller.
        val pixels = IntArray(3000 * 2000) { random.nextInt() or 0xFF000000.toInt() }
        bitmap.setPixels(pixels, 0, 3000, 0, 0, 3000, 2000)
        return File(mmsFolder(context), "test-$run").apply {
            outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        }
    }

    @Test
    fun downloadsOnceAndKeepsPhotoAndCaption() = runBlocking {
        val row = gateway.receiveNotice(notice("ok"), line())!!
        assertNull("same notice again", gateway.receiveNotice(notice("ok"), line()))
        assertEquals(Download.Waiting, mine().single().download)
        assertTrue(gateway.download(row))
        await("photo") { mine().singleOrNull()?.media?.size == 1 }
        val message = mine().single()
        assertEquals("Sunset 🌅", message.caption)
        assertEquals("image/png", message.media[0].type)
        assertTrue(message.incoming && message.unread)
        assertEquals(320, loadPhoto(context, message.media[0].id, 720)!!.width)
        assertNull("announced again", gateway.receiveNotice(notice("ok"), line()))
        gateway.markRead(listOf(message.id.substring(4).toLong()))
        assertFalse(mine().single().unread)
    }

    @Test
    fun groupMessageIsNotMistakenForOnePerson() = runBlocking {
        gateway.download(gateway.receiveNotice(notice("group"), line())!!)
        await("photo") { mine().singleOrNull()?.media?.size == 1 }
        val message = mine().single()
        assertTrue(message.members.size > 1)
        assertEquals(from, message.sender)
        assertFalse(canReply(message.number))
    }

    @Test
    fun failedDownloadKeepsTheNotice() = runBlocking {
        val row = gateway.receiveNotice(notice("fail"), line())!!
        assertTrue(gateway.download(row))
        assertFalse("already downloading", gateway.download(row))
        assertEquals(Download.Running, mine().single().download)
        await("failure") { mine().single().download == Download.Failed }
    }

    @Test
    fun refusedDownloadIsFinal() = runBlocking {
        gateway.download(gateway.receiveNotice(notice("gone"), line())!!)
        await("refusal") { mine().single().download == Download.Gone }
    }

    @Test
    fun sendsPhotoWithinTheCarrierLimit() = runBlocking {
        val photo = photo()
        val limit =
            manager(context, line()).carrierConfigValues.getInt("maxMessageSize", 300 * 1024)
        assertTrue("test photo is too small", photo.length() > limit)
        assertTrue(gateway.send(from, "Look 🙌", listOf(photo), line()))
        val message = mine().single()
        assertEquals("Look 🙌", message.caption)
        val bytes =
            resolver.openInputStream(partUri(message.media.single().id))!!.use { it.readBytes() }
        assertTrue("${bytes.size}", bytes.size < limit)
        assertNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        await("sent") { mine().single().let { !it.pending && !it.failed } }
        photo.delete()
        Unit
    }

    @Test
    fun refusedPhotoStaysFailedAndParallelRetriesSendOnce() = runBlocking {
        val photo = photo()
        val refusing = MmsGateway(context, "$server/refuse")
        assertTrue(refusing.send(from, "", listOf(photo), line()))
        await("refused") { mine().single().failed }
        assertFalse(mine().single().unconfirmed)
        val row = mine().single().id.substring(4).toLong()
        val results = List(4) { async { gateway.retry(row, line()) } }.awaitAll()
        assertEquals(1, results.count { it })
        await("sent") { mine().single().let { !it.pending && !it.failed } }
        assertFalse("a sent photo cannot be retried", gateway.retry(row, line()))
        photo.delete()
        Unit
    }

    @Test
    fun wordsToAGroupReachEveryoneInOneConversation() = runBlocking {
        val group = groupId(listOf(from, "+15555210104"))
        assertTrue(gateway.send(group, "Dinner at 8?", emptyList(), line()))
        val message = mine().single()
        assertEquals("Dinner at 8?", message.caption)
        assertEquals(2, message.members.size)
        assertEquals(group, message.number)
        await("sent") { mine().single().let { !it.pending && !it.failed } }
    }

    @Test
    fun aContactCardKeepsItsContents() = runBlocking {
        val person = dev.connect.app.Person("p", "Asha Menon", "+15555210105")
        val card = dev.connect.app.cardFile(context, person)
        assertTrue(gateway.send(from, "", listOf(card), line()))
        val media = mine().single().media.single()
        assertEquals("text/x-vcard", media.type)
        val read = dev.connect.app.readCardFile(context, partUri(media.id))!!.single()
        assertEquals("Asha Menon", read.name)
        assertEquals(listOf("+15555210105"), read.phones)
        await("sent") { mine().single().let { !it.pending && !it.failed } }
    }

    @Test
    fun photoWithoutALineIsKept() = runBlocking {
        val photo = photo()
        assertTrue(gateway.send(from, "Hi", listOf(photo), null))
        val message = mine().single()
        assertTrue(message.failed)
        assertEquals(1, message.media.size)
        photo.delete()
        Unit
    }

    @Test
    fun restartNeverResendsAPhoto() = runBlocking {
        val photo = photo()
        assertTrue(gateway.send(from, "Hi", listOf(photo), line()))
        // As after a restart, when no result can arrive any more.
        gateway.reconcile(restarted = true)
        val message = mine().single()
        if (message.pending) fail("still pending")
        Thread.sleep(5_000)
        // A late result must not undo what the person was told.
        assertEquals(message.failed, mine().single().failed)
        photo.delete()
        Unit
    }

    @Test
    fun carrierNoticeDownloadsByItselfAndAlerts() = runBlocking {
        receivePhotoNotice(context, notice("ok"), line())
        await("photo") { mine().singleOrNull()?.media?.size == 1 }
        val tag = "sms-" + mine().single().thread
        val manager = context.getSystemService(NotificationManager::class.java)
        await("alert") { manager.activeNotifications.any { it.tag == tag } }
    }
}
