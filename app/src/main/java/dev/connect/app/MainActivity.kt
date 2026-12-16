package dev.connect.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.lifecycleScope
import dev.connect.app.sms.MAX_PHOTOS
import dev.connect.app.sms.keepPhoto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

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

    @Suppress("DEPRECATION")
    private fun receive(intent: Intent) {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(5000)
        val uris =
            if (intent.action == Intent.ACTION_SEND)
                listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        // A file address could point into Chirl's own storage.
        val safe = uris.filter { it.scheme == "content" && it.authority != "$packageName.files" }
        lifecycleScope.launch {
            val files =
                safe.take(MAX_PHOTOS).mapNotNull {
                    if (intent.type?.contains("vcard") == true) keepCard(this@MainActivity, it)
                    else keepPhoto(this@MainActivity, it)
                }
            if (files.size < uris.size)
                Toast.makeText(
                        this@MainActivity,
                        if (files.isEmpty()) "Chirl couldn’t read this file"
                        else "Chirl took ${files.size} of ${uris.size} files",
                        Toast.LENGTH_LONG,
                    )
                    .show()
            if (text.isBlank() && files.isEmpty()) return@launch
            model.share(text, files)
            incoming.value = Screen(Page.NewMessage)
        }
    }

    private fun accept(intent: Intent) {
        if (intent.action == Intent.ACTION_DIAL) {
            val number = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
            incoming.value = Screen(Page.Dial, number.take(80))
            return
        }
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            receive(intent)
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
        } else if (intent.action == Intent.ACTION_VIEW && uri.scheme == "content") {
            incoming.value = Screen(Page.Import, uri.toString())
        }
    }
}
