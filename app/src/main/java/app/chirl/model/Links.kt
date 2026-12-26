package app.chirl.model

import app.chirl.Person
import app.chirl.Preferences
import app.chirl.addressKey
import app.chirl.matchNumber
import app.chirl.numbers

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

/** Why these people look like one, or null when more than one thing makes them alike. */
internal fun alike(group: List<Person>, key: (String) -> String = ::addressKey): String? {
    val shared = group.map { p -> p.numbers.map(key).filter(String::isNotEmpty).toSet() }.reduce(Set<String>::intersect)
    return when {
        shared.isNotEmpty() -> "same number"
        group.map { it.name.trim().lowercase().replace(Regex("\\s+"), " ") }.distinct().size == 1 -> "same name"
        else -> null
    }
}

/** What a merge will do, said before anything changes. */
internal data class MergePlan(
    val keep: Person,
    val others: List<Person>,
    /** What does not come along, by whom it belongs to: "the photo", "the email". */
    val lost: List<Pair<Person, List<String>>>,
) {
    /** Android joins its own contacts and picks the name, so nobody can say which one stays. */
    val byAndroid
        get() = others.any { it.lookupUri != null }
}

/** A contact of the phone is kept, because other apps use it too. */
internal fun mergePlan(people: List<Person>, same: (String, String) -> Boolean = ::matchNumber): MergePlan {
    val keep = people.find { it.lookupUri != null } ?: people.first()
    val others = people.filter { it.id != keep.id }
    var whole = keep
    val lost =
        others.mapNotNull { gone ->
            // Android keeps everything of two contacts that it joins.
            if (gone.lookupUri != null) return@mapNotNull null
            // Only numbers can be added to a contact of the phone. In Chirl the empty places fill up too.
            val device = keep.lookupUri != null
            fun drops(has: String?, stays: String?) = !has.isNullOrBlank() && !has.trim().equals(stays?.trim(), true) && (device || !stays.isNullOrBlank())
            val parts =
                listOfNotNull(
                    "photo".takeIf { drops(gone.photo, whole.photo) },
                    "email".takeIf { drops(gone.email, whole.email) },
                    "company".takeIf { drops(gone.company, whole.company) },
                    "birthday".takeIf { drops(gone.birthday, whole.birthday) },
                )
            if (!device) whole = joined(whole, gone, same)
            if (parts.isEmpty()) null else gone to parts
        }
    return MergePlan(keep, others, lost)
}
