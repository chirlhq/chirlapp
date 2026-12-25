package app.chirl.sms

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.chirl.Access
import app.chirl.Content
import app.chirl.Interaction
import app.chirl.bindPeople
import app.chirl.data.PrivateStore
import app.chirl.history
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator only. Uses its own numbers and leaves other messages alone. */
@RunWith(AndroidJUnit4::class)
class TrashDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val trash = Trash(context)
    private val number = "+15555210106"
    private val other = "+15555210107"

    private class Stopped : RuntimeException()

    @Before
    fun setUp() = runBlocking {
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        val command = "cmd role add-role-holder android.app.role.SMS ${context.packageName}"
        instrumentation.uiAutomation.executeShellCommand(command).let {
            ParcelFileDescriptor.AutoCloseInputStream(it).use { out -> out.readBytes() }
        }
        val end = SystemClock.elapsedRealtime() + 20_000
        while (!isSmsApp(context)) check(SystemClock.elapsedRealtime() < end)
        clean()
    }

    @After fun tearDown() = runBlocking { if (isSmsApp(context)) clean() }

    private suspend fun clean() {
        trash.reconcile()
        trash.deleteForever(mineInTrash().map { it.id })
        for (event in messages()) {
            val uri = if (event.id.startsWith("mms-")) Mms.CONTENT_URI else Sms.CONTENT_URI
            resolver.delete(uri, "_id=" + event.id.substringAfter('-'), null)
        }
    }

    private suspend fun mineInTrash() = trash.load().filter { it.number in listOf(number, other) }

    private suspend fun messages(): List<Interaction> =
        (bindPeople(history(context, Access.Sms), emptyList()) as? Content.Ready)
            ?.value
            .orEmpty()
            .filter { it.number in listOf(number, other) }

    private fun add(count: Int, to: String = number, type: Int = Sms.MESSAGE_TYPE_INBOX) {
        resolver.bulkInsert(
            Sms.CONTENT_URI,
            Array(count) {
                ContentValues().apply {
                    put(Sms.ADDRESS, to)
                    put(Sms.BODY, "Text $it 🙌 'quoted'")
                    put(Sms.TYPE, type)
                    put(Sms.READ, it % 2)
                    put(Sms.DATE, 1_700_000_000_000 + it)
                    put(Sms.DATE_SENT, 1_600_000_000_000 + it)
                    put(Sms.STATUS, Sms.STATUS_NONE)
                }
            },
        )
    }

    private suspend fun addPhoto() {
        val file = File(mmsFolder(context), "trash-test")
        Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xFF3366AA.toInt())
            file.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // Without a SIM it is saved as failed, so nothing is sent.
        assertTrue(MmsGateway(context).send(number, "Look 🌅", listOf(file), null))
        file.delete()
    }

    /** Everything a person can see, without row numbers. */
    private fun List<Interaction>.seen() =
        map {
                listOf(
                    it.number,
                    it.label,
                    it.timestamp,
                    it.incoming,
                    it.unread,
                    it.failed,
                    it.delivered,
                    it.caption,
                    it.media.map { m -> m.type to m.name },
                    it.line,
                )
            }
            .sortedBy { it.toString() }

    @Test
    fun fiveHundredMessagesReturnUnchanged() = runBlocking {
        add(500)
        val before = messages()
        assertEquals(500, before.size)
        val result = trash.move(before)
        assertEquals(500, result.moved)
        assertEquals(0, messages().size)
        assertEquals(500, mineInTrash().single().count)
        assertEquals(0, trash.restore(result.entries))
        assertEquals(before.seen(), messages().seen())
        assertEquals(0, mineInTrash().size)
    }

    @Test
    fun photoSurvivesTrash() = runBlocking {
        addPhoto()
        val before = messages()
        val bytes = photoBytes(before.single())
        val result = trash.move(before)
        assertEquals(0, messages().size)
        assertEquals(0, trash.restore(result.entries))
        val after = messages()
        assertEquals(before.seen(), after.seen())
        assertArrayEquals(bytes, photoBytes(after.single()))
        // Still usable for a retry, which needs its recipient.
        assertNotNull(loadPhoto(context, after.single().media.single().id, 100))
        assertEquals(number, after.single().number)
    }

    private fun photoBytes(event: Interaction) =
        resolver.openInputStream(partUri(event.media.single().id))!!.use { it.readBytes() }

    @Test
    fun interruptionNeverLosesAMessage() = runBlocking {
        for (step in listOf("writing", "moving", "deleted", "restoring", "inserted")) {
            clean()
            add(5)
            addPhoto()
            val before = messages()
            val stopping = Trash(context) { if (it == step) throw Stopped() }
            try {
                val result = stopping.move(before)
                stopping.restore(result.entries)
                fail("did not stop at $step")
            } catch (_: Stopped) {
                // As if Android ended Connect here.
            } catch (_: IllegalStateException) {
                fail("unexpected failure at $step")
            }
            Trash(context).reconcile()
            val inTrash = mineInTrash()
            assertEquals("$step total", 6, messages().size + inTrash.sumOf { it.count })
            assertEquals(step, 0, trash.restore(inTrash.map { it.id }))
            assertEquals(step, before.seen(), messages().seen())
        }
    }

    @Test
    fun onlyTheChosenMessagesMove() = runBlocking {
        add(3)
        add(2, other)
        val chosen = messages().filter { it.number == number }.take(2)
        // Arrives after the choice was made.
        resolver.insert(
            Sms.CONTENT_URI,
            ContentValues().apply {
                put(Sms.ADDRESS, number)
                put(Sms.BODY, "New")
                put(Sms.TYPE, Sms.MESSAGE_TYPE_INBOX)
            },
        )
        assertEquals(2, trash.move(chosen).moved)
        val left = messages()
        assertEquals(2, left.count { it.number == number })
        assertEquals(2, left.count { it.number == other })
        assertTrue(left.any { it.label == "New" })
    }

    @Test
    fun messageBeingSentStays() = runBlocking {
        add(1, type = Sms.MESSAGE_TYPE_OUTBOX)
        add(1, other)
        val result = trash.move(messages())
        assertEquals(1, result.moved)
        assertEquals(1, result.waiting)
        assertTrue(messages().single().pending)
    }

    @Test
    fun anotherMessageWithTheSameRowNumberIsSafe() = runBlocking {
        add(1)
        val old = messages().single()
        resolver.update(
            Sms.CONTENT_URI,
            ContentValues().apply { put(Sms.DATE, old.timestamp + 5) },
            "_id=" + old.id.substringAfter('-'),
            null,
        )
        assertEquals(0, trash.move(listOf(old)).moved)
        assertEquals(1, messages().size)
    }

    @Test
    fun oldEntriesAndTheirFilesAreRemovedAfterThirtyDays() = runBlocking {
        addPhoto()
        trash.move(messages())
        val entry = mineInTrash().single()
        val store = PrivateStore(context)
        val index = store.read(Trash.INDEX)!!
        val old = entry.deletedAt - 31L * 24 * 3_600_000
        store.write(
            Trash.INDEX,
            index.replace("\"deletedAt\":${entry.deletedAt}", "\"deletedAt\":$old"),
        )
        trash.reconcile()
        assertEquals(0, mineInTrash().size)
        assertNull(store.read("trash-${entry.id}"))
        assertNull(store.readBytes("trash-${entry.id}-0"))
    }

    @Test
    fun damagedEntryDoesNotBlockOthers() = runBlocking {
        add(1)
        add(1, other)
        trash.move(messages())
        val (bad, good) = mineInTrash()
        PrivateStore(context).write("trash-${bad.id}", "not a message list")
        assertEquals(1, trash.restore(listOf(bad.id, good.id)))
        assertEquals(good.number, messages().single().number)
        assertEquals(bad.id, mineInTrash().single().id)
    }

    @Test
    fun aThousandMessagesMoveQuickly() = runBlocking {
        add(1000)
        val events = messages()
        val start = SystemClock.elapsedRealtime()
        val result = trash.move(events)
        val moved = SystemClock.elapsedRealtime()
        trash.restore(result.entries)
        val end = SystemClock.elapsedRealtime()
        Log.i("TrashTiming", "move ${moved - start} ms, restore ${end - moved} ms")
        assertTrue("${moved - start} ms", moved - start < 5_000)
        assertEquals(1000, messages().size)
    }

    /** A backup with a photo, opened again after the messages are gone. */
    @Test
    fun aBackupBringsPhotosBack() = runBlocking {
        add(3)
        addPhoto()
        // Only received and sent messages are kept, and a photo without a SIM is saved as failed.
        resolver.update(
            Mms.CONTENT_URI,
            ContentValues().apply { put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_SENT) },
            "_id=" + messages().single { it.id.startsWith("mms-") }.id.substringAfter('-'),
            null,
        )
        val before = messages()
        val bytes = photoBytes(before.single { it.media.isNotEmpty() })
        val file = File(context.cacheDir, "test.chirl")
        val target = android.net.Uri.fromFile(file)
        val vault = app.chirl.model.vaultOf(context)
        try {
            assertTrue(vault.prepare(app.chirl.data.newKey("a long passphrase".toCharArray()), texts = true) >= 4)
            assertFalse("nothing is in the chosen place yet", file.exists())
            vault.deliver(target)
            val same = vault.open(target, "a long passphrase".toCharArray())
            assertEquals(0, same.change.texts + same.change.pictures)
            before.forEach { event ->
                val uri = if (event.id.startsWith("mms-")) Mms.CONTENT_URI else Sms.CONTENT_URI
                resolver.delete(uri, "_id=" + event.id.substringAfter('-'), null)
            }
            assertEquals(0, messages().size)
            val merged = vault.open(target, "a long passphrase".toCharArray())
            assertEquals(3, merged.change.texts)
            assertEquals(1, merged.change.pictures)
            vault.restore(merged)
            val after = messages()
            assertEquals(4, after.size)
            assertArrayEquals(bytes, photoBytes(after.single { it.media.isNotEmpty() }))
            assertEquals(number, after.single { it.media.isNotEmpty() }.number)
        } finally {
            vault.discard()
            file.delete()
        }
    }
}
