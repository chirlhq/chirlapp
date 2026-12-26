package app.chirl

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import app.chirl.Sample.ago
import app.chirl.Sample.at
import app.chirl.Sample.call
import app.chirl.Sample.sorted
import app.chirl.Sample.text
import app.chirl.chat.starKey
import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Pictures of the pages about people, in the states of their boards. All people, calls and texts are made up. */
class PeopleGalleryTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val asked = InstrumentationRegistry.getArguments()

    @Before fun separateApp() = assumeTrue(tools.targetContext.packageName.endsWith(".gallery"))

    private class Board(val name: String, val screen: Screen, val state: AppState, val steps: List<() -> Unit> = emptyList())

    private val stranger = "+915555010186"

    private fun strange(time: Long, label: String = "Missed call") =
        Interaction("call-s$time", "", label, localTime(time), stranger, time, incoming = true, missed = label == "Missed call")

    private fun long(date: LocalDateTime) = date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun AppState.with(people: List<Person>, calls: List<Interaction>, texts: List<Interaction>, stars: Set<String> = emptySet()) = runBlocking {
        copy(
            people = people.content(),
            calls = bindPeople(calls.sorted().content(), people),
            messages = bindPeople(texts.sorted().content(), people),
            prefs = prefs!!.copy(stars = stars),
        ).withActivity()
    }

    private fun boards(base: AppState): List<Board> {
        val priya = Sample.people.first().copy(birthday = "12 March")
        val people = listOf(priya) + Sample.people.drop(1)
        val year = LocalDate.now().let { if (it.monthValue > 8) it.year else it.year - 1 }
        val talks =
            Sample.calls + call("priya", "Incoming call, 52m 0s", long(LocalDateTime.of(year, 8, 9, 19, 0))) +
                List(12) { call("priya", if (it % 3 == 0) "Missed call" else "Outgoing call, ${it + 2}m 0s", at(-6L - it * (if (it < 2) 4 else 9), 9 + it, 12), missed = it % 3 == 0) }
        val photos = List(9) { i -> text("priya", "Photo", at(-5L - i, 12, i)).copy(media = listOf(Media(9000L + i, "image/jpeg", null)), caption = "") }
        val kept = Sample.texts.filter { it.number == priya.phone }
        val full =
            base.with(people, talks, Sample.texts + photos, kept.map { starKey(addressKey(it.number), it.timestamp) }.toSet()).let {
                val next = LocalDate.now().let { day -> LocalDate.of(day.year, 3, 11).let { d -> if (d > day) d else d.plusYears(1) } }
                it.copy(
                    notes = listOf(Note("n1", "priya", "Vegetarian. Loves filter coffee.", at(-30, 9, 0)), Note("n2", "priya", "Her sister Anu moves in on Saturday", at(-40, 9, 0))).content(),
                    reminders =
                        listOf(
                            Reminder("r2", "Return the sketches", at(1, 9, 0), personId = "priya", kind = ReminderKind.Personal),
                            Reminder("b1", "Wish Priya a happy birthday", long(next.atTime(9, 0)), personId = "priya", kind = ReminderKind.Birthday),
                        ).content(),
                )
            }
        val number = "4155550123"
        val odd =
            listOf(
                Person("long", "Venkatanarasimharajuvaripeta Subramaniam Iyer", "4155550301", email = "a.very.long.address.of.someone@mail.example.com", company = "Harbour Travel", otherNumbers = listOf("4155550302", "+915555010303"), hue = 4),
                Person("bare", number.replace("123", "404"), "4155550404", hue = 2),
            )
        val rider = text("AX-PARCEL-S", "Parcelo: your rider Ravi, 55550 10186 is out for delivery.", ago(120))
        val known = base.with(people, Sample.calls + strange(ago(90)) + strange(at(-4, 16, 20)), Sample.texts + rider)
        val twins =
            people + Person("k2", "Kabir", "4155557740", hue = 3) +
                Person("p2", "Priya N", number, email = "priya@example.com", hue = 5, photo = "own:none") + Person("d2", "dev thomas", "4155550999", hue = 2)
        val pairs =
            base.with(twins.map { if (it.id == "priya") it.copy(photo = "own:none2") else it }, Sample.calls, Sample.texts)
                .copy(notes = listOf(Note("l1", "gone", "Plumber, comes on Mondays", at(-9, 9, 0)), Note("l2", "gone", "Ask for the bill", at(-8, 9, 0))).content())
        val file =
            File(app.chirl.sms.mmsFolder(tools.targetContext), "family.vcf").apply {
                writeText(
                    listOf("Asha Joshi" to "4155550131", "Farhan Khan" to "4155550170", "Leela Pillai" to "4155550141", "Sunita Das" to "4155550154", "Mum" to "4155550177", "Bela Rao" to "4155550145", "" to "4155550160", "Asha J" to "4155550131")
                        .joinToString("") { (name, n) -> "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:$name\r\nTEL:$n\r\nTEL:+1$n\r\n" + (if (name == "Leela Pillai") "TEL:4155550142\r\n" else "") + "END:VCARD\r\n" }
                )
            }
        val card = Screen(Page.Import, app.chirl.sms.shareable(tools.targetContext, file).toString())
        fun tap(words: String): () -> Unit = { press(words) }
        fun write(label: String, words: String): () -> Unit = { ui.onAllNodes(hasText(label) and hasSetTextAction()).onFirst().performTextInput(words) }
        val about = Screen(Page.Timeline, "priya")
        val unknown = Screen(Page.Unknown, stranger)
        return listOf(
            Board("AboutPriya", about, full),
            Board("AboutEnd", about, full, listOf { ui.onAllNodes(hasText("Share") and hasClickAction()).onFirst().performScrollTo() }),
            Board("AboutMenu", about, full, listOf(tap("More actions"))),
            Board("AboutLong", Screen(Page.Timeline, "long"), base.with(people + odd, Sample.calls, Sample.texts)),
            Board("AboutNoName", Screen(Page.Timeline, "bare"), base.with(people + odd, Sample.calls, Sample.texts).copy(blocked = listOf("4155550404"))),
            Board("NumberUnknown", unknown, known),
            Board("NumberNothing", Screen(Page.Unknown, "+915555010999"), known),
            Board("NumberHidden", Screen(Page.Unknown, ""), base.with(people, Sample.calls + strange(ago(90)).copy(number = "") + strange(at(-4, 16, 20)).copy(number = ""), Sample.texts)),
            Board("NumberBusiness", Screen(Page.Unknown, "AD-NOVABK-T"), known),
            Board("NumberScam", Screen(Page.Unknown, "+915555010199"), known),
            Board("ContactNew", Screen(Page.NewNumber, stranger), known, listOf(write("Name", "Ravi, Parcelo"))),
            Board("ContactProblems", Screen(Page.AddContact), known, listOf(tap("Add number"), tap("Add email"), tap("Add birthday"), write("Email", "nobody"), tap("Save contact"))),
            Board("ContactColour", Screen(Page.NewNumber, stranger), known, listOf(tap("Or pick a colour"))),
            Board("ContactEdit", Screen(Page.EditContact, "long", stranger), base.with(people + odd, Sample.calls, Sample.texts)),
            Board("ContactShare", about, full, listOf(tap("Share"))),
            Board("ContactTools", Screen(Page.ContactTools), pairs),
            Board("ToolsTidy", Screen(Page.ContactTools), base),
            Board("ContactMerge", Screen(Page.ContactTools), pairs, listOf(tap("Merge Priya Nair and Priya N"))),
            Board("ContactImport", card, base),
            Board("CallBlock", unknown, known, listOf(tap("Block this number"))),
            Board("SaveNumber", unknown, known, listOf(tap("Save"))),
            Board("SaveTo", unknown, known, listOf(tap("Save"), tap("Add to a contact"))),
            Board("Details", Screen(Page.Details, "priya"), pairs),
            Board("LookCalls", lookBack(priya, "calls"), full),
            Board("LookPhotos", lookBack(priya, "photos"), full),
            Board("LookStarred", lookBack(priya, "starred"), full),
            Board("LookNotes", lookBack(priya, "notes"), full),
        )
    }

    private fun press(words: String) {
        val node = ui.onAllNodes((hasText(words) or hasContentDescription(words)) and hasClickAction()).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    @Suppress("UNCHECKED_CAST")
    private fun put(model: ConnectModel, state: AppState) {
        val field = ConnectModel::class.java.getDeclaredField("state").apply { isAccessible = true }
        (field.get(model) as MutableStateFlow<AppState>).value = state
    }

    private fun rest() {
        ui.waitForIdle()
        ui.mainClock.advanceTimeBy(1000)
        Thread.sleep(400)
        ui.waitForIdle()
    }

    private fun open(prefs: Preferences): ConnectModel {
        tools.uiAutomation.adoptShellPermissionIdentity()
        lateinit var model: ConnectModel
        ui.runOnUiThread { model = ConnectModel(tools.targetContext.applicationContext as android.app.Application, SavedStateHandle()) }
        // The model reads its own empty storage first. The made-up state then replaces it.
        Thread.sleep(1200)
        model.change { prefs }
        Thread.sleep(300)
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent { ConnectApp(model) }
        return model
    }

    @Test(timeout = 200_000)
    fun people() {
        val only = asked.getString("only")?.takeIf { it.isNotEmpty() }?.split(',')?.toSet()
        val look = asked.getString("look").orEmpty()
        val prefs = Preferences(onboarded = true, movedIn = true, theme = if ("dark" in look || "black" in look) "Dark" else "Light", black = "black" in look)
        val model = open(prefs)
        val base = runBlocking { Sample.state(prefs) }
        put(model, base)
        for (board in boards(base)) {
            if (only != null && board.name !in only) continue
            // Each page starts new, also after a sheet or a form that asks before it closes.
            ui.runOnUiThread { model.places.open(Screen(Page.Activity)) }
            rest()
            put(model, board.state)
            ui.runOnUiThread { model.places.open(board.screen) }
            rest()
            put(model, board.state)
            rest()
            board.steps.forEach { step ->
                runCatching(step).onFailure { android.util.Log.w("Gallery", board.name, it) }
                rest()
            }
            Thread.sleep(300)
            save(board.name + look)
            repeat(if (board.steps.isEmpty()) 1 else 3) {
                if (shown("Keep editing")) press("Discard") else if (!shown("Needs you")) tools.uiAutomation.executeShellCommand("input keyevent 4").close()
                Thread.sleep(400)
                rest()
            }
            if (shown("Keep editing")) press("Discard")
            rest()
        }
    }

    private fun shown(words: String) = ui.onAllNodes(hasText(words, substring = true) or hasContentDescription(words)).fetchSemanticsNodes().isNotEmpty()

    /** Adding, joining and importing with the real storage of this separate app. */
    @Test(timeout = 90_000)
    fun flows() {
        val contacts = deviceRepositories(tools.targetContext).contacts
        fun saved() = runBlocking { (contacts.load() as? Content.Ready)?.value.orEmpty().filter { it.lookupUri == null } }
        runBlocking { saved().forEach { contacts.delete(it) } }
        val model = open(Preferences(onboarded = true, movedIn = true, theme = "Light"))
        fun go(screen: Screen) {
            ui.runOnUiThread { model.places.open(screen) }
            rest()
        }
        fun write(label: String, words: String) = ui.onAllNodes(hasText(label) and hasSetTextAction()).onFirst().performTextInput(words)
        try {
            // A new contact, with its note.
            go(Screen(Page.NewNumber, "4155550901"))
            write("Name", "Riya Shah")
            press("Note")
            rest()
            ui.onAllNodes(hasContentDescription("What to remember")).onFirst().performTextInput("Likes tea")
            press("Done")
            rest()
            press("Save contact")
            Thread.sleep(1500)
            rest()
            assertTrue("the note is on the page", shown("Likes tea"))
            // One more number for her, from the page of the number.
            go(Screen(Page.Unknown, "4155550902"))
            press("Save")
            rest()
            press("Add to a contact")
            rest()
            // The phone can have many contacts of its own, so she is searched for.
            ui.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Riya")
            rest()
            press("Riya Shah")
            rest()
            press("Save changes")
            Thread.sleep(1500)
            rest()
            assertEquals(2, saved().single().numbers.size)
            save("FlowAdded")
            // The same person twice, joined.
            runBlocking { contacts.add(Person("twin", "riya shah", "4155550903", email = "riya@example.com")) }
            ui.runOnUiThread { model.refresh(true) }
            Thread.sleep(1500)
            go(Screen(Page.ContactTools))
            ui.onAllNodes(hasContentDescription("Merge ", substring = true) and hasContentDescription("Riya", substring = true) and hasClickAction()).onFirst().performClick()
            rest()
            assertTrue(shown("Keeps"))
            assertEquals("nothing changed yet", 2, saved().size)
            ui.onAllNodes(hasText("Merge") and hasClickAction()).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
            Thread.sleep(1500)
            rest()
            val whole = saved().single()
            assertEquals(3, whole.numbers.size)
            assertEquals("riya@example.com", whole.email)
            assertFalse("she is tidy", shown("Merge Riya"))
            // One person of the file stays out.
            val file =
                File(app.chirl.sms.mmsFolder(tools.targetContext), "two.vcf").apply {
                    writeText(listOf("Asha" to "4155550911", "Leela" to "4155550912", "Old" to "4155550901").joinToString("") { (n, t) -> "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:$n\r\nTEL:$t\r\nTEL:$t\r\nEND:VCARD\r\n" })
                }
            go(Screen(Page.Import, app.chirl.sms.shareable(tools.targetContext, file).toString()))
            Thread.sleep(800)
            rest()
            ui.onAllNodes(hasText("Leela")).onFirst().performClick()
            rest()
            press("Save 1 contact")
            Thread.sleep(1500)
            rest()
            assertTrue(saved().any { it.name == "Asha" && it.otherNumbers.isEmpty() })
            assertFalse(saved().any { it.name == "Leela" || it.name == "Old" })
        } finally {
            runBlocking { saved().forEach { contacts.delete(it) } }
        }
    }

    /** Frames of a face on its way to its page and back. On a wide screen the row of the open person stays lit. */
    @Test(timeout = 60_000)
    fun travel() {
        val look = asked.getString("look").orEmpty()
        val prefs = Preferences(onboarded = true, movedIn = true, theme = "Light")
        val model = open(prefs)
        val state = runBlocking { Sample.state(prefs) }
        put(model, state)
        ui.runOnUiThread { model.places.open(Screen(Page.Contacts)) }
        rest()
        put(model, state)
        rest()
        save("Travel0$look")
        ui.mainClock.autoAdvance = false
        tapDev()
        frames("TravelThere$look")
        ui.mainClock.autoAdvance = true
        rest()
        save("TravelOpen$look")
        ui.mainClock.autoAdvance = false
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        frames("TravelBack$look")
        ui.mainClock.autoAdvance = true
        rest()
        // The trail is still there the second time.
        ui.mainClock.autoAdvance = false
        tapDev()
        frames("TravelAgain$look")
    }

    // Scrolling to it would wait for a clock that stands still. The tabs beside this one are built too, but out of sight.
    private fun tapDev() {
        val rows = ui.onAllNodes(hasText("Dev Thomas") and hasClickAction())
        val seen = rows.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.width > 0 && it.boundsInRoot.height > 0 }
        rows[seen].performClick()
    }

    private fun frames(name: String) =
        repeat(4) {
            ui.mainClock.advanceTimeBy(64)
            Thread.sleep(150)
            save(name + it)
        }

    private fun save(name: String) {
        val picture = tools.uiAutomation.takeScreenshot()
        val folder = File(tools.targetContext.getExternalFilesDir(null), "gallery").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
