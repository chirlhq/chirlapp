package app.chirl.smart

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
    if (words.isEmpty())
        return BARE.find(body)?.let { Code(it.groupValues[1].filter(Char::isLetterOrDigit), validFor(body)) }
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
    return Code(match.groupValues[1].filter(Char::isLetterOrDigit), validFor(body))
}

/**
 * "Use 556677 to log in to QuikPay" never says "code", yet it is one. Only this exact shape counts:
 * use or enter, the number with at least one digit, then what it unlocks.
 */
private val BARE =
    Regex(
        """\b(?:use|enter)\s+(\d{3}[- ]\d{3}|(?=[A-Z0-9]*\d)[A-Z0-9]{4,8})\s+(?:to|for)\s+""" +
            """(?:log[- ]?in|sign[- ]?in|verify|confirm|authenticate|reset)\b""",
        I,
    )

private fun validFor(body: String): Long? =
    VALID.find(body)
        ?.let {
            val amount = it.groupValues[1].toLong()
            when (it.groupValues[2].lowercase()) {
                "sec" -> amount * 1_000
                "min" -> amount * 60_000
                else -> amount * 3_600_000
            }
        }
        ?.takeIf { it in 1..24 * 3_600_000L }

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

private val RESET = Regex("""\b(?:reset|change|forgot)\b[^.\n]{0,20}\b(?:password|pin|mpin)\b""", I)
private val PAYING =
    Regex("""\b(?:transaction|txn|payment|pay|purchase|debit|spend|e-?mandate|autopay)\w*\b""", I)
private val RUPEES = Regex("""(?:₹|\bRs\.?|\bINR)\s?(\d[\d,]*(?:\.\d{1,2})?)""", I)
private val LOGIN = Regex("""\blog[- ]?in\b|\bsign[- ]?in\b|netbanking""", I)
private val JOINING = Regex("""\bsign[- ]?up\b|\bregist\w*|\bactivat\w*""", I)
private val HANDOVER = Regex("""\bdeliver\w*|\bdriver\b|\bride\b|\bpickup\b""", I)

/**
 * What the code is for, in a word or two: "Payment ₹1,499", "Login", "Password reset". A payment
 * code the person did not expect is the moment to stop. Null when the text does not say.
 */
fun codePurpose(body: String): String? =
    when {
        RESET.containsMatchIn(body) -> "Password reset"
        // A login text has no reason to name a sum of money.
        RUPEES.containsMatchIn(body) -> "Payment ₹" + rupees(RUPEES.find(body)!!.groupValues[1])
        PAYING.containsMatchIn(body) -> "Payment"
        LOGIN.containsMatchIn(body) -> "Login"
        JOINING.containsMatchIn(body) -> "Sign-up"
        HANDOVER.containsMatchIn(body) -> "Delivery"
        else -> null
    }

/** "5000.00" is "5,000" and "150000" is "1,50,000", the way Indian texts group rupees. */
private fun rupees(written: String): String {
    val plain = written.replace(",", "")
    val whole = plain.substringBefore('.').toLongOrNull() ?: return written
    val paise = plain.substringAfter('.', "").padEnd(2, '0').take(2)
    val digits = whole.toString()
    val grouped =
        if (digits.length <= 3) digits
        else digits.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + digits.takeLast(3)
    return if (paise == "00") grouped else "$grouped.$paise"
}

/** Until when a code may work. [said] is true when the text gives the time, so nothing is guessed. */
data class CodeLife(val until: Long, val said: Boolean)

/** A delivery code is for the door, so it lasts a day. Other codes that give no time get an hour. */
fun codeLife(body: String, sentAt: Long, expiry: Long?): CodeLife =
    if (expiry != null) CodeLife(expiry, true)
    else CodeLife(sentAt + if (codePurpose(body) == "Delivery") 24 * 3_600_000L else 3_600_000L, false)

/** What can be said about a code that is not the one of this moment. */
enum class CodeStand {
    /** It may still work. */
    Open,
    /** It may still work, and you copied it. */
    Copied,
    /** You copied it while it worked. */
    Used,
    /** Its text said when it ends, and that time is over. */
    Ended,
    /** Too old to work, though its text never said when it ends. */
    Old,
}

/** [copiedAt] is when Chirl copied the code. Null when it never did. */
fun CodeLife.stand(copiedAt: Long?, now: Long): CodeStand =
    when {
        until > now -> if (copiedAt != null) CodeStand.Copied else CodeStand.Open
        copiedAt != null && copiedAt <= until -> CodeStand.Used
        said -> CodeStand.Ended
        else -> CodeStand.Old
    }
