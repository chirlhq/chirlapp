package app.chirl.look

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** Every shared part on one page. Only in debug builds, for previews and the gallery. */
@Composable
internal fun LookSamples() {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).systemBarsPadding().padding(16.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            StateHead("Nothing leaves this phone", "Chirl has no internet permission.")
            SectionHead("Needs you", action = "See all")
            ChirlRow(AnnotatedString("Card 4021"), detail = AnnotatedString("₹6,310, due Monday"), lead = { Lead(Glyph.Card) }, trail = { Onward() }) {}
            RowActions(listOf(Part("Call", Glyph.Phone) {}, Part("Message", Glyph.Message) {}, Part("18:00", Glyph.Bell) {}))
            ChirlRow(
                AnnotatedString("A selected row"),
                detail = AnnotatedString("It has a colour, so it has corners"),
                lead = { CheckBox(true) },
                trail = { RowCall("Call") {} },
                color = MaterialTheme.colorScheme.secondaryContainer,
                ink = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {}
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CheckBox(false)
                DoneRing("Mark done") {}
                Toggle(true)
                Toggle(false)
                DueLine("Due since 14:01")
            }
            Segments(listOf(0 to "Personal", 1 to "Money", 2 to "Offers"), 0) {}
            AnswerRow("Money spent", "Counts in December", chosen = true) {}
            AnswerRow("Money received", "Shows with a plus", chosen = false) {}
            SpeakCard { Text("A tail means that it speaks.") }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CopyButton {}
                CopyDot("Copy") {}
                CloseDot({})
                PlusButton("New reminder") {}
            }
            BigButton("Save reminder", icon = Glyph.Bell) {}
            QuickRow("On my way", Glyph.Send) {}
            CallerCard("Akash Mehta", Modifier.heightIn(min = 320.dp), face = { Bird(Modifier.size(it)) }) { Text("Calling") }
            SayCard("+91 98000 00001", "India, mobile.", "Who’s this?", short = true, picture = { Doorway(false, Modifier.size(140.dp)) })
            SayCard("+91 98000 00001", null, "Careful, it may be a fake", warn = true, picture = {})
        }
    }
}

@Preview(name = "Light", heightDp = 1000)
@Preview(name = "Dark", heightDp = 1000, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Large text", heightDp = 1600, fontScale = 2f)
@Preview(name = "Narrow", heightDp = 1000, widthDp = 360)
private annotation class EveryLook

@EveryLook
@Composable
private fun LookPreview() = ConnectTheme { LookSamples() }

@Preview(name = "Pure black", heightDp = 1000)
@Composable
private fun BlackPreview() = ConnectTheme("Dark", black = true) { LookSamples() }
