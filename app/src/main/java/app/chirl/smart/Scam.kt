package app.chirl.smart

private val I = RegexOption.IGNORE_CASE

/** What a scam pretends to be about, and how to say that. */
private val STORIES =
    listOf(
        Regex("""\bkyc\b|\b(?:bank|savings) (?:account|a/c)\b|\b(?:debit|credit|atm) card\b|\bnet ?banking\b""", I) to
            "It talks about your bank or KYC",
        Regex("""\belectricity\b|\bpower (?:supply|connection)\b|\bgas connection\b""", I) to
            "It talks about your electricity or gas",
        Regex("""\b(?:parcel|courier|customs|package)\b""", I) to "It talks about a parcel",
        Regex("""\b(?:police|income tax|cbi|narcotics|arrest|court case|e-?challan)\b""", I) to
            "It sounds like the police or a government office",
    )

/** These promise something, so they need no threat to be suspicious. */
private val PROMISES =
    listOf(
        Regex("""\blottery\b|\blucky draw\b|\byou(?:'|’)?(?: ha)?ve won\b|\bclaim your (?:prize|reward)\b""", I) to
            "It promises a prize",
        Regex("""\bpart[- ]?time (?:job|work)\b|\bearn (?:up ?to )?(?:rs\.?|inr|₹) ?\d""", I) to "It promises easy money",
    )

private val THREAT =
    Regex(
        """\bimmediately\b|\burgent(?:ly)?\b|\bwithin \d+ ?(?:min|hour|hr)|\b(?:last|final) (?:warning|notice|chance)\b|""" +
            """\bwill be (?:cut|blocked|suspended|disconnected|closed|deactivated|stopped|returned)\b|""" +
            """\b(?:is|has been|get) (?:blocked|suspended|deactivated|on hold)\b""",
        I,
    )
private val ASKS_CODE = Regex("""\b(?:send|share|tell|give|forward)\b[^.\n]{0,24}\b(?:otp|pin|cvv|password)\b""", I)
private val NEVER = Regex("""\b(?:do not|don(?:'|’)?t|never) (?:ever )?(?:send|share|tell|give|forward)\b""", I)
private val ASKS_CALL = Regex("""\b(?:call|contact|whats ?app|dial)\b[^\n]{0,30}\d{10}""", I)

/**
 * Why a text from someone who is not saved looks like a scam, or nothing. It must come from an
 * ordinary phone number, tell a known story, press you, and want something from you. All of these
 * together are rare in a real text, so an honest one is seldom marked. A scam can still be missed.
 */
fun scamSigns(sender: String, text: String): List<String> {
    if (isService(sender) || sender.count(Char::isDigit) < 10) return emptyList()
    val wants =
        when {
            ASKS_CODE.containsMatchIn(text) && !NEVER.containsMatchIn(text) -> "It asks for a code or PIN"
            findLinks(text).any { !it.target.startsWith("mailto:") } -> "It wants you to open a link"
            ASKS_CALL.containsMatchIn(text) -> "It wants you to call a number"
            else -> return emptyList()
        }
    val from = "It came from an ordinary phone number"
    PROMISES.firstOrNull { it.first.containsMatchIn(text) }?.let { return listOf(it.second, from, wants) }
    val story = STORIES.firstOrNull { it.first.containsMatchIn(text) } ?: return emptyList()
    if (!THREAT.containsMatchIn(text)) return emptyList()
    return listOf(story.second, from, "It rushes or threatens you", wants)
}
