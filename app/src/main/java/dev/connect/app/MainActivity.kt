package dev.connect.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val model by viewModels<ConnectModel>()
    private val incoming = MutableStateFlow<Screen?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashGuard.install(this)
        enableEdgeToEdge()
        if (savedInstanceState == null) accept(intent)
        else
            savedInstanceState.getString("pendingScreen")?.let {
                incoming.value =
                    Screen(Page.valueOf(it), savedInstanceState.getString("pendingAddress"))
            }
        setContent { ConnectApp(model, incoming.collectAsState().value) { incoming.value = null } }
    }

    override fun onStart() {
        super.onStart()
        CrashGuard.watching = true
    }

    override fun onStop() {
        CrashGuard.watching = false
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingScreen", incoming.value?.page?.name)
        outState.putString("pendingAddress", incoming.value?.id)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        accept(intent)
    }

    private fun accept(intent: Intent) {
        if (intent.action == Intent.ACTION_DIAL) {
            val number = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
            incoming.value = Screen(Page.Dial, number.take(80))
            return
        }
        val uri = intent.data ?: return
        if (intent.action == Intent.ACTION_SENDTO) {
            val text =
                intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT)
            val request =
                dev.connect.app.sms.composeRequest(uri.schemeSpecificPart.orEmpty(), text)
            if (request == null) incoming.value = Screen(Page.NewMessage)
            else {
                model.suggestDraft(request.number, request.body)
                incoming.value = Screen(Page.Chat, request.number)
            }
            return
        }
        if (intent.action == Intent.ACTION_VIEW && uri.scheme == "connect" && uri.host == "open") {
            incoming.value = linkTarget(uri.path.orEmpty())
        }
    }
}
