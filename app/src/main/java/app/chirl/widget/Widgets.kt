package app.chirl.widget

import app.chirl.look.*
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.os.UserManager
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import android.content.res.ColorStateList
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.chirl.portrait
import app.chirl.reminders.doneIntent
import app.chirl.*
import app.chirl.phone.placeVoiceCall
import app.chirl.phone.shortName
import app.chirl.reminders.dueLabel
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

abstract class WidgetProvider(private val dial: Boolean) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Widgets.update(context, goAsync(), dial)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        options: Bundle,
    ) {
        Widgets.update(context, goAsync(), dial)
    }
}

class DialWidget : WidgetProvider(true)

class ReminderWidget : WidgetProvider(false)

private fun provider(context: Context, dial: Boolean) =
    ComponentName(context, if (dial) DialWidget::class.java else ReminderWidget::class.java)

object Widgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    fun pin(context: Context, dial: Boolean): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        return manager.isRequestPinAppWidgetSupported &&
            manager.requestPinAppWidget(provider(context, dial), null, null)
    }

    /** [people] and [prefs] come from the open app, so the contacts need not be read again. */
    fun refresh(context: Context, people: List<Person>? = null, prefs: Preferences? = null) {
        update(context.applicationContext, null, null, if (people != null && prefs != null) people to prefs else null)
    }

    internal fun update(
        context: Context,
        result: BroadcastReceiver.PendingResult?,
        dial: Boolean?,
        known: Pair<List<Person>, Preferences>? = null,
    ) {
        scope.launch {
            try {
                lock.withLock {
                    if (dial != false) publish(context, true, known)
                    if (dial != true) publish(context, false, known)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // The widget keeps what it shows. The next update tries again.
            } finally {
                result?.finish()
            }
        }
    }

    private suspend fun publish(context: Context, dial: Boolean, known: Pair<List<Person>, Preferences>?) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(provider(context, dial))
        if (ids.isEmpty()) return
        // Two widgets of one kind may differ in size, but most are alike and are made once.
        val made = HashMap<Pair<Boolean, Int>, RemoteViews>()
        val fontScale = context.resources.configuration.fontScale
        for (id in ids) {
            val options = manager.getAppWidgetOptions(id)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 80)
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320)
            val roomy = if (dial) namesFit(height, fontScale) else faceFits(width)
            val lines = if (dial) 0 else wholeLines(height, fontScale)
            val views = made.getOrPut(roomy to lines) { if (dial) quickDial(context, known, roomy) else reminder(context, roomy, lines) }
            // Give up padding first on compact launchers to keep the tap targets intact.
            val density = context.resources.displayMetrics.density
            val most = if (dial) 14 else 16
            val y = (edge(height, most) * density).toInt()
            val content = if (dial) 252 else 180
            val x = (((width - content) / 2).coerceIn(8, most) * density).toInt()
            val sized = RemoteViews(views)
            sized.setViewPadding(android.R.id.background, x, y, x, y)
            manager.updateAppWidget(id, sized)
        }
    }
}

private fun pending(context: Context, intent: Intent): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

private fun open(context: Context, action: String, uri: Uri? = null) =
    pending(
        context,
        Intent(action, uri, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )

private suspend fun people(repos: Repositories) =
    (repos.contacts.load() as? Content.Ready)?.value.orEmpty()

internal suspend fun quickDial(context: Context, known: Pair<List<Person>, Preferences>?, names: Boolean = true): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_dial)
    views.setOnClickPendingIntent(R.id.widget_action, open(context, Intent.ACTION_DIAL))
    val rows = runCatching {
        val repos by lazy { deviceRepositories(context) }
        val prefs = known?.second ?: repos.settings.preferences()
        views.wear(
            context, prefs,
            Part(android.R.id.background, BACK) { it.surface },
            Part(R.id.widget_title, WORDS) { it.onSurface },
            Part(R.id.widget_action, BACK) { it.tertiaryContainer },
            Part(R.id.widget_action, ICON) { it.onTertiaryContainer },
        )
        (known?.first ?: people(repos))
            .filter { it.favorite(prefs) && it.preferred(prefs).isNotBlank() }
            .take(3)
            .map { personView(context, it, it.preferred(prefs), prefs, names) }
    }.getOrNull().orEmpty()
    val empty = rows.isEmpty()
    views.setViewVisibility(R.id.widget_title, if (empty) View.VISIBLE else View.GONE)
    views.setViewVisibility(R.id.widget_body, if (empty) View.GONE else View.VISIBLE)
    views.setContentDescription(R.id.widget_title, context.getString(R.string.widget_star))
    views.setOnClickPendingIntent(R.id.widget_title, open(context, Intent.ACTION_MAIN))
    views.removeAllViews(R.id.widget_body)
    rows.forEach { views.addView(R.id.widget_body, it) }
    return views
}

