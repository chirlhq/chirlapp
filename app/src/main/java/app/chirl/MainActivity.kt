package app.chirl

import app.chirl.look.*
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val model by viewModels<ConnectModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashGuard.install(this)
        enableEdgeToEdge()
        // Chirl draws its own colour under the system buttons.
        window.isNavigationBarContrastEnforced = false
        // A link not opened yet is kept by the model, with all of its parts.
        // From Recents, Android hands over the link that once started Chirl. It was opened then.
        val again = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null) { if (!again) accept(intent) }
        else Rebuilt.start(window.decorView)
        setContent { ConnectApp(model) }
    }

    override fun onStart() {
        super.onStart()
        CrashGuard.watching = true
    }

    override fun onStop() {
        CrashGuard.watching = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        accept(intent)
    }

    @Suppress("DEPRECATION")
    private fun receive(intent: Intent) {
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().take(5000)
        val uris =
            if (intent.action == Intent.ACTION_SEND)
                listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        // A file address could point into Chirl's own storage.
        val safe = uris.filter { it.scheme == "content" && it.authority != "$packageName.files" }
        // The model copies the files, so turning the phone meanwhile loses nothing.
        model.receive(text, safe, uris.size, card = intent.type?.contains("vcard") == true)
    }

    private fun accept(intent: Intent) {
        if (intent.action == Intent.ACTION_DIAL) {
            val number = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
            model.places.open(Screen(Page.Dial, number.take(80)))
            return
        }
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            receive(intent)
            return
        }
        val uri = intent.data ?: return
        if (intent.action == Intent.ACTION_SENDTO) {
            val text =
                intent.getStringExtra("sms_body") ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            val link = app.chirl.sms.smsLink(uri.encodedSchemeSpecificPart.orEmpty(), text)
            val people = link.numbers.distinctBy(::addressKey)
            if (people.isEmpty() || people.size > app.chirl.chat.MAX_GROUP) {
                // Nobody is chosen yet, so the words wait until someone is.
                if (link.body.isNotBlank()) model.share(link.body, emptyList())
                model.places.open(Screen(Page.NewMessage))
            } else {
                if (intent.getBooleanExtra(app.chirl.phone.ANSWERS, false))
                    app.chirl.phone.DialActivity.answered(this, people.first())
                val chat = people.singleOrNull() ?: app.chirl.sms.groupId(people)
                model.suggestDraft(chat, link.body)
                model.places.open(Screen(Page.Chat, chat))
            }
            return
        }
        if (intent.action == Intent.ACTION_VIEW && uri.scheme == "chirl" && uri.host == "open") {
            linkTarget(uri.path.orEmpty())?.let(model.places::open)
        } else if (intent.action == Intent.ACTION_VIEW && uri.scheme == "content") {
            model.places.open(Screen(Page.Import, uri.toString()))
        }
    }
}
