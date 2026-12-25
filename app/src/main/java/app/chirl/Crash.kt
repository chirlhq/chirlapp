package app.chirl

import app.chirl.look.*
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.chirl.art.Art
import app.chirl.art.EmptyState
import kotlin.system.exitProcess

/** Shows [CrashActivity] when Connect fails in front of someone, in place of the system's dialog. */
internal object CrashGuard {
    /** Whether the main screen is showing. Failures anywhere else are left to Android. */
    @Volatile var watching = false
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val shown =
                watching &&
                    runCatching {
                            app.startActivity(
                                Intent(app, CrashActivity::class.java)
                                    .addFlags(
                                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                            Intent.FLAG_ACTIVITY_CLEAR_TASK
                                    )
                            )
                        }
                        .isSuccess
            if (shown) {
                Log.e("Chirl", "Stopped on " + thread.name, error)
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
            system?.uncaughtException(thread, error)
        }
    }
}

/**
 * Runs in its own process, so it still works after the main one has failed. It reads nothing from
 * storage, because storage may be what failed. That is why it follows the system theme.
 */
class CrashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ConnectTheme {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
                        EmptyState(
                            Art.Unplugged,
                            "Chirl stopped working",
                            "Your calls, messages and contacts are still on this phone.",
                            Modifier.verticalScroll(rememberScrollState()),
                        ) {
                            SpringButton(::restart) { Text("Restart Chirl") }
                        }
                    }
                }
            }
        }
    }

    private fun restart() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}
