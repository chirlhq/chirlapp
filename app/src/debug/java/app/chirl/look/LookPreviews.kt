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
            ChipBar { listOf("Personal", "Money", "Updates", "Offers").forEachIndexed { i, name -> PickChip(name, i == 0, 2 - i) {} } }
            CodeStrip("Quikpy login code", "482 913", "4 8 2 9 1 3", "4:12") {}
            DueItem(Glyph.Card, "Novabank card 4021", "Monday, at least ₹320", "₹6,310", late = false) {}
            BigSum("Spent in December", "₹18,420") {}
            Steps(3, 4, "Step 3 of 4")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                DateMark("26", "Sat", "Saturday")
                QuietButton("Select all") {}
            }
            CouponCard("Fresho", "40% off vegetables", "Ends tonight", true, "GREEN40", {}) {}
            TalkPill(Glyph.In, "Talked for 28 minutes", "18:32, on Personal", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer) {}
            OnlyYou("Vegetarian. Loves filter coffee.") {}
            NextStrip(Glyph.Bell, "Return the sketches", ", tomorrow 09:00", quiet = true) {}
            AskRow(Glyph.Clock, "Send later", "Write now, it goes out at a time you choose") {}
            FindField("", "Name or number") {}
            FacePanel(listOf("Mum", "Priya", "Bela", "Kabir").map { name -> Someone(name, "Call $name", { Bird(Modifier.size(it)) }, {}) {} }, "Open contact")
            Wide { row -> ChirlRow(AnnotatedString("A row over the whole page"), row, AnnotatedString("Its words stay in line"), lead = { QuietLead(Glyph.Shield) }, trail = { NewAt("12:32", 2) }) {} }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AskChip("Missed calls") {}
                NewsBell(true, "What’s new") {}
                Text(marked("plumber", 0..6, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer))
            }
            SheetRow(Glyph.Copy, "Copy number") {}
            LinkRow(Glyph.Phone, "Long calls with Mum") {}
            WaitingRows(2)
            BigButton("Save reminder", icon = Glyph.Bell) {}
            QuickRow("On my way", Glyph.Send) {}
            WeekStrip(
                listOf("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed").mapIndexed { i, name -> StripDay(name, "${24 + i}", name) },
                0,
                choose = {},
            ) { if (it < 2) repeat(it + 1) { Bird(Modifier.size(24.dp)) } }
            FieldBox(Glyph.Phone, "Number", "415 555 0123", {})
            FieldBox(Glyph.Mail, "Email", "", {})
            Overlap(first = { Bird(Modifier.size(it)) }, second = { Bird(Modifier.size(it)) })
            WordsBox("Remind me to", "Ask Mum about the locker", {})
            WordsBox("Message", "Running late, start without me", {}, foot = "180 characters, sends as 2 parts")
            Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(4.dp)) {
                ChoiceTile("In 1 hour", "14:04", false, Modifier.weight(1f).fillMaxHeight()) {}
                ChoiceTile("Tomorrow", "18:30", true, Modifier.weight(1f).fillMaxHeight()) {}
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DayTile("Today", "24", "Today", false, Modifier.weight(1f)) {}
                DayTile("Fri", "25", "Friday", true, Modifier.weight(1f)) {}
                DayTile("", "", "Another day", false, Modifier.weight(1f), Glyph.Calendar) {}
            }
            TimeStepper("18:30", {}, {}) {}
            Paper("Her sister Anu moves in on Saturday.", {}, mark = 27..34)
            QuietButton("Remind me on Saturday, 09:00", icon = Glyph.Bell) {}
            WordsRow("Locker number is 218. The key is with Sunita aunty.", "Mum, 3 December", { Lead(Glyph.Note) }) {}
            HugeSum("₹18,420")
            SumBars(listOf(Bar("1 to 7", "₹4,200", .68f), Bar("8 to 14", "₹0", 0f), Bar("15 to 21", "₹6,150", 1f), Bar("This week", "₹2,240", .36f, true)))
            Fact("Paid with", "Novabank card 4021")
            PlainRow(Glyph.Copy, AnnotatedString("412 555 8890"), detail = "PNR, tap to copy") {}
            WordLink("Not right? Correct it", Glyph.Edit) {}
            TextFold("Your bill of Rs.2,180.00 is due.", "VM-CITYPW, 12:55") {}
            LargeLead(Glyph.Shop)
            Ticket("Saturday 26 December", "Train 01234", "Pune", "Mumbai", "07:15", listOf(Stub("Coach", "C2"), Stub("Seat", "41"), Stub("Status", "Booked")))
            DayGroup("24", "Today", "Today", true) { DayRow("Desk lamp arrives", "Code 6630", Glyph.Box) {} }
            ChirlRow(AnnotatedString("Novabank card 4021"), detail = AnnotatedString("Spent this week"), lead = { Lead(Glyph.Bank) }, trail = { Sum("₹1,240") })
            HangingRow("Green Leaf Grocers", "Card, today", { Sum("₹1,240") }) {}
            QuietPage(Glyph.Bell, "Nothing to remember", "Set a reminder here, or from a call, a note or a bill.", Modifier.height(280.dp))
            SettingRow(Glyph.Palette, "Look and feel", "Chirl green, follows the phone") {}
            OfferRow("Contacts", "To show names, not numbers", { Lead(Glyph.People) }) { OnMark() }
            OfferRow("+91 98000 00001", "Blocked", { QuietLead(Glyph.Block, face = true) }) { QuietButton("Unblock", it) {} }
            SecretField("Passphrase", "mango train", {})
            IconLine(Glyph.Warn, "Write it down. Nobody can recover it.")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ColourTile("Your wallpaper", "Changes with it", sampleOf(true), false, Modifier.weight(1f)) {}
                ColourTile("Chirl green", "Always the same", sampleOf(false), true, Modifier.weight(1f)) {}
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KeyTile("2", "Mum", "Key 2, Mum", Modifier.weight(1f), { Bird(Modifier.size(24.dp)) }) {}
                KeyTile("5", null, "Key 5, not set", Modifier.weight(1f), { PlainLead(Glyph.Plus) }) {}
            }
            CountBar("Personal", "1,206", .8f, true)
            CountBar("Offers", "732", .5f, false)
            WidgetStage { Text("A widget", Modifier.padding(16.dp)) }
            SoundWave(listOf(10, 80, 40, 90, 30, 60, 20, 70), .4f, "4:12") {}
            PlayKeys(false, "1×", "Speed, normal speed", {}, {}) {}
            MomentLine("01:12", "Meet near Indiranagar Metro at 6") {}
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
