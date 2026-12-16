package dev.connect.app.model

import dev.connect.app.Person
import dev.connect.app.Preferences
import dev.connect.app.addressKey
import dev.connect.app.matchNumber
import dev.connect.app.numbers

/**
 * Notes, reminders and choices belong to a person and never to a number, because a number can get a
 * new owner. Android gives a device contact a new identity when it is merged or renamed, so this
 * finds who each missing one has become. [links] is the last known address of each used person.
 */
internal fun moved(
    links: Map<String, String>,
    used: Set<String>,
    present: Set<String>,
    /** The new id of the person behind an old address, or null when the contact is gone. */
    follow: (String) -> String?,
): Map<String, String> = buildMap {
    for (old in used - present) {
        val now = links[old]?.let(follow)
        if (now != null && now in present) put(old, now)
    }
}

internal fun Preferences.moved(from: String, to: String): Preferences {
    fun <T> Map<String, T>.follow() =
        this[from]?.let { (this - from) + (to to (this[to] ?: it)) } ?: this
    return copy(favourites = favourites.follow(), preferred = preferred.follow())
}

/** One person with everything both had. [keep] wins where they differ. */
internal fun joined(
    keep: Person,
    gone: Person,
    same: (String, String) -> Boolean = ::matchNumber,
): Person =
    keep.copy(
        otherNumbers =
            (keep.otherNumbers + gone.numbers)
                .fold(listOf(keep.phone)) { all, n -> if (all.any { same(it, n) }) all else all + n }
                .drop(1),
        email = keep.email.ifBlank { gone.email },
        company = keep.company.ifBlank { gone.company },
        birthday = keep.birthday.ifBlank { gone.birthday },
        photo = keep.photo ?: gone.photo,
    )

/** People who share a number or have the same full name. Each group has at least two. */
internal fun duplicates(
    people: List<Person>,
    key: (String) -> String = ::addressKey,
): List<List<Person>> {
    val owner = people.indices.toMutableList()
    fun root(i: Int): Int = if (owner[i] == i) i else root(owner[i])
    val seen = HashMap<String, Int>()
    people.forEachIndexed { i, person ->
        val name = person.name.trim().lowercase().replace(Regex("\\s+"), " ")
        val marks =
            person.numbers.map { key(it) }.filter(String::isNotEmpty) +
                listOfNotNull(name.takeIf { ' ' in it && it.any(Char::isLetter) }?.let { "name:$it" })
        for (mark in marks) seen.put(mark, i)?.let { owner[root(it)] = root(i) }
    }
    return people.indices.groupBy(::root).values.filter { it.size > 1 }.map { g -> g.map(people::get) }
}
