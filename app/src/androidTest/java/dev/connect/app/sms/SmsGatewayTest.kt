package dev.connect.app.sms

import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Telephony.Sms
import android.telephony.SmsMessage
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.connect.app.Access
import dev.connect.app.AppState
import dev.connect.app.bindPeople
import dev.connect.app.history
import dev.connect.app.withActivity
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator only. These tests take the SMS role and send texts. */
@RunWith(AndroidJUnit4::class)
class SmsGatewayTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val gateway = SmsGateway(context)
    private val number = "+15555210101"

    @Before
    fun takeRoleOnAnEmulator() {
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        instrumentation.uiAutomation
            .executeShellCommand(
                "cmd role add-role-holder android.app.role.SMS ${context.packageName}"
            )
            .let { ParcelFileDescriptor.AutoCloseInputStream(it).use { out -> out.readBytes() } }
        await("SMS role") { isSmsApp(context) }
        clear()
    }

    @After
    fun clear() {
        if (isSmsApp(context))
            resolver.delete(Sms.CONTENT_URI, "address=?", arrayOf(number))
    }

    private fun await(message: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!check()) {
            assertTrue(message, System.currentTimeMillis() < end)
            Thread.sleep(50)
        }
    }

    private data class Row(val id: Long, val type: Int, val status: Int, val error: Int)

    private fun rows(): List<Row> =
        resolver
            .query(
                Sms.CONTENT_URI,
                arrayOf(Sms._ID, Sms.TYPE, Sms.STATUS, Sms.ERROR_CODE),
                "address=?",
                arrayOf(number),
                "_id",
            )!!
            .use {
                buildList {
                    while (it.moveToNext())
                        add(Row(it.getLong(0), it.getInt(1), it.getInt(2), it.getInt(3)))
                }
            }

    private fun line() = (smsLine(context, null) as LineChoice.Ready).id

    @Test
    fun sendsShortAndLongTextsOnce() = runBlocking {
        assertTrue(gateway.send(number, "Hello", line()))
        assertTrue(gateway.send(number, "Long text ".repeat(40), line()))
        await("sent") { rows().count { it.type == Sms.MESSAGE_TYPE_SENT } == 2 }
        assertEquals(2, rows().size)
        assertTrue("no false delivery", rows().none { it.status == Sms.STATUS_COMPLETE })
    }

    @Test
    fun missingLineIsKeptAsFailedAndParallelRetriesSendOnce() = runBlocking {
        assertTrue(gateway.send(number, "Hello", null))
        val row = rows().single()
        assertEquals(Sms.MESSAGE_TYPE_FAILED, row.type)
        val line = line()
        val results = List(4) { async { gateway.retry(row.id, line) } }.awaitAll()
        assertEquals(1, results.count { it })
        await("sent") { rows().single().type == Sms.MESSAGE_TYPE_SENT }
        assertFalse("a sent text cannot be retried", gateway.retry(row.id, line))
    }

    @Test
    fun repeatedAndOldCallbacksChangeNothing() = runBlocking {
        assertTrue(gateway.send(number, "Hello", line()))
        await("sent") { rows().single().type == Sms.MESSAGE_TYPE_SENT }
        val row = rows().single()
        gateway.onSent(Uri.parse("sms-part://${row.id}/1/0"), 4)
        gateway.onSent(Uri.parse("sms-part://${row.id}/99/0"), 4)
        gateway.onDelivered(Uri.parse("sms-part://${row.id}/1/0"), null, null)
        assertEquals(row, rows().single())
    }

    @Test
    fun restartNeverResendsAndMarksUnknownResults() = runBlocking {
        assertTrue(gateway.send(number, "Hello", line()))
        // Put the row back as it looks when the process ends before any result arrives.
        await("sent") { rows().single().type == Sms.MESSAGE_TYPE_SENT }
        val row = rows().single().id
        val store = dev.connect.app.data.PrivateStore(context)
        val key = "sms-attempts.v1"
        val saved = store.read(key)
        try {
            store.write(key, """[{"row":$row,"attempt":1,"parts":1,"startedAt":0}]""")
            resolver.update(
                Sms.CONTENT_URI,
                ContentValues().apply { put(Sms.TYPE, Sms.MESSAGE_TYPE_OUTBOX) },
                "_id=$row",
                null,
            )
            gateway.reconcile(restarted = true)
            val after = rows().single()
            assertEquals(Sms.MESSAGE_TYPE_FAILED, after.type)
            assertEquals(UNCONFIRMED, after.error)
        } finally {
            if (saved != null) store.write(key, saved)
        }
    }

    @Test
    fun receivedTextIsSavedOnceAndCanBeRead() = runBlocking {
        val pdu = "00040B915155250101F10000622161810000000AE8329BFD4697D9EC37"
        val bytes = pdu.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val message = SmsMessage.createFromPdu(bytes, "3gpp")
        assertEquals("hellohello", message.displayMessageBody)
        assertEquals(number, message.displayOriginatingAddress)
        assertNotNull(gateway.receive(listOf(message), -1))
        assertNull("delivered again", gateway.receive(listOf(message), -1))
        val row = rows().single()
        assertEquals(Sms.MESSAGE_TYPE_INBOX, row.type)
        gateway.markRead(listOf(row.id))
        resolver
            .query(
                ContentUris.withAppendedId(Sms.CONTENT_URI, row.id),
                arrayOf(Sms.READ),
                null,
                null,
                null,
            )!!
            .use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0))
            }
    }

    @Test
    fun notificationReplySendsOnceAndMarksRead() = runBlocking {
        resolver.insert(
            Sms.Inbox.CONTENT_URI,
            ContentValues().apply {
                put(Sms.ADDRESS, number)
                put(Sms.BODY, "Hi")
                put(Sms.READ, 0)
            },
        )
        val thread = android.provider.Telephony.Threads.getOrCreateThreadId(context, number)
        val intent =
            android.content.Intent(context, SmsActionReceiver::class.java)
                .setAction("dev.connect.app.SMS_REPLY")
                .putExtra("number", number)
                .putExtra("thread", thread)
                .putExtra("line", line())
        val input = android.app.RemoteInput.Builder("dev.connect.app.SMS_REPLY").build()
        val answer = android.os.Bundle().apply { putCharSequence(input.resultKey, "Yes") }
        android.app.RemoteInput.addResultsToIntent(arrayOf(input), intent, answer)
        context.sendBroadcast(intent)
        await("reply sent") { rows().count { it.type == Sms.MESSAGE_TYPE_SENT } == 1 }
        await("marked read") {
            resolver
                .query(Sms.CONTENT_URI, arrayOf(Sms._ID), "read=0 AND thread_id=$thread", null, null)!!
                .use { it.count == 0 }
        }
    }

    @Test
    fun tenThousandTextsLoadQuickly() = runBlocking {
        val big = "+15555219999"
        try {
            repeat(10) { batch ->
                resolver.bulkInsert(
                    Sms.CONTENT_URI,
                    Array(1000) {
                        ContentValues().apply {
                            put(Sms.ADDRESS, if (it % 2 == 0) big else "+1555530%04d".format(it % 400))
                            put(Sms.BODY, "Message number $it in batch $batch with some usual text")
                            put(Sms.TYPE, 1 + it % 2)
                            put(Sms.READ, 1)
                            put(Sms.DATE, 1_700_000_000_000 + batch * 1_000_000L + it * 1000)
                        }
                    },
                )
            }
            repeat(2) {
                val start = android.os.SystemClock.elapsedRealtime()
                val loaded = history(context, Access.Sms)
                val read = android.os.SystemClock.elapsedRealtime()
                val state = AppState(messages = bindPeople(loaded, emptyList())).withActivity()
                val end = android.os.SystemClock.elapsedRealtime()
                assertTrue(state.conversations.size > 100)
                android.util.Log.i("SmsTiming", "read ${read - start} ms, group ${end - read} ms")
                assertTrue("took ${end - start} ms", end - start < 3_000)
            }
        } finally {
            resolver.delete(Sms.CONTENT_URI, "address=? OR address LIKE '+1555530%'", arrayOf(big))
        }
    }
}
