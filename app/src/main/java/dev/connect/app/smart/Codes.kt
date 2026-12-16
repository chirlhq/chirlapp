package dev.connect.app.smart

/** A login or delivery code found in a text. [validFor] is null when the text does not say. */
data class Code(val value: String, val validFor: Long? = null) {
    /** Easier to read and type: "482 016". */
    val spaced
        get() = if (value.length == 6 && value.all(Char::isDigit)) value.chunked(3).joinToString(" ") else value
}

private val I = RegexOption.IGNORE_CASE
private val WORD = Regex("""\b(?:otps?|code|pin|passcode|password)\b|ओटीपी|कोड""", I)

/** These words are about signing in or confirming something, so a number beside them is a code. */
private val STRONG =
    Regex(
        """\botps?\b|one[- ]?time|verification|\bverify\b|passcode|log[- ]?in\b|sign[- ]?in\b|""" +
            """(?:security|confirmation|activation|access|authentication|delivery) code|2fa|two-factor|ओटीपी""",
        I,
    )

/** Other kinds of code. They count against a text unless it has a [STRONG] word. */
private val OTHER =
    Regex(
        """promo|coupon|discount|\boffers?\b|referral|\boff\b|\bsale\b|cashback|voucher|\bdoor\b|\bgate\b|""" +
            """building|wi-?fi|(?:area|zip|postal|dress|qr|source|error) code|pin ?code|\baddress\b|deliver""",
        I,
    )

private val CANDIDATE =
    Regex("""(?<![\p{L}\d])(?:[A-Z]{1,2}-)?(\d{3}[- ]\d{3}|[A-Z0-9]{4,8})(?![\p{L}\d])""")

/** What comes before an amount, account, reference or number to call. */
private val NOT_AFTER =
    Regex(
        """(?:(?:rs|inr|usd|eur)\.?|[₹$€£]|x{2,}|\*+|\bending(?: with| in)?|\ba/c|\bacct?|\baccount|\bcard|\bref|""" +
            """\breference|\btxn|\btransaction|\border|\binvoice|\bbooking|\bawb|\bpnr|\bflight|\btrain|\bcall|""" +
            """\bdial|\bsms|\bto|\btel|\bid|\bjan|\bfeb|\bmar|\bapr|\bmay|\bjune?|\bjuly?|\baug|\bsept?|\boct|""" +
            """\bnov|\bdec)(?:\s*(?:no|number|id)\b)?[\s:#.*-]*$|[+]$|\d[-/.,: ]$""",
        I,
    )
private val NOT_BEFORE =
    Regex(
        """^(?:[-/.,: ]\d|/-|\s?%|\s*(?:rs|inr|rupees|am|pm|km|kg|gb|mb|sec(?:ond)?s?|min(?:ute)?s?|hours?|hrs?|""" +
            """days?|points?|items?|people|orders?)\b)""",
        I,
    )
private val SENTENCE = Regex("""(?<!\bRs|\bNo|\bINR)[.!?]\s+(?=\p{Lu})""")
private val JOINS = Regex("""(?:\b(?:is|are)|[:=>#–—-]|है)\s*$""", I)
private val FOLLOWS = Regex("""^\s*(?:is\b|[-–—:(]|as\b|for\b|आपका)""", I)
private val USE = Regex("""\b(?:use|enter|input|type|share|provide|quote)(?: the| this)?(?: code| otp)?\s*$""", I)
private val VALID =
    Regex(
        """(?:valid|expir|within|for(?: the)?(?: next)?\b)[^.\n\d]{0,24}(\d{1,3})\s*(sec|min|hour|hr)""",
        I,
    )

/** Uses only fixed rules on the phone. Returns null when nothing is clearly a code. */
fun findCode(body: String): Code? {
    val words = WORD.findAll(body).toList()
    if (words.isEmpty()) return null
    val strong = STRONG.containsMatchIn(body)
    if (!strong && OTHER.containsMatchIn(body)) return null
    val match =
        CANDIDATE.findAll(body)
            .filter { found ->
                val value = found.groupValues[1]
                val start = found.range.first
                val before = body.substring(maxOf(0, start - 30), start)
                val after = body.substring(found.range.last + 1)
                val digits = value.count(Char::isDigit)
                val year = value.length == 4 && value.matches(Regex("(?:19|20)\\d\\d"))
                when {
                    digits == 0 || NOT_AFTER.containsMatchIn(before) -> false
                    NOT_BEFORE.containsMatchIn(after) -> false
                    !strong && (year || value.any(Char::isLetter)) -> false
                    USE.containsMatchIn(before) -> true
                    else -> linked(body, words, found.range, strong)
                }
            }
            .firstOrNull() ?: return null
    val validFor =
        VALID.find(body)?.let {
            val amount = it.groupValues[1].toLong()
            when (it.groupValues[2].lowercase()) {
                "sec" -> amount * 1_000
                "min" -> amount * 60_000
                else -> amount * 3_600_000
            }
        }
    return Code(
        match.groupValues[1].filter(Char::isLetterOrDigit),
        validFor?.takeIf { it in 1..24 * 3_600_000L },
    )
}

/** "OTP for login is 4821" or "4821 is your OTP", within one sentence. */
private fun linked(body: String, words: List<MatchResult>, at: IntRange, strong: Boolean): Boolean {
    val word = words.lastOrNull { it.range.last < at.first }
    if (word != null) {
        val gap = body.substring(word.range.last + 1, at.first)
        val close = if (gap.isBlank()) strong || !word.value.equals("pin", true) else JOINS.containsMatchIn(gap)
        if (close && gap.length <= 120 && !SENTENCE.containsMatchIn(gap)) return true
    }
    val next = words.firstOrNull { it.range.first > at.last } ?: return false
    val gap = body.substring(at.last + 1, next.range.first)
    return gap.length <= 60 && !SENTENCE.containsMatchIn(gap) && FOLLOWS.containsMatchIn(gap)
}
