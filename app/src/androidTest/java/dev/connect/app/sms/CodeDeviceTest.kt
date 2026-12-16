package dev.connect.app.sms

import android.content.ContentUris
import android.content.ContentValues
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Telephony.Sms
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.connect.app.Access
import dev.connect.app.Content
import dev.connect.app.bindPeople
import dev.connect.app.data.PrivateStore
import dev.connect.app.history
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator only. Uses its own senders. */
@RunWith(AndroidJUnit4::class)
class CodeDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val store = PrivateStore(context)
    private val bank = "CNTEST"
    private val day = 24 * 3_600_000L
    private val old = System.currentTimeMillis() - day - 60_000
    private var saved: String? = null

    @Before
    fun setUp() = runBlocking {
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        instrumentation.uiAutomation
            .executeShellCommand("cmd role add-role-holder android.app.role.SMS ${context.packageName}")
            .let { ParcelFileDescriptor.AutoCloseInputStream(it).use { out -> out.readBytes() } }
        val end = SystemClock.elapsedRealtime() + 20_000
        while (!isSmsApp(context)) check(SystemClock.elapsedRealtime() < end)
        saved = store.read("codes.v1")
        store.remove("codes.v1")
        clean()
    }

    @After
    fun tearDown() = runBlocking {
        if (!isSmsApp(context)) return@runBlocking
        clean()
        saved?.let { store.write("codes.v1", it) } ?: store.remove("codes.v1")
    }

    private suspend fun clean() {
        context.contentResolver.delete(Sms.CONTENT_URI, "address=?", arrayOf(bank))
        Trash(context).deleteForever(inTrash().map { it.id })
    }

    private suspend fun inTrash() = Trash(context).load().filter { it.number == bank }

    private suspend fun inbox() =
        (bindPeople(history(context, Access.Sms), emptyList()) as? Content.Ready)
            ?.value
            .orEmpty()
            .filter { it.number == bank }

    private fun add(body: String, date: Long): Long =
        ContentUris.parseId(
            context.contentResolver.insert(
                Sms.Inbox.CONTENT_URI,
                ContentValues().apply {
                    put(Sms.ADDRESS, bank)
                    put(Sms.BODY, body)
                    put(Sms.DATE, date)
                    put(Sms.DATE_SENT, date)
                },
            )!!
        )

    @Test
    fun dayOldCodeMovesToTrashAndARestoredOneStays() = runBlocking {
        val cleanup = CodeCleanup(context)
        cleanup.arrived(add("Your OTP is 4821", old), old, bank)
        val fresh = System.currentTimeMillis()
        cleanup.arrived(add("Your OTP is 9917", fresh), fresh, bank)
        assertEquals(1, cleanup.run())
        assertEquals("9917", inbox().single().code?.value)
        assertEquals(0, Trash(context).restore(inTrash().map { it.id }))
        assertEquals(0, cleanup.run())
        assertEquals(2, inbox().size)
    }

    @Test
    fun codesFromBeforeTheUpdateStay() = runBlocking {
        add("Your OTP is 4821", old)
        assertEquals(0, CodeCleanup(context).run())
        assertEquals(1, inbox().size)
    }

    @Test
    fun anotherTextWithTheSameRowNumberStays() = runBlocking {
        val row = add("Lunch at one?", old)
        CodeCleanup(context).arrived(row, old, bank)
        assertEquals(0, CodeCleanup(context).run())
        assertEquals(1, inbox().size)
    }

    @Test
    fun theCodeIsNotStoredForCleanupAndHasAnotherNameOutsideMessages() = runBlocking {
        CodeCleanup(context).arrived(add("Your OTP is 4821", old), old, bank)
        assertFalse(store.read("codes.v1")!!.contains("4821"))
        assertEquals("Code", inbox().single().summary)
    }

    @Test
    fun expiryCountsFromWhenItWasSent() {
        val code = dev.connect.app.smart.Code("1", 600_000)
        assertEquals(1_000_000L, codeExpiry(code, 400_000, 500_000))
        assertEquals("sender clock ahead", 1_100_000L, codeExpiry(code, 900_000, 500_000))
        assertNull(codeExpiry(code.copy(validFor = null), 0, 0))
    }
}
