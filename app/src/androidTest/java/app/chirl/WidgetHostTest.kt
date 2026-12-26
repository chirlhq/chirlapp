package app.chirl

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.chirl.widget.DialWidget
import app.chirl.widget.ReminderWidget
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The widgets as a home screen gets them: bound by Android, sized by it, and drawn from what is stored. */
class WidgetHostTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val look = InstrumentationRegistry.getArguments().getString("look").orEmpty()

    @Before fun separateApp() = assumeTrue(tools.targetContext.packageName.endsWith(".gallery"))

    @Test
    fun hosted() {
        val context = tools.targetContext.applicationContext
        val settings = deviceRepositories(context).settings
        val before = runBlocking { settings.preferences() }
        tools.uiAutomation.adoptShellPermissionIdentity()
        val manager = AppWidgetManager.getInstance(context)
        val host = AppWidgetHost(context, 77)
        try {
            runBlocking {
                val people = (deviceRepositories(context).contacts.load() as? Content.Ready)?.value.orEmpty()
                settings.update(before.copy(favourites = people.take(3).associate { it.id to true }))
            }
            ui.runOnUiThread { host.startListening() }
            val box = LinearLayout(ui.activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 240, 48, 0)
                setBackgroundColor(0xFF7F92D3.toInt())
            }
            val dp = context.resources.displayMetrics.density
            // Tall, one low row, and narrow.
            val sizes = listOf(true to (360 to 110), true to (360 to 72), false to (360 to 88), false to (200 to 72))
            sizes.forEach { (dial, size) ->
                val id = host.allocateAppWidgetId()
                val name = ComponentName(context, if (dial) DialWidget::class.java else ReminderWidget::class.java)
                val (width, height) = size
                val options = Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height)
                }
                assertTrue("Android did not let the test show a widget", manager.bindAppWidgetIdIfAllowed(id, name, options))
                ui.runOnUiThread {
                    val view = host.createView(ui.activity, id, manager.getAppWidgetInfo(id))
                    view.setPadding(0, 0, 0, 0)
                    box.addView(view, LinearLayout.LayoutParams((width * dp).toInt(), (height * dp).toInt()).apply { bottomMargin = (12 * dp).toInt() })
                }
            }
            ui.runOnUiThread { ui.activity.setContentView(FrameLayout(ui.activity).apply { addView(box) }) }
            Thread.sleep(3000)
            val shot = tools.uiAutomation.takeScreenshot()
            val folder = File(tools.targetContext.getExternalFilesDir(null), "gallery").apply { mkdirs() }
            File(folder, "WidgetsHosted$look.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            ui.runOnUiThread { host.stopListening() }
            host.deleteHost()
            runBlocking { settings.update(before) }
            tools.uiAutomation.dropShellPermissionIdentity()
        }
    }
}
