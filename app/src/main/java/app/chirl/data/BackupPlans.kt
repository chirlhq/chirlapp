package app.chirl.data

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CancellationException
import app.chirl.MainActivity
import android.content.pm.PackageManager
import android.app.PendingIntent
import android.app.NotificationManager
import android.app.NotificationChannel
import android.app.Notification
import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import app.chirl.model.vaultOf
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How often Chirl backs up on its own. */
enum class Every(val title: String, val days: Long) { Off("Off", 0), Daily("Daily", 1), Weekly("Weekly", 7) }

/**
 * What the person chose about backups and how the last one went. [key] is made from the passphrase.
 * The passphrase itself is never kept, and the whole record is encrypted by [PrivateStore].
 */
@Serializable
data class BackupPlan(
    val every: Every = Every.Off,
    /** The one file that scheduled backups replace. */
    val target: String = "",
    val place: String = "",
    val texts: Boolean = true,
    val salt: String = "",
    val key: String = "",
    val last: Long = 0,
    val count: Int = 0,
    val failed: Boolean = false,
    /** Texts in a prepared backup that is being copied to its place. Below zero when none is. */
    val pending: Int = -1,
) {
    val locked
        get() = key.isNotEmpty()
    /** The copy stopped halfway, so the file at its place may not open. */
    val broken
        get() = failed || pending >= 0
    /** Everything a backup needs to run without the person. */
    val ready
        get() = locked && target.isNotEmpty()
}

class BackupPlans(context: Context) {
    private val context = context.applicationContext
    private val store = PrivateStore(this.context)

    suspend fun load(): BackupPlan =
        withContext(Dispatchers.IO) {
            runCatching { store.read(KEY)?.let { json.decodeFromString<BackupPlan>(it) } }.getOrNull() ?: BackupPlan()
        }

    /** Saves the plan and puts Android's own scheduler in step with it. */
    suspend fun save(plan: BackupPlan) =
        withContext(Dispatchers.IO) {
            store.write(KEY, json.encodeToString(plan))
            arm(plan)
        }

    /**
     * Force-stopping an app makes Android forget its jobs, so each start of Chirl sets a lost one
     * again. A copy that stopped halfway is finished first.
     */
    suspend fun arm() =
        withContext(Dispatchers.IO) {
            arm(load())
            one.withLock {
                val plan = load()
                if (plan.pending >= 0 && plan.ready) deliver(plan)
            }
        }

    private fun arm(plan: BackupPlan) {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (plan.every == Every.Off || !plan.ready) {
            jobs.cancel(JOB)
            return
        }
        val period = plan.every.days * 24 * 3_600_000L
        // Setting the same job again would start its wait from the beginning.
        if (jobs.getPendingJob(JOB)?.intervalMillis == period) return
        jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(context, BackupJob::class.java))
                .setPeriodic(period)
                .setRequiresCharging(true)
                .setRequiresDeviceIdle(true)
                .setPersisted(true)
                .build()
        )
    }

    /** Keeps the right to write to [target] after a restart, and remembers its name. */
    suspend fun choose(target: Uri): Boolean {
        val kept =
            runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        target,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
                .isSuccess
        if (!kept) return false
        val name =
            withContext(Dispatchers.IO) {
                runCatching {
                        context.contentResolver.query(target, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }
                    }
                    .getOrNull()
            }
        // What was saved before is somewhere else, so this place has no backup yet.
        renew { it.copy(target = target.toString(), place = name ?: "The file you chose") }
        return true
    }

    /** Slow on purpose: a stolen file must be expensive to guess at. */
    suspend fun lock(passphrase: CharArray) =
        withContext(Dispatchers.Default) {
            val made = newKey(passphrase)
            passphrase.fill(' ')
            val coder = Base64.getEncoder()
            // The file there still opens only with the old passphrase, so it no longer counts.
            renew { it.copy(salt = coder.encodeToString(made.salt), key = coder.encodeToString(made.key)) }
        }

    private suspend fun renew(change: (BackupPlan) -> BackupPlan) =
        one.withLock {
            vaultOf(context).discard()
            save(change(load()).copy(last = 0, count = 0, failed = false, pending = -1))
        }

    /**
     * Writes the backup and opens it again. The result is part of the plan, so the page can show it.
     * One at a time: a second run would write into the file the first one is copying.
     */
    suspend fun run(): Boolean =
        one.withLock {
            val plan = load()
            if (!plan.ready) return@withLock false
            working.value = true
            try {
                val coder = Base64.getDecoder()
                val readable = context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
                // Without access, texts that are already in the backup must not be replaced by none.
                if (plan.texts && !readable && plan.count > 0) throw SecurityException("no texts")
                val count =
                    vaultOf(context)
                        .prepare(ArchiveKey(coder.decode(plan.salt), coder.decode(plan.key)), plan.texts && readable)
                save(load().copy(pending = count))
                deliver(load())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                save(load().copy(failed = true))
                false
            } finally {
                working.value = false
            }
        }

    /** Puts the prepared backup in its place. When that fails it is kept, to try again. */
    private suspend fun deliver(plan: BackupPlan): Boolean {
        val done =
            try {
                vaultOf(context).deliver(Uri.parse(plan.target))
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        val now = load()
        save(
            if (done) now.copy(failed = false, last = System.currentTimeMillis(), count = plan.pending, pending = -1)
            else now.copy(failed = true)
        )
        return done
    }

    companion object {
        private const val KEY = "backup.plan.v1"
        private const val JOB = 4_101
        private val json = Json { ignoreUnknownKeys = true }

        /** The open app and Android's job share one draft and one target. */
        private val one = Mutex()
        private val working = MutableStateFlow(false)

        /** True while a backup is being made, by hand or by Android. */
        val running = working.asStateFlow()
    }
}

/** Runs while the phone charges and nobody uses it, which is mostly at night. */
class BackupJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work =
            scope.launch {
                val saved = BackupPlans(this@BackupJob).run()
                if (!saved) tellFailed(this@BackupJob)
                jobFinished(params, !saved)
            }
        return true
    }

    /** Android needs the phone back. The job starts again later. */
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/** Nobody watches a backup at night, so a failed one says so, without a sound. */
private fun tellFailed(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return
    manager.createNotificationChannel(NotificationChannel("backup", "Backup", NotificationManager.IMPORTANCE_LOW))
    val open =
        PendingIntent.getActivity(
            context,
            0,
            Intent(Intent.ACTION_VIEW, Uri.parse("chirl://open/backup"))
                .setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
    manager.notify(
        732,
        Notification.Builder(context, "backup")
            .setSmallIcon(app.chirl.R.drawable.ic_stat_message)
            .setContentTitle("Chirl couldn’t back up")
            .setContentText("Open Backup to see what it needs.")
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build(),
    )
}
