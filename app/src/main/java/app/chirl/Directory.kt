package app.chirl

/**
 * Contacts found by id and by number. Built once for each contact list, so a list row looks a
 * person up in one step instead of reading every contact.
 */
class Directory(people: List<Person>, blocked: List<String>?) {
    private val byId = people.associateBy { it.id }

    private val byAddress: Map<String, Person?> = ownersOf(people)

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

/**
 * Whose number it is, among all contacts that have it. The same person can be saved in Chirl and on
 * the phone, and then the phone's contact answers. A number of two different people is nobody's.
 */
internal fun soleOwner(sharing: List<Person>): Person? {
    val each = sharing.distinctBy { it.id }
    if (each.size < 2) return each.firstOrNull()
    val name = each.first().name.trim()
    return if (name.isNotEmpty() && each.all { it.name.trim().equals(name, ignoreCase = true) })
        each.firstOrNull { it.lookupUri != null } ?: each.first()
    else null
}

/** The owner of each number, by its normalized form. */
internal fun ownersOf(people: List<Person>): Map<String, Person?> =
    people
        .flatMap { person -> person.numbers.map(::addressKey).filter(String::isNotEmpty).distinct().map { it to person } }
        .groupBy({ it.first }, { it.second })
        .mapValues { soleOwner(it.value) }