private fun personView(context: Context, person: Person, number: String, prefs: Preferences, named: Boolean): RemoteViews {
    // Both fields belong in the identity. PendingIntent ignores extras when matching taps.
    val intent = Intent(context, WidgetCallActivity::class.java)
        .setData(Uri.fromParts("tel", number, person.id))
        .addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
    return RemoteViews(context.packageName, R.layout.widget_person).apply {
        setImageViewBitmap(R.id.widget_face, portrait(context, person))
        setTextViewText(R.id.widget_name, shortName(person.name))
        setViewVisibility(R.id.widget_name, if (named) View.VISIBLE else View.GONE)
        wear(context, prefs, Part(R.id.widget_name, WORDS) { it.onSurface })
        val label = context.getString(R.string.widget_call, person.name)
        setContentDescription(R.id.widget_person, label)
        setOnClickPendingIntent(R.id.widget_person, pending(context, intent))
    }
}

class WidgetCallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish()
            return
        }
        val id = intent.data?.fragment.orEmpty()
        val number = intent.data?.schemeSpecificPart.orEmpty()
        lifecycleScope.launch {
            val valid = withContext(Dispatchers.IO) {
                runCatching {
                    val contacts = people(deviceRepositories(applicationContext))
                    canCall(contacts, id, number, ::matchNumber)
                }.getOrDefault(false)
            }
            if (isFinishing) return@launch
            if (valid) {
                placeVoiceCall(this@WidgetCallActivity, number)
            } else {
                Toast.makeText(applicationContext, R.string.widget_changed, Toast.LENGTH_SHORT)
                    .show()
                Widgets.refresh(applicationContext)
            }
            finish()
        }
    }
}

internal suspend fun reminder(context: Context, roomy: Boolean = true, lines: Int = 2): RemoteViews {
    val items = runCatching {
        if (context.getSystemService(UserManager::class.java)?.isUserUnlocked == true) {
            when (val data = deviceRepositories(context).reminders.load()) {
                is Content.Ready -> data.value
                Content.Empty -> emptyList()
                else -> null
            }
        } else null
    }.getOrNull()
    val next = items?.let(::nextReminder)
    val empty = if (items == null) R.string.widget_unlock else R.string.widget_none
    val title = next?.text ?: context.getString(empty)
    val who =
        next?.personId?.takeIf(String::isNotEmpty)?.let { id ->
            // A name that can’t be read must not take the reminder with it.
            runCatching { people(deviceRepositories(context)).find { it.id == id } }.getOrNull()
        }
    val due = next?.let { dueLabel(context, it) }
    val face = who?.takeIf { roomy }
    val action = open(context, Intent.ACTION_VIEW, Uri.parse("chirl://open/reminders"))
    return RemoteViews(context.packageName, R.layout.widget_reminder).apply {
        wear(
            context, app.chirl.phone.CallSettings.of(context),
            Part(android.R.id.background, BACK) { it.surface },
            Part(R.id.widget_title, WORDS) { it.onSurface },
            Part(R.id.widget_due, WORDS) { it.onSurfaceVariant },
            Part(R.id.widget_action, BACK) { it.secondaryContainer },
            Part(R.id.widget_action, ICON) { it.onSecondaryContainer },
        )
        setTextViewText(R.id.widget_title, title)
        setTextViewText(R.id.widget_due, due.orEmpty())
        setViewVisibility(R.id.widget_due, if (due == null || lines < 2) View.GONE else View.VISIBLE)
        setInt(R.id.widget_title, "setMaxLines", if (due == null) lines.coerceAtMost(2) else (lines - 1).coerceAtLeast(1))
        setViewVisibility(R.id.widget_face, if (face == null) View.GONE else View.VISIBLE)
        face?.let { setImageViewBitmap(R.id.widget_face, portrait(context, it)) }
        // Without a face the words begin at the round corner, so they step in a little.
        if (face == null) setViewPadding(R.id.widget_body, (6 * context.resources.displayMetrics.density).toInt(), 0, 0, 0)
        setContentDescription(R.id.widget_body, listOfNotNull(title, who?.name, due).joinToString(", "))
        setOnClickPendingIntent(R.id.widget_body, action)
        // One tap finishes the next one. With nothing to finish, the button adds one instead.
        setImageViewResource(R.id.widget_action, if (next == null) R.drawable.ic_stat_plus else R.drawable.ic_stat_check)
        setContentDescription(R.id.widget_action, context.getString(if (next == null) R.string.widget_add else R.string.widget_done))
        setOnClickPendingIntent(R.id.widget_action, if (next == null) action else context.doneIntent(next))
    }
}

/** With wallpaper colours chosen, the widgets wear them too. Older Android keeps Chirl's own. */
private fun RemoteViews.wear(context: Context, prefs: Preferences, vararg parts: Part) {
    if (!prefs.wallpaper || Build.VERSION.SDK_INT < 31) return
    val day = dynamicLightColorScheme(context)
    val night = dynamicDarkColorScheme(context)
    parts.forEach { (view, what, pick) ->
        setColorStateList(view, what, ColorStateList.valueOf(pick(day).toArgb()), ColorStateList.valueOf(pick(night).toArgb()))
    }
}

private data class Part(val view: Int, val what: String, val pick: (ColorScheme) -> Color)

private const val BACK = "setBackgroundTintList"
private const val ICON = "setImageTintList"
private const val WORDS = "setTextColor"
