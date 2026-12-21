package app.chirl

/**
 * Contacts found by id and by number. Built once for each contact list, so a list row looks a
 * person up in one step instead of reading every contact.
 */
class Directory(people: List<Person>, blocked: List<String>?) {
    private val byId = people.associateBy { it.id }

    /** A number two contacts share belongs to neither, as with [AppState.owner]. */
    private val byAddress: Map<String, Person?> =
        HashMap<String, Person?>().apply {
            people.forEach { person ->
                person.numbers.map(::addressKey).filter(String::isNotEmpty).distinct().forEach {
                    this[it] = if (containsKey(it) && this[it]?.id != person.id) null else person
                }
            }
        }

    private val stopped = blocked.orEmpty().map(::addressKey).filter(String::isNotEmpty).toHashSet()

    fun person(id: String?): Person? = if (id.isNullOrEmpty()) null else byId[id]

    fun owner(number: String): Person? = addressKey(number).takeIf(String::isNotEmpty)?.let(byAddress::get)

    fun blocked(number: String): Boolean = addressKey(number).let { it.isNotEmpty() && it in stopped }
}

private class Built(val people: Any?, val blocked: Any?, val directory: Directory)

@Volatile private var built: Built? = null

/** The [Directory] for this state. It is built again only when the contacts or blocks change. */
val AppState.directory: Directory
    get() {
        val last = built
        if (last != null && last.people === people && last.blocked === blocked) return last.directory
        return Directory(contacts, blocked).also { built = Built(people, blocked, it) }
    }
