package app.chirl.widget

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
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import app.chirl.*
import app.chirl.phone.placeVoiceCall
import app.chirl.reminders.dueLabel
import java.nio.ByteBuffer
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
            } finally {
                result?.finish()
            }
        }
    }

    private suspend fun publish(context: Context, dial: Boolean, known: Pair<List<Person>, Preferences>?) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(provider(context, dial))
        if (ids.isEmpty()) return
        val views = if (dial) quickDial(context, known) else reminder(context)
        for (id in ids) {
            val options = manager.getAppWidgetOptions(id)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 80)
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320)
            // Give up padding first on compact launchers to keep the tap targets intact.
            val density = context.resources.displayMetrics.density
            val y = (((height - 48) / 2).coerceIn(0, 16) * density).toInt()
            val content = if (dial) 252 else 96
            val x = (((width - content) / 2).coerceIn(0, 16) * density).toInt()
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

private suspend fun quickDial(context: Context, known: Pair<List<Person>, Preferences>?): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_dial)
    views.setOnClickPendingIntent(R.id.widget_action, open(context, Intent.ACTION_DIAL))
    val rows = runCatching {
        val repos by lazy { deviceRepositories(context) }
        val prefs = known?.second ?: repos.settings.preferences()
        (known?.first ?: people(repos))
            .filter { it.favorite(prefs) && it.preferred(prefs).isNotBlank() }
            .take(4)
            .map { personView(context, it, it.preferred(prefs)) }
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

private fun personView(context: Context, person: Person, number: String): RemoteViews {
    // Both fields belong in the identity. PendingIntent ignores extras when matching taps.
    val intent = Intent(context, WidgetCallActivity::class.java)
        .setData(Uri.fromParts("tel", number, person.id))
        .addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
    return RemoteViews(context.packageName, R.layout.widget_person).apply {
        setImageViewBitmap(R.id.widget_face, avatar(context, person))
        setTextViewText(R.id.widget_name, person.name.trim().substringBefore(' '))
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

private fun avatar(context: Context, person: Person): Bitmap {
    val edge = 128
    val center = edge / 2f
    val result = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val photo = person.photo?.let { readPhoto(context, it) }?.let { bytes ->
        runCatching {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val size = info.size
                decoder.setTargetSampleSize(maxOf(1, minOf(size.width, size.height) / edge))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
    }
    if (photo != null) {
        val scale = edge.toFloat() / minOf(photo.width, photo.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(center - photo.width * scale / 2, center - photo.height * scale / 2)
        }
        val clamp = Shader.TileMode.CLAMP
        paint.shader = BitmapShader(photo, clamp, clamp).apply { setLocalMatrix(matrix) }
        canvas.drawCircle(center, center, center, paint)
    } else {
        paint.color = avatarPalette[person.hue.mod(avatarPalette.size)].toArgb()
        canvas.drawCircle(center, center, center, paint)
        paint.color = AvatarInk.toArgb()
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = edge * 0.4f
        val baseline = center - (paint.ascent() + paint.descent()) / 2
        canvas.drawText(initials(person.name), center, baseline, paint)
    }
    return result
}

private suspend fun reminder(context: Context): RemoteViews {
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
    val due = next?.let { dueLabel(context, it) }
    val action = open(context, Intent.ACTION_VIEW, Uri.parse("chirl://open/reminders"))
    return RemoteViews(context.packageName, R.layout.widget_reminder).apply {
        setTextViewText(R.id.widget_title, title)
        setTextViewText(R.id.widget_due, due.orEmpty())
        setContentDescription(R.id.widget_body, listOfNotNull(title, due).joinToString(", "))
        setOnClickPendingIntent(R.id.widget_body, action)
        setOnClickPendingIntent(R.id.widget_action, action)
    }
}
