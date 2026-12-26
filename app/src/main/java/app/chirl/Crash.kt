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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.system.exitProcess

/** Shows [CrashActivity] when Chirl fails in front of someone, in place of the system's dialog. */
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
        setContent { ConnectTheme { CrashPage(::restart) } }
    }

    private fun restart() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}

/** Says that nothing is lost, and starts again on a tap. Never by itself, or it could go round for ever. */
@Composable
internal fun CrashPage(restart: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f), Alignment.Center) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Grey and still, because this is no moment for a cheerful bird.
                    Bird(Modifier.width(84.dp), color = colors.onSurfaceVariant)
                    Text(
                        "Chirl stopped working",
                        Modifier.padding(top = 22.dp).semantics { heading() },
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        "Your calls, texts and contacts are still safe on this phone.",
                        Modifier.padding(top = 8.dp).widthIn(max = 300.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading),
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            BigButton("Start Chirl again", Modifier.widthIn(max = 520.dp).padding(bottom = 20.dp), tap = restart)
        }
    }
}
