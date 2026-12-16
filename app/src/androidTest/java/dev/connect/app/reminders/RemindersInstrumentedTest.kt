package dev.connect.app.reminders

import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.connect.app.Content
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemindersInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val reminders = LocalReminders(context)
    private val id = "test-" + UUID.randomUUID()

    @Before
    fun allowNotifications() {
        // Some phones refuse grants from a test, so only ask when access is missing.
        if (Build.VERSION.SDK_INT >= 33 && !manager.areNotificationsEnabled())
            InstrumentationRegistry.getInstrumentation()
                .uiAutomation
                .grantRuntimePermission(
                    context.packageName,
                    android.Manifest.permission.POST_NOTIFICATIONS,
                )
    }

    @After fun clean() = runBlocking { reminders.delete(id) }

    private fun saved() = runBlocking {
        (reminders.load() as? Content.Ready)?.value?.find { it.id == id }
    }

    private fun showing() = manager.activeNotifications.any { it.tag == id }

    private fun await(message: String, limit: Long = 10_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + limit
        while (!check()) {
            assertTrue(message, System.currentTimeMillis() < end)
            Thread.sleep(50)
        }
    }

    private fun add(delay: Long) = runBlocking {
        reminders.put(Reminder(id, "Call Mira", System.currentTimeMillis() + delay))
    }

    @Test
    fun dueReminderAlertsOnceAndCompletionClearsIt() = runBlocking {
        add(-1000)
        await("alert shown") { showing() }
        assertTrue(saved()!!.notified)
        val before = reminders.revision.value
        LocalReminders(context).reconcile()
        assertEquals(before, reminders.revision.value)
        reminders.complete(id)
        await("alert cleared") { !showing() }
        assertFalse(saved()!!.pending)
    }

    @Test
    fun androidAlarmDeliversWithoutOpeningConnect() {
        add(5_000)
        assertFalse(showing())
        // Nothing here reconciles. Only the system alarm can deliver this, possibly late.
        await("alarm delivered", 120_000) { showing() }
    }

    @Test
    fun cancelledReminderNeverAlertsFromALeftoverAlarm() = runBlocking {
        add(1_000)
        reminders.delete(id)
        Thread.sleep(1_500)
        LocalReminders(context).reconcile()
        assertFalse(showing())
        assertNull(saved())
    }

    @Test
    fun staleNotificationActionIsIgnoredAndCurrentOneSnoozes() = runBlocking {
        add(-1000)
        val version = saved()!!.version
        fun snooze(value: Int) =
            context.sendBroadcast(
                Intent(context, ReminderReceiver::class.java)
                    .setAction("dev.connect.app.REMINDER_SNOOZE")
                    .setData(android.net.Uri.fromParts("reminder", id, null))
                    .putExtra("version", value)
            )
        snooze(version + 7)
        Thread.sleep(1_000)
        assertTrue(showing())
        snooze(version)
        await("snoozed") { saved()!!.dueAt > System.currentTimeMillis() }
        await("alert cleared") { !showing() }
    }

    @Test
    fun privateNoteReminderIsHiddenOnTheLockScreen() = runBlocking {
        reminders.put(Reminder(id, "Secret", 1, kind = ReminderKind.Note))
        await("alert shown") { showing() }
        val alert = manager.activeNotifications.first { it.tag == id }.notification
        assertEquals(android.app.Notification.VISIBILITY_SECRET, alert.visibility)
        assertEquals("Reminder", alert.publicVersion.extras.getString("android.title"))
    }
}
