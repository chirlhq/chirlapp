package app.chirl

import kotlinx.serialization.Serializable

@androidx.annotation.Keep
@Serializable
enum class Page(val title: String) {
    Activity("Chirl"),
    Calls("Calls"),
    Messages("Messages"),
    Contacts("Contacts"),
    Settings("Settings"),
    Setup("Setup"),
    Notifications("Notifications"),
    Privacy("Privacy & backup"),
    Appearance("Appearance"),
    AddContact("Add contact"),
    Search("Search"),
    Suggestions("Suggestions"),
    Reminders("Reminders"),
    Reminder("Reminder"),
    Timeline("Timeline"),
    Unknown("Timeline"),
    NewNumber("Add contact"),
    EditContact("Edit contact"),
    Details("Details"),
    Chat("Conversation"),
    NewMessage("New message"),
    Note("Private note"),
    Dial("Keypad"),
    Protection("Spam & blocking"),
    Trash("Trash"),
    Codes("Codes"),
    Calling("Call settings"),
    SpeedDial("Speed dial"),
    Channels("Channels"),
    Schedule("Schedule"),
    Scheduled("Scheduled texts"),
    Archived("Archived"),
    Widgets("Widgets"),
    Finance("Finance"),
    Transaction("Transaction"),
    Alerts("Alerts"),
    Backup("Backup"),
    Restore("Restore"),
    Recordings("Recordings"),
    Recording("Recording"),
    Summary("Summary"),
    ContactTools("Manage contacts"),
    Import("Import contacts"),
}

val tabs = listOf(Page.Activity, Page.Calls, Page.Messages, Page.Contacts)

@Serializable data class Screen(val page: Page, val id: String? = null, val item: String? = null)

fun linkTarget(path: String): Screen? =
    when (path) {
        "/activity" -> Screen(Page.Activity)
        "/calls" -> Screen(Page.Calls)
        "/calls/missed" -> Screen(Page.Calls, item = "missed")
        "/messages" -> Screen(Page.Messages)
        "/contacts" -> Screen(Page.Contacts)
        "/contacts/new" -> Screen(Page.AddContact)
        "/settings" -> Screen(Page.Settings)
        "/setup" -> Screen(Page.Setup)
        "/notifications" -> Screen(Page.Notifications)
        "/reminders" -> Screen(Page.Reminders)
        "/finance" -> Screen(Page.Finance)
        "/scheduled" -> Screen(Page.Scheduled)
        "/privacy" -> Screen(Page.Privacy)
        "/protection" -> Screen(Page.Protection)
        else -> null
    }
