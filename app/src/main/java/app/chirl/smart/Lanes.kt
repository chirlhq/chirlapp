package app.chirl.smart

/** Where a text belongs in Messages. Personal is first, because people matter most. */
enum class Lane(val title: String) {
    Personal("Personal"),
    Money("Money"),
    Updates("Updates"),
    Offers("Offers"),
}

/**
 * TRAI makes Indian businesses end their sender ID with what they send: P for promotions, T for
 * transactions, S for service and G for government. JM-JIONET-S is a service.
 */
private val SUFFIXED = Regex("""^[A-Z]{2}-[A-Z0-9]{3,9}-([PTSG])$""", RegexOption.IGNORE_CASE)

/** Words only a sales text uses. Read only for businesses, never for people. */
private val SELLING =
    Regex(
        """\b\d{1,2}\s?% off\b|\bcashback\b|\bflat (?:rs\.?|₹|inr)?\s?\d+|\bsale\b|\bvouchers?\b|""" +
            """\bcoupons?\b|\bpre-?approved\b|\bt&c\b|\bshop now\b|\bapply now\b|\bdiscount\b|""" +
            """\boffers?\b|\buse code\b|\blimited period\b""",
        RegexOption.IGNORE_CASE,
    )

private val UTC = java.time.ZoneOffset.UTC

/** A business text without TRAI's letter: a code is an update, then money, then selling. */
private fun byText(sender: String, text: String): Lane =
    when {
        findCode(text) != null -> Lane.Updates
        readMoney(text, sender, 0, UTC) != null -> Lane.Money
        SELLING.containsMatchIn(text) -> Lane.Offers
        else -> Lane.Updates
    }

/** Fixed rules, so the same text always lands in the same lane. */
fun laneOf(sender: String, text: String, saved: Boolean): Lane {
    if (saved) return Lane.Personal
    when (SUFFIXED.find(sender.trim())?.groupValues?.get(1)?.uppercase()) {
        "P" -> return Lane.Offers
        // A login code is an update, whoever sends it.
        "T" -> return if (findCode(text) == null) Lane.Money else Lane.Updates
        // A bank's service line also sends alerts about money.
        "S", "G" ->
            return if (findCode(text) == null && readMoney(text, sender, 0, UTC) != null) Lane.Money
            else Lane.Updates
    }
    // A full number is a person. Letters or a short code are a business.
    return if (isService(sender)) byText(sender, text) else Lane.Personal
}

/**
 * A bank sends payments and codes from one sender, so a conversation takes the lane most of its
 * last few received texts have. A tie goes to the newest. What the person wrote never counts.
 */
fun threadLane(sender: String, texts: List<app.chirl.Interaction>, saved: Boolean): Lane {
    val received = texts.filter { it.incoming }.sortedByDescending { it.timestamp }.take(5)
    if (received.isEmpty()) return laneOf(sender, "", saved)
    val lanes = received.map { laneOf(sender, it.label, saved) }
    val counts = lanes.groupingBy { it }.eachCount()
    val most = counts.values.max()
    return lanes.first { counts[it] == most }
}
