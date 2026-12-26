package app.chirl

import android.content.ContentValues
import android.provider.CallLog.Calls
import android.provider.Telephony
import android.provider.Telephony.Sms
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Thousands of calls and texts in the phone's own tables. The times go to the log, under "LongHistory". */
class LongHistoryTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val held = HashMap<String, String>()

    private fun shell(command: String): String =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(tools.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString().trim() }

    /** Android shows the history only to the phone app and the text app. The roles go back afterwards. */
    private fun hold(role: String) {
        held[role] = shell("cmd role get-role-holders $role")
        shell("cmd role add-role-holder $role ${app.packageName}")
    }

    @Before
    fun fill() {
        assumeTrue(app.packageName.endsWith(".gallery"))
        hold("android.app.role.DIALER")
        hold("android.app.role.SMS")
        val until = System.currentTimeMillis() + 10_000
        while (Telephony.Sms.getDefaultSmsPackage(app) != app.packageName && System.currentTimeMillis() < until) Thread.sleep(100)
        clean()
        val now = System.currentTimeMillis()
        val types = listOf(Calls.OUTGOING_TYPE, Calls.INCOMING_TYPE, Calls.MISSED_TYPE)
        (0 until CALLS).chunked(500).forEach { part ->
            val rows = part.map { i ->
                ContentValues().apply {
                    put(Calls.NUMBER, MARK + "%04d".format(i * 7 % 300))
                    put(Calls.DATE, now - i * 40 * 60_000L)
                    put(Calls.TYPE, types[i % 3])
                    put(Calls.DURATION, if (i % 3 == 2) 0 else 30 + i % 600)
                    put(Calls.NEW, 0)
                    put(Calls.IS_READ, 1)
                }
            }
            app.contentResolver.bulkInsert(Calls.CONTENT_URI, rows.toTypedArray())
        }
        (0 until TEXTS).chunked(500).forEach { part ->
                val rows = part.map { i ->
                    ContentValues().apply {
                        put(Sms.ADDRESS, MARK + "%04d".format(i * 11 % 300))
                        put(Sms.DATE, now - i * 25 * 60_000L)
                        put(Sms.TYPE, 1 + i % 2)
                        put(Sms.READ, 1)
                        put(Sms.BODY, "Long history, line $i. See you at the usual place.")
                    }
                }
                app.contentResolver.bulkInsert(Sms.CONTENT_URI, rows.toTypedArray())
            }
    }

    private fun clean() {
        if (!app.packageName.endsWith(".gallery")) return
        app.contentResolver.delete(Calls.CONTENT_URI, "number LIKE ?", arrayOf("$MARK%"))
        runCatching { app.contentResolver.delete(Sms.CONTENT_URI, "address LIKE ?", arrayOf("$MARK%")) }
    }

    @After
    fun giveBack() {
        // Only the text app may delete texts, so this comes before the roles go back.
        clean()
        held.forEach { (role, before) -> if (before.isNotEmpty() && before != app.packageName) shell("cmd role add-role-holder $role $before") }
    }

    @Test
    fun theFirstRowsDoNotWaitForTheWholeHistory() {
        lateinit var model: ConnectModel
        ui.runOnUiThread { model = ConnectModel(app.applicationContext as android.app.Application, SavedStateHandle()) }
        model.change { it.copy(onboarded = true, movedIn = true, theme = "Light") }
        ui.waitUntil(10_000) { model.ui.value.prefs?.onboarded == true }
        val start = System.nanoTime()
        fun ms() = (System.nanoTime() - start) / 1_000_000
        ui.runOnUiThread { ui.activity.setContent { ConnectApp(model) } }
        val row = hasText("557-", substring = true)
        ui.waitUntil("first rows", 60_000) { ui.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        val activity = ms()
        ui.waitUntil(60_000) { ((model.ui.value.calls as? Content.Ready)?.value?.size ?: 0) >= CALLS && model.ui.value.messages !is Content.Loading }
        val whole = ms()
        ui.waitForIdle()
        // Every change of the history builds the lists again. The screen must not wait for that.
        var longest = 0L
        var running = true
        var last = System.nanoTime()
        val beat = object : android.view.Choreographer.FrameCallback {
            override fun doFrame(at: Long) {
                longest = maxOf(longest, (System.nanoTime() - last) / 1_000_000)
                last = System.nanoTime()
                if (running) android.view.Choreographer.getInstance().postFrameCallback(this)
            }
        }
        ui.runOnUiThread {
            last = System.nanoTime()
            android.view.Choreographer.getInstance().postFrameCallback(beat)
        }
        ui.runOnUiThread { model.retry() }
        Thread.sleep(5_000)
        running = false
        Log.i(TAG, "first rows $activity ms, whole history $whole ms, longest frame while reading again $longest ms, texts ${model.ui.value.events.size - CALLS}")
        assertTrue(model.ui.value.events.size >= CALLS)
    }

    private companion object {
        const val TAG = "LongHistory"
        const val MARK = "+1415557"
        const val CALLS = 5_000
        const val TEXTS = 10_000
    }
}
