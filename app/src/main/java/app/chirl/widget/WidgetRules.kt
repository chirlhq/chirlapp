package app.chirl.widget

import app.chirl.Person
import app.chirl.numbers
import app.chirl.reminders.Reminder

internal fun canCall(
    people: List<Person>,
    id: String,
    number: String,
    matches: (String, String) -> Boolean,
): Boolean {
    if (id.isBlank() || number.isBlank()) return false
    // A shared number no longer identifies just the person shown on the widget.
    val owner = people.singleOrNull { person -> person.numbers.any { matches(it, number) } }
    return owner?.id == id
}

internal fun nextReminder(items: List<Reminder>) =
    items.filter { it.pending }.minByOrNull { it.dueAt }
