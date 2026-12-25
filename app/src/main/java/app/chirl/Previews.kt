package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

/** Design-time data only. Runtime repositories never insert sample conversations. */
internal object PreviewData {
    val people =
        listOf(
            Person("a", "Akash Mehta", "", hue = 0),
            Person("b", "Mum", "", hue = 1),
            Person("c", "Riya Shah", "", hue = 2),
            Person("d", "Unknown number", "", hue = 3),
        )
    val calls = Feed {
        listOf(
                Interaction("call1", "a", "Incoming call / 4 min", "12:45"),
                Interaction("call2", "c", "Missed call", "10:15"),
                Interaction("call3", "d", "Unknown caller", "09:38"),
            )
            .content()
    }
    val messages = Feed { listOf(Interaction("sms1", "b", "Reached safely", "11:30")).content() }

    suspend fun state() =
        AppState(
            prefs = Preferences(true),
            people = people.content(),
            calls = calls.load(),
            messages = messages.load(),
        )
            .withActivity()
}

@Preview(showBackground = true, widthDp = 390, heightDp = 720)
@Composable
private fun ActivityPreview() {
    val state = androidx.compose.runtime.produceState(AppState()) { value = PreviewData.state() }
    ConnectTheme { Surface { Column { ActivityFeed(state.value, {}, {}, {}, { _, _ -> }) } } }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 720)
@Composable
private fun ContactPreview() {
    ConnectTheme { ContactForm({ _, _ -> }, false, null, {}) }
}
