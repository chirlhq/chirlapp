package app.chirl.smart

/** A web or mail address in a message, and what opening it should go to. */
data class Link(val range: IntRange, val target: String)

private val ADDRESS =
    Regex(
        """(?i)\b(?:https?://[^\s<>"]+|www\.[^\s<>"]+|""" +
            """[a-z0-9][a-z0-9-]*(?:\.[a-z0-9-]+)*\.(?:com|in|org|net|io|co|me|ly|app|info|gov|edu|xyz|link|page)""" +
            """(?:/[^\s<>"]*)?(?![\w@])|[\w.+-]+@[\w-]+(?:\.[\w-]+)+)""",
    )

/** Punctuation that ends a sentence is not part of the address before it. */
private val TRAILING = Regex("""[.,;:!?'")\]]+$""")

/**
 * Finds addresses with fixed rules. "Rs.2,499.00" and "A/c XX1234" are not addresses; "bit.ly/x",
 * "www.example.in" and "help@example.com" are.
 */
fun findLinks(text: String): List<Link> =
    ADDRESS.findAll(text)
        .mapNotNull { match ->
            val value = match.value.replace(TRAILING, "")
            if (value.isEmpty()) return@mapNotNull null
            val range = match.range.first until match.range.first + value.length
            val target =
                when {
                    value.contains("://") -> value
                    '@' in value && '/' !in value -> "mailto:$value"
                    else -> "https://$value"
                }
            Link(range, target)
        }
        .toList()
